package io.github.katibang.app

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/** One of the 114 surahs. `start` is the index of its first verse in the whole text. */
class Surah(
    val number: Int,
    val name: String,
    val meaning: String,
    val arabic: String,
    val makki: Boolean,
    val verses: Int,
    val start: Int,
)

const val BASMALA = "بِسْمِ اللَّهِ الرَّحْمَٰنِ الرَّحِيمِ"

/** Verse numbers are always written in Arabic digits, as in a printed mushaf. */
fun arabicDigits(n: Int) = n.toString().map { '٠' + (it - '0') }.joinToString("")

/**
 * The Arabic text is Tanzil's "Simple" edition (tanzil.net), bundled whole so the Quran works
 * offline. Translations come from the same project and are downloaded once on request.
 */
object Quran {
    @Volatile private var text: List<String>? = null
    @Volatile private var index: Pair<List<Surah>, List<Pair<Int, Int>>>? = null

    fun surahs(context: Context) = load(context).first

    /** Where each of the 30 parts begins, as surah to verse. */
    fun juz(context: Context) = load(context).second

    private fun load(context: Context) = index ?: synchronized(this) {
        index ?: run {
            val json = JSONObject(context.assets.open("quran/surahs.json").bufferedReader().use { it.readText() })
            val list = json.getJSONArray("surahs")
            var start = 0
            val surahs = (0 until list.length()).map { i ->
                val o = list.getJSONObject(i)
                val verses = o.getInt("v")
                Surah(i + 1, o.getString("n"), o.getString("m"), o.getString("a"), o.getString("r") == "makki", verses, start)
                    .also { start += verses }
            }
            val parts = json.getJSONArray("juz")
            val juz = (0 until parts.length()).map { parts.getJSONArray(it).let { p -> p.getInt(0) to p.getInt(1) } }
            (surahs to juz).also { index = it }
        }
    }

    private fun lines(context: Context) = text ?: synchronized(this) {
        text ?: context.assets.open("quran/ar.txt").bufferedReader().use { it.readLines() }.also { text = it }
    }

    /** The verses of a surah. The basmala that opens most surahs is shown as a heading instead. */
    fun verses(context: Context, surah: Surah): List<String> {
        val all = lines(context).subList(surah.start, surah.start + surah.verses).toMutableList()
        if (surah.number != 1 && surah.number != 9 && all[0].startsWith(BASMALA)) {
            all[0] = all[0].removePrefix(BASMALA).trim()
        }
        return all
    }

    fun juzOf(context: Context, surah: Int, verse: Int): Int =
        juz(context).indexOfLast { (s, v) -> s < surah || (s == surah && v <= verse) } + 1

    // Translations, one per language.

    /** The translation shown for each language, from Tanzil's collection. */
    fun edition(lang: Lang) = when (lang) {
        Lang.En -> "eng-ummmuhammad"
        Lang.Ar -> "ara-kingfahadquranc"
        Lang.Ckb -> "kur-burhanmuhammada"
    }

    fun translationName(lang: Lang) = when (lang) {
        Lang.En -> "Sahih International"
        Lang.Ar -> "التفسير الميسر"
        Lang.Ckb -> "بورهان محەمەد ئەمین"
    }

    private fun translationFile(context: Context, lang: Lang) = File(context.filesDir, "quran-${edition(lang)}.txt")

    private val cache = mutableMapOf<Lang, List<String>>()

    fun translation(context: Context, lang: Lang): List<String>? = synchronized(cache) {
        cache[lang] ?: translationFile(context, lang).takeIf { it.exists() }
            ?.readLines()?.takeIf { it.size == 6236 }?.also { cache[lang] = it }
    }

    var downloading by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    /** Bumped when a translation arrives, so screens read it again. */
    var version by mutableIntStateOf(0)
        private set

