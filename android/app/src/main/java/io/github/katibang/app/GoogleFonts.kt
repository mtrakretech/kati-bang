package io.github.katibang.app

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Fonts downloaded from Google Fonts on request. Each family is kept in its own folder under
 * files/gfonts with a regular and, when the family has one, a bold file. They work offline after that.
 */
object GoogleFonts {
    /** One family in the Google Fonts catalog. */
    class Family(val name: String, val arabic: Boolean, val category: String)

    val installed = mutableStateListOf<AppFont>()
    var catalog by mutableStateOf<List<Family>>(emptyList())
        private set
    var catalogFailed by mutableStateOf(false)
        private set
    var loadingCatalog by mutableStateOf(false)
        private set
    /** Family being downloaded, or null. */
    var downloading by mutableStateOf<String?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var loaded = false

    /** Popular families, shown when the full list can't be loaded. Arabic-script ones draw Kurdish too. */
    val FEATURED = listOf(
        Family("Noto Sans Arabic", true, "Sans Serif"),
        Family("Noto Kufi Arabic", true, "Sans Serif"),
        Family("Vazirmatn", true, "Sans Serif"),
        Family("Readex Pro", true, "Sans Serif"),
        Family("Tajawal", true, "Sans Serif"),
        Family("Almarai", true, "Sans Serif"),
        Family("IBM Plex Sans Arabic", true, "Sans Serif"),
        Family("Changa", true, "Sans Serif"),
        Family("El Messiri", true, "Sans Serif"),
        Family("Lalezar", true, "Display"),
        Family("Harmattan", true, "Sans Serif"),
        Family("Noto Naskh Arabic", true, "Serif"),
        Family("Amiri", true, "Serif"),
        Family("Lateef", true, "Serif"),
        Family("Markazi Text", true, "Serif"),
        Family("Reem Kufi", true, "Sans Serif"),
        Family("Mada", true, "Sans Serif"),
        Family("Roboto", false, "Sans Serif"),
        Family("Open Sans", false, "Sans Serif"),
        Family("Montserrat", false, "Sans Serif"),
        Family("Lato", false, "Sans Serif"),
        Family("Nunito", false, "Sans Serif"),
        Family("DM Sans", false, "Sans Serif"),
        Family("Space Grotesk", false, "Sans Serif"),
        Family("Sora", false, "Sans Serif"),
        Family("Figtree", false, "Sans Serif"),
        Family("Onest", false, "Sans Serif"),
        Family("Geologica", false, "Sans Serif"),
        Family("Work Sans", false, "Sans Serif"),
        Family("Raleway", false, "Sans Serif"),
        Family("Playfair Display", false, "Serif"),
        Family("Merriweather", false, "Serif"),
        Family("Lora", false, "Serif"),
        Family("JetBrains Mono", false, "Monospace"),
    )

    fun id(name: String) = "gf:$name"

    private fun dir(context: Context) = File(context.filesDir, "gfonts")

    private fun slug(name: String) = name.lowercase().replace(Regex("[^a-z0-9]+"), "_")

