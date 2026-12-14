package io.github.katibang.app

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.concurrent.thread

/**
 * Looks for a newer release of the app on GitHub, downloads its APK, checks it against the
 * published SHA-256 and hands it to Android's package installer. Android itself refuses an APK
 * that is not signed with the same key, so nothing else can be installed this way.
 */
object Updater {
    private const val LATEST = "https://api.github.com/repos/mtrakretech/kati-bang/releases/latest"
    private const val EVERY = 6 * 3600_000L

    enum class Phase { Idle, Checking, UpToDate, Available, Downloading, Ready, Installing, Failed }

    class Release(val version: String, val notes: String, val apk: String, val sha: String?, val size: Long)

    var phase by mutableStateOf(Phase.Idle)
        private set
    var release by mutableStateOf<Release?>(null)
        private set
    var progress by mutableFloatStateOf(0f)
        private set
    var error by mutableStateOf("")
        private set
    /** Set when Android must first be told that this app may install updates. */
    var needsPermission by mutableStateOf(false)

    private val main = Handler(Looper.getMainLooper())

    private fun ui(block: () -> Unit) = main.post(block)

    fun current(context: Context): String =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "0"

    /** True when `candidate` is a later version than `installed`, comparing 1.2.10 as numbers. */
    fun newer(candidate: String, installed: String): Boolean {
        fun parts(v: String) = v.trim().removePrefix("v").split('.', '-').map { it.toIntOrNull() ?: 0 }
        val a = parts(candidate)
        val b = parts(installed)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private fun open(url: String): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 30_000
        instanceFollowRedirects = true
        setRequestProperty("User-Agent", "KatiBang-Android")
        setRequestProperty("Accept", "application/vnd.github+json")
    }

    private fun fetch(): Release {
        val connection = open(LATEST)
        try {
            check(connection.responseCode == 200) { "HTTP ${connection.responseCode}" }
            val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            val version = json.getString("tag_name").removePrefix("v")
            val assets = json.getJSONArray("assets")
            var apk: String? = null
            var sha: String? = null
            var size = 0L
            for (i in 0 until assets.length()) {
                val asset = assets.getJSONObject(i)
                val name = asset.getString("name")
                when {
                    name.endsWith(".apk") -> {
                        apk = asset.getString("browser_download_url")
                        size = asset.optLong("size")
                    }
                    name.endsWith(".apk.sha256") -> sha = asset.getString("browser_download_url")
                }
            }
            return Release(version, json.optString("body"), apk ?: error("No APK in the release"), sha, size)
        } finally {
            connection.disconnect()
        }
    }

    /** Called when the app opens; checks at most every few hours unless asked. */
    fun checkIfDue(context: Context) {
        val prefs = Prefs(context)
        if (!prefs.autoUpdateCheck) return
        // Once each time the app starts, then every few hours while it stays open.
        if (phase != Phase.Idle && System.currentTimeMillis() - prefs.lastUpdateCheck < EVERY) return
        check(context, manual = false)
    }

    fun check(context: Context, manual: Boolean) {
        if (phase == Phase.Checking || phase == Phase.Downloading || phase == Phase.Installing) return
        val app = context.applicationContext
        phase = Phase.Checking
        thread(name = "update-check") {
            val result = runCatching { fetch() }
            ui {
                Prefs(app).lastUpdateCheck = System.currentTimeMillis()
                result.onSuccess { found ->
                    if (newer(found.version, current(app))) {
                        release = found
                        phase = if (apkFile(app, found.version).exists()) Phase.Ready else Phase.Available
                        if (Prefs(app).autoUpdateInstall) {
                            if (phase == Phase.Ready) autoInstall(app) else download(app, auto = true)
                        }
                    } else {
                        release = null
                        phase = Phase.UpToDate
                    }
                }.onFailure {
                    error = loc(app).s.checkFailed
                    // A silent background check that fails should not leave an error on screen.
                    phase = if (manual) Phase.Failed else Phase.Idle
                }
            }
        }
    }

    private fun apkFile(context: Context, version: String) =
        File(File(context.cacheDir, "updates").apply { mkdirs() }, "kati-bang-$version.apk")

