package io.github.katibang.app

import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

/** The three languages of the app. Every screen, notification, alarm and widget follows the chosen one. */
enum class Lang(val code: String, val rtl: Boolean, val native: String) {
    En("en", false, "English"),
    Ar("ar", true, "العربية"),
    Ckb("ckb", true, "کوردی");

    val strings: Strings
        get() = when (this) {
            En -> Strings.English
            Ar -> ArabicStrings
            Ckb -> KurdishStrings
        }

    companion object {
        /** The phone's own language, when it is one of ours. */
        fun system(): Lang = when (Locale.getDefault().language) {
            "ar" -> Ar
            "ckb", "ku" -> Ckb
            else -> En
        }
    }
}

/** Language plus the formatting choices that go with it. */
class Loc(val lang: Lang, private val eastern: Boolean) {
    val s: Strings = lang.strings
    val rtl get() = lang.rtl

    /** Western digits to Eastern Arabic ones (٠١٢…), if chosen. */
    fun digits(text: String): String = if (!eastern) text else buildString(text.length) {
        for (c in text) append(if (c in '0'..'9') '٠' + (c - '0') else c)
    }

    fun num(n: Int) = digits(n.toString())
    fun num(n: Long) = digits(n.toString())

    fun time(time: LocalTime, twelve: Boolean): String {
        if (!twelve) return digits("%02d:%02d".format(Locale.US, time.hour, time.minute))
        val hour = (time.hour % 12).let { if (it == 0) 12 else it }
        return digits("%d:%02d".format(Locale.US, hour, time.minute)) + " " + if (time.hour < 12) s.am else s.pm
    }

    fun countdown(millis: Long, seconds: Boolean): String {
        val total = millis.coerceAtLeast(0) / 1000
        return digits(
            if (seconds) "%02d:%02d:%02d".format(Locale.US, total / 3600, total / 60 % 60, total % 60)
            else "%d:%02d".format(Locale.US, (total + 59) / 3600, (total + 59) / 60 % 60),
        )
    }

    fun prayer(prayer: Prayer) = when (lang) {
        Lang.En -> prayer.english
        Lang.Ar -> prayer.arabic
        Lang.Ckb -> prayer.kurdish
    }

    fun city(city: City) = when (lang) {
        Lang.En -> city.id
        Lang.Ar -> ARABIC_CITIES[city.id] ?: city.id
        Lang.Ckb -> city.kurdish
    }

    fun country(city: City) = when (lang) {
        Lang.En -> city.country
        Lang.Ar -> ARABIC_COUNTRIES[city.country] ?: city.country
        Lang.Ckb -> city.countryKurdish
    }

    fun weekday(day: DayOfWeek): String = when (lang) {
        Lang.En -> day.getDisplayName(TextStyle.FULL, Locale.US)
        Lang.Ar -> AR_WEEKDAYS[day.value - 1]
        Lang.Ckb -> CKB_WEEKDAYS[day.value - 1]
    }

    fun weekdayShort(day: DayOfWeek): String = when (lang) {
        Lang.En -> day.getDisplayName(TextStyle.SHORT, Locale.US)
        Lang.Ar -> AR_WEEKDAYS[day.value - 1].removePrefix("ال")
        Lang.Ckb -> CKB_WEEKDAYS_SHORT[day.value - 1]
    }

    fun month(month: Int): String = when (lang) {
        Lang.En -> java.time.Month.of(month).getDisplayName(TextStyle.FULL, Locale.US)
        Lang.Ar -> AR_MONTHS[month - 1]
        Lang.Ckb -> KURDISH_MONTHS[month - 1]
    }

    fun monthYear(month: YearMonth) = "${month(month.monthValue)} ${num(month.year)}"

    fun date(date: LocalDate) = "${num(date.dayOfMonth)} ${month(date.monthValue)}"

    /** A Hijri date as published ("12ی رجب 1447") or calculated, in this language. */
    fun hijri(raw: String): String {
        val parsed = Hijri.parse(raw) ?: return digits(raw)
        val (day, month, year) = parsed
        return when (lang) {
            Lang.En -> "${day} ${Hijri.ENGLISH[month - 1]} ${year} AH"
            Lang.Ar -> digits("$day ${Hijri.ARABIC[month - 1]} $year هـ")
            Lang.Ckb -> digits("${day}ی ${Hijri.ARABIC[month - 1]} $year")
        }
    }