    fun download(context: Context, lang: Lang) {
        if (downloading) return
        downloading = true
        failed = false
        val app = context.applicationContext
        val name = edition(lang)
        val sources = listOf(
            "https://cdn.jsdelivr.net/gh/fawazahmed0/quran-api@1/editions/$name.min.json",
            "https://raw.githubusercontent.com/fawazahmed0/quran-api/1/editions/$name.min.json",
        )
        thread(name = "quran-translation") {
            val ok = sources.any { url ->
                runCatching {
                    val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 15_000
                        readTimeout = 60_000
                        setRequestProperty("User-Agent", "KatiBang-Android")
                    }
                    val body = try {
                        check(connection.responseCode == 200)
                        connection.inputStream.bufferedReader().use { it.readText() }
                    } finally {
                        connection.disconnect()
                    }
                    val verses = JSONObject(body).getJSONArray("quran")
                    check(verses.length() == 6236)
                    val lines = (0 until verses.length()).map { verses.getJSONObject(it).getString("text").replace('\n', ' ') }
                    val file = translationFile(app, lang)
                    File(file.path + ".part").apply { writeText(lines.joinToString("\n")) }.renameTo(file)
                    synchronized(cache) { cache[lang] = lines }
                }.isSuccess
            }
            Handler(Looper.getMainLooper()).post {
                downloading = false
                failed = !ok
                if (ok) version++
            }
        }
    }
}

/** A reciter on everyayah.com, which serves one file per verse. */
class Reciter(val id: String, val english: String, val arabic: String, val folder: String)

val RECITERS = listOf(
    Reciter("alafasy", "Mishary Alafasy", "مشاري العفاسي", "Alafasy_128kbps"),
    Reciter("husary", "Mahmoud Al-Husary", "محمود خليل الحصري", "Husary_128kbps"),
    Reciter("abdulbasit", "Abdul Basit", "عبد الباسط عبد الصمد", "Abdul_Basit_Murattal_192kbps"),
    Reciter("minshawi", "Al-Minshawi", "محمد صديق المنشاوي", "Minshawy_Murattal_128kbps"),
    Reciter("sudais", "Abdurrahman As-Sudais", "عبد الرحمن السديس", "Abdurrahmaan_As-Sudais_192kbps"),
)

fun reciter(id: String) = RECITERS.firstOrNull { it.id == id } ?: RECITERS.first()

/** Plays a surah verse by verse, moving on by itself. */
object Recitation {
    var surah by mutableIntStateOf(0)
        private set
    var verse by mutableIntStateOf(0)
        private set
    var playing by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set

    private var player: MediaPlayer? = null
    private var total = 0
    private var who = RECITERS.first()

    private fun urls(surah: Int, verse: Int): List<String> {
        val file = "%03d%03d.mp3".format(java.util.Locale.US, surah, verse)
        val list = mutableListOf("https://everyayah.com/data/${who.folder}/$file")
        if (who.id == "alafasy") {
            // The same recitation from a second host, numbered across the whole Quran.
            list += "https://cdn.islamic.network/quran/audio/128/ar.alafasy/${globalVerse(surah, verse)}.mp3"
        }
        return list
    }

    private var starts: IntArray? = null

    private fun globalVerse(surah: Int, verse: Int) = (starts?.getOrNull(surah - 1) ?: 0) + verse

    fun play(context: Context, surah: Surah, verse: Int) {
        if (starts == null) starts = Quran.surahs(context).map { it.start }.toIntArray()
        who = reciter(Prefs(context).reciter)
        this.surah = surah.number
        this.verse = verse
        total = surah.verses
        failed = false
        start(urls(surah.number, verse))
    }

    private fun start(sources: List<String>) {
        release()
        if (sources.isEmpty()) {
            failed = true
            playing = false
            loading = false
            return
        }
        loading = true
        playing = true
        val media = MediaPlayer()
        player = media
        runCatching {
            media.setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
            )
            media.setDataSource(sources.first())
            media.setOnPreparedListener {
                if (player === it) {
                    loading = false
                    if (playing) it.start()
                }
            }
            media.setOnCompletionListener {
                if (player !== it) return@setOnCompletionListener
                if (verse < total) {
                    verse++
                    start(urls(surah, verse))
                } else {
                    stop()
                }
            }
            media.setOnErrorListener { mp, _, _ ->
                if (player === mp) start(sources.drop(1))
                true
            }
            media.prepareAsync()
        }.onFailure { start(sources.drop(1)) }
    }

    fun pause() {
        player?.takeIf { it.isPlaying }?.pause()
        playing = false
    }

    fun resume() {
        val media = player ?: return
        if (!loading) media.start()
        playing = true
    }

    fun stop() {
        release()
        playing = false
        loading = false
        surah = 0
        verse = 0
    }

    private fun release() {
        player?.let { media ->
            player = null
            runCatching { media.reset() }
            media.release()
        }
    }
}