    /** Reads the downloaded families once per process. Cheap: only file names are read. */
    fun load(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val fonts = dir(context).listFiles()?.mapNotNull { open(it) }?.sortedBy { it.name }.orEmpty()
            installed.clear()
            installed.addAll(fonts)
            loaded = true
        }
    }

    private fun open(folder: File): AppFont? {
        val name = File(folder, "name.txt").takeIf { it.exists() }?.readText()?.trim() ?: return null
        val regular = File(folder, "400.ttf").takeIf { it.exists() } ?: return null
        val bold = File(folder, "700.ttf").takeIf { it.exists() } ?: regular
        val family = runCatching { FontFamily(Font(regular), Font(bold, FontWeight.Bold)) }.getOrNull() ?: return null
        return AppFont(id(name), name, script(regular), family, downloaded = true)
    }

    /** Which text the font can draw, by asking it for the letters each language needs. */
    private fun script(file: File): Script {
        val paint = Paint()
        paint.typeface = runCatching { Typeface.createFromFile(file) }.getOrNull() ?: return Script.Latin
        return when {
            "ڕڵێۆەگچپ".all { paint.hasGlyph(it.toString()) } -> Script.Kurdish
            "بتحعم".all { paint.hasGlyph(it.toString()) } -> Script.Arabic
            else -> Script.Latin
        }
    }

    /** The whole catalog from Google Fonts, newest list each time the sheet opens. */
    fun loadCatalog() {
        if (catalog.isNotEmpty() || loadingCatalog) return
        loadingCatalog = true
        catalogFailed = false
        scope.launch {
            val list = runCatching {
                val text = get("https://fonts.google.com/metadata/fonts").decodeToString()
                val json = JSONObject(text.substring(text.indexOf('{')))
                val families = json.getJSONArray("familyMetadataList")
                (0 until families.length()).map { i ->
                    val family = families.getJSONObject(i)
                    val subsets = family.optJSONArray("subsets")
                    val arabic = subsets != null && (0 until subsets.length()).any { subsets.getString(it) == "arabic" }
                    Triple(Family(family.getString("family"), arabic, family.optString("category")), family.optInt("popularity", Int.MAX_VALUE), i)
                }.sortedWith(compareBy({ it.second }, { it.third })).map { it.first }
            }.getOrNull()
            if (list.isNullOrEmpty()) catalogFailed = true else catalog = list
            loadingCatalog = false
        }
    }

    /** Downloads `name` and calls `done` with the installed font on the main thread, or null. */
    fun download(context: Context, name: String, done: (AppFont?) -> Unit) {
        if (downloading != null) return
        val family = name.trim()
        if (family.isEmpty()) return
        downloading = family
        error = null
        val app = context.applicationContext
        scope.launch {
            val result = runCatching { fetch(app, family) }
            val font = result.getOrNull()
            if (font != null) {
                installed.removeAll { it.id == font.id }
                installed.add(font)
                installed.sortBy { it.name }
            } else {
                val why = result.exceptionOrNull()
                error = if (why is NotFound) loc(app).s.fontNotFound(family) else loc(app).s.fontFailed
            }
            downloading = null
            android.os.Handler(android.os.Looper.getMainLooper()).post { done(font) }
        }
    }

    private class NotFound : Exception()

    private fun fetch(context: Context, family: String): AppFont {
        val query = URLEncoder.encode(family, "UTF-8").replace("+", "%20")
        // An Android user agent gets plain TrueType files, which Android can load.
        val css = runCatching { get("https://fonts.googleapis.com/css2?family=$query:wght@400;700").decodeToString() }
            .recoverCatching { get("https://fonts.googleapis.com/css2?family=$query").decodeToString() }
            .getOrElse { throw NotFound() }
        val faces = Regex("""font-weight:\s*(\d+);[^}]*?src:\s*url\((https://fonts\.gstatic\.com/[^)\s]+)\)""")
            .findAll(css).map { it.groupValues[1] to it.groupValues[2] }.toList()
        // A family covering many scripts lists one face per weight here; keep the first of each.
        val urls = faces.groupBy({ it.first }, { it.second }).mapValues { it.value.first() }
        val regular = urls["400"] ?: urls.values.firstOrNull() ?: throw NotFound()
        val folder = File(dir(context), slug(family))
        val temp = File(dir(context), slug(family) + ".part").apply { deleteRecursively(); mkdirs() }
        File(temp, "400.ttf").writeBytes(get(regular))
        urls["700"]?.let { File(temp, "700.ttf").writeBytes(get(it)) }
        File(temp, "name.txt").writeText(family)
        // Make sure Android can read it before keeping it.
        Typeface.createFromFile(File(temp, "400.ttf"))
        folder.deleteRecursively()
        if (!temp.renameTo(folder)) throw IllegalStateException("rename")
        return open(folder) ?: throw IllegalStateException("open")
    }

    fun remove(context: Context, font: AppFont) {
        File(dir(context), slug(font.name)).deleteRecursively()
        installed.removeAll { it.id == font.id }
    }

    private fun get(url: String): ByteArray {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        connection.setRequestProperty("User-Agent", "Dalvik/2.1.0 (Linux; U; Android)")
        try {
            if (connection.responseCode != 200) throw IllegalStateException("HTTP ${connection.responseCode}")
            return connection.inputStream.use { it.readBytes() }
        } finally {
            connection.disconnect()
        }
    }
}