    fun sound(context: Context, sound: String): String =
        if (sound in BUILT_IN_SOUNDS) s.soundNames[sound] ?: sound else Prefs(context).customSounds[sound] ?: s.mySound

    fun timing(rule: Rule) = when {
        rule.offset == 0 -> s.atPrayerTime
        rule.offset < 0 -> s.minBefore(num(-rule.offset))
        else -> s.minAfter(num(rule.offset))
    }

    fun style(style: Style) = if (style == Style.Alarm) s.styleAlarm else s.styleNotify

    fun order(order: Order) = when (order) {
        Order.Shuffle -> s.orderShuffle
        Order.Random -> s.orderRandom
        Order.InOrder -> s.orderInOrder
    }

    companion object {
        /** Keeps a stretch of text in its own direction inside text of the other direction. */
        fun isolate(text: String) = "⁨$text⁩"
    }
}

fun loc(context: Context): Loc = Prefs(context).let { Loc(it.language, it.easternDigits) }

val LocalLoc = staticCompositionLocalOf { Loc(Lang.En, false) }

object Hijri {
    val ARABIC = listOf(
        "محرم", "صفر", "ربيع الأول", "ربيع الثاني", "جمادى الأولى", "جمادى الثاني",
        "رجب", "شعبان", "رمضان", "شوال", "ذو القعدة", "ذو الحجة",
    )
    val ENGLISH = listOf(
        "Muharram", "Safar", "Rabi al-Awwal", "Rabi al-Thani", "Jumada al-Ula", "Jumada al-Akhirah",
        "Rajab", "Shaban", "Ramadan", "Shawwal", "Dhu al-Qadah", "Dhu al-Hijjah",
    )
    // Published tables spell a few months differently.
    private val ALIASES = mapOf("جمادى الآخرة" to 6, "جمادى الاخرة" to 6, "ربيع الاول" to 3, "ربيع الآخر" to 4, "ذو القعده" to 11, "ذو الحجه" to 12)

    /** (day, month 1–12, year) from "12ی رجب 1447" or "12 رجب 1447". */
    fun parse(raw: String): Triple<Int, Int, Int>? {
        val text = raw.trim()
        val day = text.takeWhile { it.isDigit() }.toIntOrNull() ?: return null
        val year = text.takeLastWhile { it.isDigit() }.toIntOrNull() ?: return null
        val name = text.drop(day.toString().length).removePrefix("ی").dropLast(year.toString().length).trim()
        val month = ARABIC.indexOf(name).takeIf { it >= 0 }?.plus(1) ?: ALIASES[name] ?: return null
        return Triple(day, month, year)
    }
}

private val AR_WEEKDAYS = listOf("الاثنين", "الثلاثاء", "الأربعاء", "الخميس", "الجمعة", "السبت", "الأحد")
private val CKB_WEEKDAYS = listOf("دووشەممە", "سێشەممە", "چوارشەممە", "پێنجشەممە", "هەینی", "شەممە", "یەکشەممە")
private val CKB_WEEKDAYS_SHORT = listOf("دوو", "سێ", "چوار", "پێنج", "هەینی", "شەممە", "یەک")
private val AR_MONTHS = listOf(
    "كانون الثاني", "شباط", "آذار", "نيسان", "أيار", "حزيران",
    "تموز", "آب", "أيلول", "تشرين الأول", "تشرين الثاني", "كانون الأول",
)

/** English text, and the fallback for anything a translation leaves out. */
open class Strings {
    // Tabs and titles
    open val today = "Today"
    open val calendar = "Calendar"
    open val alarms = "Alarms"
    open val quran = "Quran"
    open val tools = "Tools"
    open val settings = "Settings"
    open val appTitle = "Prayer times"
    open val am = "AM"
    open val pm = "PM"

    // Today
    open val timeUntilNext = "Time until next prayer"
    open val noTimetable = "No timetable for today"
    open val changeCity = "Change city"
    open fun markPrayed(prayer: String) = "Mark $prayer as prayed"
    open fun alertsCount(n: String) = "$n alerts"
    open val ramadan = "Ramadan"
    open val eidFitr = "Eid al-Fitr"
    open val eidAdha = "Eid al-Adha"
    open fun occasionToday(name: String) = "Today: $name"
    open fun occasionIn(name: String, days: String) = "$name in $days days"
    open val shareTimes = "Share times"
    open val shareToday = "Share today's times"

