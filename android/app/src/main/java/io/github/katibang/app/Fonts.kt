package io.github.katibang.app

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight

/** Which text a font can draw. Kurdish needs letters (ڕ ڵ ێ ۆ ە) that many Arabic fonts lack. */
enum class Script { Kurdish, Arabic, Latin, Quran }

/** A bundled font (all under the SIL Open Font License, see README) or one downloaded from Google Fonts. */
class AppFont(
    val id: String,
    val name: String,
    val script: Script,
    val family: FontFamily?,
    val scale: Float = 1f,
    val downloaded: Boolean = false,
)

@OptIn(ExperimentalTextApi::class)
private fun variable(res: Int) = FontFamily(
    listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map { weight ->
        Font(res, weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))
    },
)

private fun pair(regular: Int, bold: Int) = FontFamily(Font(regular), Font(bold, FontWeight.Bold))

private fun single(res: Int) = FontFamily(Font(res), Font(res, FontWeight.Bold))

val FONTS = listOf(
    // Kurdish and Arabic
    AppFont("zain", "Zain", Script.Kurdish, pair(R.font.zain_regular, R.font.zain_bold), 1.08f),
    AppFont("vazirmatn", "Vazirmatn", Script.Kurdish, variable(R.font.vazirmatn), 0.96f),
    AppFont("noto_kufi", "Noto Kufi Arabic", Script.Kurdish, variable(R.font.noto_kufi), 0.92f),
    AppFont("plex", "IBM Plex Sans Arabic", Script.Kurdish, pair(R.font.plex_ar_regular, R.font.plex_ar_bold)),
    AppFont("noto_naskh", "Noto Naskh Arabic", Script.Kurdish, variable(R.font.noto_naskh)),
    // Arabic only
    AppFont("cairo", "Cairo", Script.Arabic, variable(R.font.cairo), 0.98f),
    AppFont("rubik", "Rubik", Script.Arabic, variable(R.font.rubik), 0.96f),
    // English
    AppFont("inter", "Inter", Script.Latin, variable(R.font.inter), 0.96f),
    AppFont("poppins", "Poppins", Script.Latin, pair(R.font.poppins_regular, R.font.poppins_bold), 0.94f),
    AppFont("manrope", "Manrope", Script.Latin, variable(R.font.manrope), 0.97f),
    AppFont("outfit", "Outfit", Script.Latin, variable(R.font.outfit)),
    AppFont("jakarta", "Plus Jakarta Sans", Script.Latin, variable(R.font.jakarta), 0.96f),
    AppFont("lexend", "Lexend", Script.Latin, variable(R.font.lexend), 0.94f),
    AppFont("system", "System", Script.Latin, null),
    // The Quran
    AppFont("amiri_quran", "Amiri Quran", Script.Quran, single(R.font.amiri_quran)),
    AppFont("scheherazade", "Scheherazade New", Script.Quran, single(R.font.scheherazade), 1.05f),
    AppFont("naskh_quran", "Noto Naskh Arabic", Script.Quran, variable(R.font.noto_naskh)),
)

fun font(id: String): AppFont? = FONTS.firstOrNull { it.id == id } ?: GoogleFonts.installed.firstOrNull { it.id == id }

/** Whether a downloaded font can draw `lang`. Arabic-script fonts draw English letters too, usually. */
private fun draws(font: AppFont, lang: Lang) = when (lang) {
    Lang.En -> true
    Lang.Ar -> font.script == Script.Kurdish || font.script == Script.Arabic
    Lang.Ckb -> font.script == Script.Kurdish
}

/** Fonts that can draw the interface in `lang`: the bundled ones first, then downloaded ones. */
fun fontsFor(lang: Lang): List<AppFont> = FONTS.filter {
    when (lang) {
        Lang.En -> it.script == Script.Latin
        Lang.Ar -> it.script == Script.Kurdish || it.script == Script.Arabic
        Lang.Ckb -> it.script == Script.Kurdish
    }
} + GoogleFonts.installed.filter { draws(it, lang) }

/** Fonts for the Quran text: the bundled ones, then downloaded fonts that draw Arabic. */
fun quranFonts(): List<AppFont> = FONTS.filter { it.script == Script.Quran } +
    GoogleFonts.installed.filter { draws(it, Lang.Ar) }

/** The interface font for this language, falling back if the chosen one cannot draw it. */
fun uiFont(lang: Lang, arabic: String, latin: String): AppFont {
    val wanted = font(if (lang == Lang.En) latin else arabic)
    return wanted?.takeIf { it in fontsFor(lang) } ?: font(if (lang == Lang.En) "inter" else "zain")!!
}

fun quranFont(id: String): AppFont = quranFonts().firstOrNull { it.id == id } ?: font("amiri_quran")!!