    fun download(context: Context, auto: Boolean = false) {
        val found = release ?: return
        if (phase == Phase.Downloading) return
        val app = context.applicationContext
        phase = Phase.Downloading
        progress = 0f
        thread(name = "update-download") {
            val target = apkFile(app, found.version)
            val partial = File(target.path + ".part")
            val result = runCatching {
                // Older downloads are of no use any more.
                target.parentFile?.listFiles()?.filter { it != partial && it != target }?.forEach { it.delete() }
                val digest = MessageDigest.getInstance("SHA-256")
                val connection = open(found.apk)
                try {
                    check(connection.responseCode == 200) { "HTTP ${connection.responseCode}" }
                    val total = connection.contentLengthLong.takeIf { it > 0 } ?: found.size
                    connection.inputStream.use { input ->
                        partial.outputStream().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            var done = 0L
                            var shown = 0L
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                                digest.update(buffer, 0, read)
                                done += read
                                if (total > 0 && done - shown > 128 * 1024) {
                                    shown = done
                                    val value = done.toFloat() / total
                                    ui { progress = value }
                                }
                            }
                        }
                    }
                } finally {
                    connection.disconnect()
                }
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                found.sha?.let { url ->
                    val sums = open(url).let { c ->
                        try { c.inputStream.bufferedReader().use { it.readText() } } finally { c.disconnect() }
                    }
                    val expected = sums.trim().substringBefore(' ').lowercase()
                    if (expected != actual) {
                        partial.delete()
                        error(loc(app).s.updateBadSignature)
                    }
                }
                check(partial.renameTo(target)) { "Could not save the download" }
            }
            ui {
                result.onSuccess {
                    progress = 1f
                    phase = Phase.Ready
                    if (auto) autoInstall(app)
                }.onFailure {
                    error = loc(app).s.updateFailed(it.message ?: it.javaClass.simpleName)
                    phase = Phase.Failed
                }
            }
        }
    }

    /** Opens the installer by itself once per version, so dismissing it is respected. */
    private fun autoInstall(context: Context) {
        val version = release?.version ?: return
        val prefs = Prefs(context)
        if (prefs.autoInstalled == version) return
        prefs.autoInstalled = version
        install(context)
    }

    fun canInstall(context: Context) = context.packageManager.canRequestPackageInstalls()

    fun openInstallPermission(context: Context) {
        needsPermission = false
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    fun install(context: Context) {
        val found = release ?: return
        val file = apkFile(context, found.version)
        if (!file.exists()) {
            phase = Phase.Available
            return
        }
        if (!canInstall(context)) {
            needsPermission = true
            return
        }
        phase = Phase.Installing
        val app = context.applicationContext
        thread(name = "update-install") {
            val result = runCatching {
                val installer = app.packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                params.setAppPackageName(app.packageName)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                }
                val id = installer.createSession(params)
                installer.openSession(id).use { session ->
                    session.openWrite("base.apk", 0, file.length()).use { out ->
                        file.inputStream().use { it.copyTo(out) }
                        session.fsync(out)
                    }
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                    val callback = PendingIntent.getBroadcast(
                        app, id, Intent(app, InstallReceiver::class.java).setPackage(app.packageName), flags,
                    )
                    session.commit(callback.intentSender)
                }
            }
            result.onFailure {
                ui {
                    error = loc(app).s.updateFailed(it.message ?: it.javaClass.simpleName)
                    phase = Phase.Failed
                }
            }
        }
    }

    internal fun finished(context: Context, status: Int, message: String?) {
        if (status == PackageInstaller.STATUS_SUCCESS) return
        ui {
            // Cancelling the system prompt lands here too; the update stays ready to install.
            if (status == PackageInstaller.STATUS_FAILURE_ABORTED) {
                phase = Phase.Ready
            } else {
                error = loc(context).s.updateFailed(message ?: status.toString())
                phase = Phase.Failed
            }
        }
    }
}

/** Android's answer to an install: ask the user to confirm, or report how it ended. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @Suppress("DEPRECATION")
            val confirm = if (Build.VERSION.SDK_INT >= 33) {
                intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
            } else {
                intent.getParcelableExtra(Intent.EXTRA_INTENT)
            }
            confirm?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            return
        }
        Updater.finished(context, status, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
    }
}