    // Calendar
    open val previousMonth = "Previous month"
    open val nextMonth = "Next month"
    open val backToToday = "Back to today"
    open val tapForAll = "Tap for all times"

    // Alarms
    open val alarmsHint = "Add as many as you like, before, at or after each prayer."
    open val allAlerts = "All alerts"
    open val allAlertsHint = "Turn every alarm and notification on or off"
    open fun addAlertFor(prayer: String) = "Add alert for $prayer"
    open val duplicate = "Duplicate"
    open val everyDay = "Every day"
    open val silent = "Silent"
    open fun nSounds(n: String, order: String) = "$n sounds · $order"
    open val styleNotify = "Notification"
    open val styleAlarm = "Full alarm"
    open val orderShuffle = "Shuffle"
    open val orderRandom = "Random"
    open val orderInOrder = "In order"
    open val atPrayerTime = "At prayer time"
    open fun minBefore(n: String) = "$n min before"
    open fun minAfter(n: String) = "$n min after"
    open val mySound = "My sound"
    open val soundNames = mapOf("chime" to "Chime", "bell" to "Bell", "dawn" to "Dawn", "marimba" to "Marimba", "pulse" to "Pulse", "call" to "Call")

    // Alarm editor
    open val whenLabel = "When"
    open val before = "Before"
    open val onTime = "On time"
    open val after = "After"
    open val minutesRange = "Minutes (1–720)"
    open val type = "Type"
    open val alarmDescription = "Rings until you stop or snooze it, even on silent, with a full-screen page."
    open val notifyDescription = "One notification. Stays quiet if the phone is on silent."
    open val soundsChoose = "Sounds (choose one or more)"
    open val addOwnSounds = "Add my own sounds (adhan, music…)"
    open fun volume(n: String) = "Volume $n%"
    open val extraLoud = "Extra loud"
    open val extraLoudHint = "Boosts the sound above its normal level"
    open val riseGradually = "Rise gradually"
    open val vibrate = "Vibrate"
    open val snooze = "Snooze"
    open fun minutesShort(n: String) = "$n min"
    open val repeatOn = "Repeat on"
    open val testNow = "Test it now"
    open val delete = "Delete"
    open val save = "Save"
    open val listen = "Listen"
    open val removeSound = "Remove sound"
    open fun testTitle(prayer: String) = "$prayer · test"
    open fun testBody(prayer: String, timing: String) = "Test of $prayer: $timing"

    // Notifications and the ringing page
    open fun timeFor(prayer: String, city: String) = "It is time for $prayer in $city."
    open fun prayerIn(prayer: String, minutes: String, city: String) = "$prayer in $minutes minutes in $city."
    open fun prayerAgo(prayer: String, minutes: String, city: String) = "$prayer was $minutes minutes ago in $city."
    open fun snoozeFor(minutes: String) = "Snooze $minutes min"
    open val stop = "Stop"
    open val channelAlerts = "Prayer notifications"
    open val channelAlarms = "Prayer alarms"
    open val channelPinned = "Next prayer (pinned)"
    open val channelUpdates = "App updates"

    // Prayer sheet
    open val addAlarm = "Add alarm"

    // Cities and location
    open val chooseCity = "Choose your city"
    open val useMyLocation = "Use my location"
    open val searchCity = "Search city or country"
    open val calculated = "calculated"
    open val officialTimetable = "official timetable"
    open val findingLocation = "Finding your location…"
    open val locationDenied = "Location permission was not given. Pick a city below."
    open val back = "Back"
    open val needLocationPermission = "Location permission is needed."
    open val turnOnLocation = "Turn on location in your phone, then try again."
    open val locationNotFound = "Could not find your location. Try near a window."

    // First run
    open val welcome = "Welcome to Kati Bang"
    open val welcomeBody = "Prayer times for Kurdistan, Iraq and the world, with alarms you design yourself."
    open val whereAreYou = "Where are you?"
    open val chooseFromList = "Choose from the list"
    open fun found(city: String) = "Found: $city"
    open val chooseByHand = "No problem, choose your city by hand."
    open val makeReliable = "Make alarms reliable"
    open val makeReliableBody = "Allow these so your alarms ring on time. You can change them later in Settings."
    open val next = "Next"
    open val start = "Start"
    open val chooseLanguage = "Choose your language"

    // Permissions
    open val permNotifications = "Notifications"
    open val permNotificationsWhy = "Show prayer alerts"
    open val permExact = "Exact alarms"
    open val permExactWhy = "Ring at the right minute"
    open val permFullScreen = "Full-screen alarm"
    open val permFullScreenWhy = "Show the alarm on the lock screen"
    open val permBattery = "No battery limits"
    open val permBatteryWhy = "Stops the phone delaying alarms"
    open val permLocation = "Location"
    open val permLocationWhy = "Pick your city automatically"
    open val allow = "Allow"
    open val allowed = "Allowed"
    open val notAllowed = "Not allowed"
    open val allSet = "Everything is allowed. Your alarms will ring on time."
    open val permissionsMissing = "Allow these so every alarm rings on time."

    // Settings
    open val language = "Language"
    open val languageHint = "Every screen, notification, alarm and widget uses this language."
    open val easternDigits = "Eastern Arabic digits"
    open val easternDigitsHint = "Show numbers as ١٢٣ instead of 123"
    open val location = "Location"
    open val changeCityOrFind = "Change city or find me"
    open val followLocation = "Follow my location"
    open val followLocationHint = "Updates the city each time you open the app"
    open val permissions = "Permissions"
    open val notifications = "Notifications"
    open val pinned = "Pinned next prayer"
    open val pinnedHint = "Keeps the next prayer and a countdown in the notification bar"
    open val clearAfter = "Remove prayer notifications"
    open val clearAfterHint = "A prayer notification goes away by itself after this time"
    open val never = "Never"
    open fun minutes(n: String) = "$n min"
    open val hour1 = "1 hour"
    open val appearance = "Appearance"
    open val themeSystem = "System"
    open val themeLight = "Light"
    open val themeDark = "Dark"
    open val dynamicColor = "Colours from wallpaper"
    open val dynamicColorHint = "Android 12 and newer"
    open val twelveHour = "12-hour clock"
    open val seconds = "Seconds in the countdown"
    open val showSunrise = "Show sunrise"
    open val fonts = "Fonts"
    open val appFont = "App font"
    open val quranFont = "Quran font"
    open val textSize = "Text size"
    open val sizeSmall = "Small"
    open val sizeDefault = "Default"
    open val sizeLarge = "Large"
    open val sizeLarger = "Larger"
    open val systemFont = "System"
    open val fontSample = "Prayer times · 12:10"
    open val onlyArabic = "Arabic only"
    open val prayerTimes = "Prayer times"
    open val timeCorrection = "Time correction"
    open val timeCorrectionHint = "Add or remove minutes if your mosque differs."
    open val oneMinEarlier = "One minute earlier"
    open val oneMinLater = "One minute later"
    open val timetable = "Timetable"
    open val usingUploaded = "Using your uploaded timetable."
    open val calculatedAstro = "Calculated astronomically."
    open val officialSource = "Official Amozhgary timetable (amozhgary.tv)."
    open val uploadJson = "Upload Amozhgary JSON"
    open val exportJson = "Export this city as JSON"
    open val downloadLatest = "Download latest from Amozhgary"
    open val removeUploaded = "Remove uploaded timetables"
    open fun updatedDays(days: String, cities: String, one: Boolean) = "Updated $days days for $cities ${if (one) "city" else "cities"}."
    open fun cannotRead(why: String) = "Could not read this file: $why"
    open val savedExport = "Saved. Edit it and upload it again to change times."
    open fun couldNotSave(why: String) = "Could not save: $why"
    open val downloading = "Downloading…"
    open val timetableUpdated = "Timetable updated."
    open val downloadUnavailable = "Download unavailable. Showing saved times."
    open val uploadsRemoved = "Uploaded timetables removed."
    open val showMore = "Show more"
    open val showLess = "Show less"

    // Updates
    open val updates = "Updates"
    open val about = "About"
    open fun version(v: String) = "Version $v"
    open val checkNow = "Check for updates"
    open val checking = "Checking…"
    open val upToDate = "You have the latest version."
    open fun updateAvailable(v: String) = "Version $v is available"
    open val downloadUpdate = "Download update"
    open fun downloadingUpdate(percent: String) = "Downloading… $percent%"
    open fun readyToInstall(v: String) = "Version $v is ready to install"
    open val installNow = "Install now"
    open val installing = "Installing…"
    open fun updateFailed(why: String) = "Update failed: $why"
    open val checkFailed = "Could not reach GitHub. Try again later."
    open val autoCheck = "Check for updates automatically"
    open val autoCheckHint = "Looks for a new release on GitHub when you open the app"
    open val autoInstall = "Download and install automatically"
    open val autoInstallHint = "Downloads new versions and opens the installer by itself"
    open val allowInstallTitle = "Allow installing updates"
    open val allowInstallBody = "Android asks once for permission to install updates from Kati Bang. Turn on \"Allow from this source\", then come back."
    open val openSettings = "Open settings"
    open val later = "Later"
    open val whatsNew = "What's new"
    open val updateBadSignature = "The downloaded file did not match. Try again."
    open val credits = "Timetables: Amozhgary. Quran text: Tanzil (tanzil.net). Translations: quran-api. Recitations: EveryAyah. Fonts: SIL Open Font License."

    // Tools
    open val myPrayersWeek = "My prayers this week"
    open val tickHint = "Tick each prayer on the Today page after its time."
    open val qibla = "Qibla"
    open val tasbih = "Tasbih"
    open val reset = "Reset"
    open val noCoordinates = "Qibla needs coordinates, which this town does not have. Choose a nearby larger city."
    open fun noCompass(degrees: String) = "No compass in this phone. Qibla is $degrees° from north."
    open val facingQibla = "You are facing the Qibla"
    open fun turnRight(degrees: String) = "Turn right $degrees°"
    open fun turnLeft(degrees: String) = "Turn left $degrees°"
    open val holdFlat = "Hold the phone flat, away from metal."

    // Quran
    open val searchSurah = "Search surah by name or number"
    open val continueReading = "Continue reading"
    open fun ayahs(n: String) = "$n verses"
    open fun ayahRef(surah: String, ayah: String) = "$surah · verse $ayah"
    open val makki = "Meccan"
    open val madani = "Medinan"
    open fun juz(n: String) = "Juz $n"
    open val surahsTab = "Surahs"
    open val juzTab = "Juz"
    open val bookmarksTab = "Bookmarks"
    open val noBookmarks = "Tap the bookmark on any verse to keep it here."
    open val translation = "Translation"
    open val translationName = "Sahih International"
    open val downloadTranslation = "Download translation"
    open val downloadingTranslation = "Downloading translation…"
    open val translationFailed = "Could not download the translation. Check the internet and try again."
    open val translationHint = "Downloaded once, then works offline."
    open val quranTextSize = "Verse size"
    open val reciter = "Reciter"
    open val play = "Play"
    open val pause = "Pause"
    open val playFromHere = "Play from this verse"
    open val bookmark = "Bookmark"
    open val removeBookmark = "Remove bookmark"
    open val copy = "Copy"
    open val copied = "Copied"
    open val share = "Share"
    open val audioFailed = "Could not play the recitation. Check the internet."
    open val readerSettings = "Reading settings"
    open val nextSurah = "Next surah"
    open val previousSurah = "Previous surah"
    open val surah = "Surah"

    // Google Fonts
    open val googleFonts = "Google Fonts"
    open val googleFontsHint = "Download any font from Google Fonts and use it like the built-in ones. It works offline after that."
    open val searchFonts = "Search fonts"
    open val downloadFont = "Download"
    open val installedFont = "Downloaded"
    open val typedFont = "Download this name"
    open val fromGoogleFonts = "From Google Fonts"
    open val removeFont = "Remove font"
    open val catalogOffline = "Could not load the full list. Popular fonts are shown, or type a font's exact name."
    open fun fontNotFound(name: String) = "Google Fonts has no font called \"$name\"."
    open val fontFailed = "Could not download the font. Check the internet and try again."
    open fun fontMissingLetters(name: String) = "$name is downloaded, but it cannot draw this language's letters."

    // Short tab labels; the page titles use the full words.
    open val tabAlarms get() = alarms
    open val tabTools get() = tools

    object English : Strings()
}
