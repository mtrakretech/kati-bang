package io.github.katibang.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class QuranTab { Surahs, Juz, Bookmarks }

/** The surah's name as a reader of this language would look for it. */
private fun surahTitle(loc: Loc, surah: Surah) = when (loc.lang) {
    Lang.En -> surah.name
    else -> surah.arabic
}

@Composable
fun QuranPage(padding: PaddingValues) {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    val loc = LocalLoc.current
    val s = loc.s
    val colors = MaterialTheme.colorScheme
    val surahs by produceState(emptyList<Surah>()) { value = withContext(Dispatchers.IO) { Quran.surahs(context) } }
    var open by rememberSaveable { mutableIntStateOf(0) }
    var at by rememberSaveable { mutableIntStateOf(1) }
    var tab by rememberSaveable { mutableStateOf(QuranTab.Surahs) }
    var query by rememberSaveable { mutableStateOf("") }
    var marks by remember { mutableStateOf(prefs.bookmarks) }
    val last = remember(open) { prefs.lastRead }

    if (open > 0 && surahs.isNotEmpty()) {
        BackHandler { open = 0 }
        Reader(surahs, open, at, padding, { open = it; at = 1 }, { marks = prefs.bookmarks }) { open = 0 }
        return
    }

    fun go(surah: Int, verse: Int) {
        at = verse
        open = surah
    }

    LazyColumn(contentPadding = padding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text(s.quran, style = MaterialTheme.typography.headlineMedium) }
        if (last != null && surahs.isNotEmpty()) {
            item {
                val surah = surahs[last.first - 1]
                Box(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge).background(sky("isha"))
                        .clickable { go(last.first, last.second) }.padding(20.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(s.continueReading, color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelLarge)
                            Text(surahTitle(loc, surah), color = androidx.compose.ui.graphics.Color.White, style = MaterialTheme.typography.headlineSmall)
                            Text(
                                s.ayahRef(loc.num(surah.number), loc.num(last.second)),
                                color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.85f),
                            )
                        }
                        Icon(Icons.AutoMirrored.Rounded.MenuBook, null, Modifier.size(40.dp), tint = androidx.compose.ui.graphics.Color.White)
                    }
                }
            }
        }
        item {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                val tabs = listOf(QuranTab.Surahs to s.surahsTab, QuranTab.Juz to s.juzTab, QuranTab.Bookmarks to s.bookmarksTab)
                tabs.forEachIndexed { index, (value, label) ->
                    SegmentedButton(tab == value, { tab = value }, SegmentedButtonDefaults.itemShape(index, tabs.size)) { Text(label, maxLines = 1) }
                }
            }
        }
        when (tab) {
            QuranTab.Surahs -> {
                item {
                    OutlinedTextField(
                        query, { query = it }, Modifier.fillMaxWidth(),
                        label = { Text(s.searchSurah) }, singleLine = true,
                        leadingIcon = { Icon(Icons.Rounded.Search, null) }, shape = MaterialTheme.shapes.large,
                    )
                }
                val q = query.trim().lowercase()
                val shown = surahs.filter {
                    q.isEmpty() || q == it.number.toString() || q in it.name.lowercase() || q in it.meaning.lowercase() ||
                        q in it.arabic || q in stripMarks(it.arabic)
                }
                if (surahs.isEmpty()) item { CircularProgressIndicator(Modifier.padding(24.dp)) }
                items(shown, key = { it.number }) { surah -> SurahRow(loc, surah) { go(surah.number, 1) } }
            }
            QuranTab.Juz -> {
                itemsIndexed(Quran.juz(context)) { index, (surah, verse) ->
                    val first = surahs.getOrNull(surah - 1) ?: return@itemsIndexed
                    Card(
                        onClick = { go(surah, verse) },
                        colors = CardDefaults.cardColors(colors.surfaceContainer),
                        shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Badge(loc.num(index + 1))
                            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                                Text(s.juz(loc.num(index + 1)), style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "${surahTitle(loc, first)} · ${loc.num(verse)}",
                                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
            QuranTab.Bookmarks -> {
                if (marks.isEmpty()) item { Text(s.noBookmarks, color = colors.onSurfaceVariant, modifier = Modifier.padding(8.dp)) }
                items(marks, key = { it }) { mark ->
                    val surah = mark.substringBefore(':').toIntOrNull()?.let { surahs.getOrNull(it - 1) } ?: return@items
                    val verse = mark.substringAfter(':').toIntOrNull() ?: 1
                    Card(
                        onClick = { go(surah.number, verse) },
                        colors = CardDefaults.cardColors(colors.surfaceContainer),
                        shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Bookmark, null, tint = colors.primary)
                            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                                Text(surahTitle(loc, surah), style = MaterialTheme.typography.titleMedium)
                                Text(s.ayahRef(loc.num(surah.number), loc.num(verse)), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                            }
                            IconButton({
                                prefs.bookmarks = prefs.bookmarks - mark
                                marks = prefs.bookmarks
                            }) { Icon(Icons.Rounded.BookmarkBorder, s.removeBookmark) }
                        }
                    }
                }
            }
        }
    }
}

/** Arabic without its vowel marks, so a search for "الفاتحة" finds "الْفَاتِحَةِ". */
private fun stripMarks(text: String) = text.filter { it !in 'ً'..'ٟ' && it != 'ٰ' && it != 'ـ' }

@Composable
private fun Badge(text: String) {
    Box(
        Modifier.size(40.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer) }
}

@Composable
private fun SurahRow(loc: Loc, surah: Surah, open: () -> Unit) {
    val s = loc.s
    val colors = MaterialTheme.colorScheme
    Card(
        onClick = open, colors = CardDefaults.cardColors(colors.surfaceContainer),
        shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Badge(loc.num(surah.number))
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(surahTitle(loc, surah), style = MaterialTheme.typography.titleMedium)
                Text(
                    listOfNotNull(
                        surah.meaning.takeIf { loc.lang == Lang.En },
                        if (surah.makki) s.makki else s.madani,
                        s.ayahs(loc.num(surah.verses)),
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                )
            }
            Text(surah.arabic, style = TextStyle(fontFamily = LocalQuranFont.current, fontSize = 22.sp, color = colors.primary))
        }
    }
}

@Composable
private fun Reader(
    surahs: List<Surah>,
    number: Int,
    start: Int,
    padding: PaddingValues,
    switch: (Int) -> Unit,
    marksChanged: () -> Unit,
    close: () -> Unit,
) {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    val loc = LocalLoc.current
    val s = loc.s
    val colors = MaterialTheme.colorScheme
    val surah = surahs[number - 1]
    val verses by produceState(emptyList<String>(), surah) { value = withContext(Dispatchers.IO) { Quran.verses(context, surah) } }
    var size by remember { mutableIntStateOf(prefs.quranSize) }
    var showTranslation by remember { mutableStateOf(prefs.showTranslation) }
    var settings by remember { mutableStateOf(false) }
    var marks by remember { mutableStateOf(prefs.bookmarks.toSet()) }
    val translation by produceState<List<String>?>(null, loc.lang, Quran.version) {
        value = withContext(Dispatchers.IO) { Quran.translation(context, loc.lang) }
    }
    val list = rememberLazyListState()
    val quranFont = LocalQuranFont.current
    // Arabic readers already have the text; for them the translation is a plain tafsir.
    val playingHere = Recitation.surah == surah.number

    LaunchedEffect(surah.number, verses.isNotEmpty()) {
        if (verses.isNotEmpty() && start > 1) list.scrollToItem(start)
    }
    LaunchedEffect(Recitation.verse, playingHere) {
        if (playingHere && Recitation.verse > 0) list.animateScrollToItem(Recitation.verse)
    }
    DisposableEffect(Unit) { onDispose { Recitation.stop() } }
    // Remember where reading stopped: the first verse on screen.
    LaunchedEffect(list.firstVisibleItemIndex, surah.number) {
        val verse = list.firstVisibleItemIndex.coerceIn(1, surah.verses)
        prefs.lastRead = surah.number to verse
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(close) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, s.back) }
            Column(Modifier.weight(1f)) {
                Text(surahTitle(loc, surah), style = MaterialTheme.typography.titleLarge, maxLines = 1)
                Text(
                    "${s.juz(loc.num(Quran.juzOf(context, surah.number, 1)))} · ${s.ayahs(loc.num(surah.verses))}",
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                )
            }
            FilledTonalIconButton({
                when {
                    playingHere && Recitation.playing -> Recitation.pause()
                    playingHere -> Recitation.resume()
                    else -> Recitation.play(context, surah, list.firstVisibleItemIndex.coerceIn(1, surah.verses))
                }
            }) {
                Icon(if (playingHere && Recitation.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, s.play)
            }
            if (playingHere) IconButton({ Recitation.stop() }) { Icon(Icons.Rounded.Stop, s.pause) }
            IconButton({ settings = true }) { Icon(Icons.Rounded.Tune, s.readerSettings) }
        }
        if (Recitation.failed) {
            Text(s.audioFailed, Modifier.padding(horizontal = 20.dp), color = colors.error, style = MaterialTheme.typography.bodySmall)
        }
        LazyColumn(
            Modifier.weight(1f), state = list,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = padding.calculateBottomPadding()),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item {
                Column(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge).background(sky("fajr")).padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        "سُورَةُ ${surah.arabic}",
                        style = TextStyle(fontFamily = quranFont, fontSize = 30.sp, color = androidx.compose.ui.graphics.Color.White),
                    )
                    if (loc.lang == Lang.En) {
                        Text("${surah.name} · ${surah.meaning}", color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.85f))
                    }
                    if (surah.number != 1 && surah.number != 9) {
                        Text(
                            BASMALA, Modifier.padding(top = 12.dp),
                            style = TextStyle(fontFamily = quranFont, fontSize = 24.sp, color = androidx.compose.ui.graphics.Color.White),
                        )
                    }
                }
            }
            itemsIndexed(verses) { index, text ->
                val verse = index + 1
                val mark = "${surah.number}:$verse"
                val current = playingHere && Recitation.verse == verse
                Column(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large)
                        .background(if (current) colors.primaryContainer.copy(alpha = 0.5f) else colors.surface)
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                ) {
                    Text(
                        "$text ۝${arabicDigits(verse)}",
                        Modifier.fillMaxWidth(),
                        style = TextStyle(
                            fontFamily = quranFont, fontSize = size.sp, lineHeight = (size * 1.9f).sp,
                            textDirection = TextDirection.Rtl, textAlign = TextAlign.Start, color = colors.onSurface,
                        ),
                    )
                    val meaning = translation?.getOrNull(surah.start + index)
                    if (showTranslation && meaning != null) {
                        Text(
                            meaning, Modifier.fillMaxWidth().padding(top = 8.dp),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                textDirection = if (loc.lang.rtl) TextDirection.Rtl else TextDirection.Ltr,
                            ),
                            color = colors.onSurfaceVariant,
                        )
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(loc.num(verse), style = MaterialTheme.typography.labelMedium, color = colors.outline)
                        Spacer(Modifier.weight(1f))
                        IconButton({ Recitation.play(context, surah, verse) }) {
                            Icon(Icons.Rounded.PlayArrow, s.playFromHere, tint = colors.onSurfaceVariant)
                        }
                        IconButton({
                            val now = prefs.bookmarks
                            prefs.bookmarks = if (mark in now) now - mark else now + mark
                            marks = prefs.bookmarks.toSet()
                            marksChanged()
                        }) {
                            Icon(
                                if (mark in marks) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                if (mark in marks) s.removeBookmark else s.bookmark,
                                tint = if (mark in marks) colors.primary else colors.onSurfaceVariant,
                            )
                        }
                        IconButton({
                            context.getSystemService(ClipboardManager::class.java)
                                .setPrimaryClip(ClipData.newPlainText(s.quran, quote(surah, verse, text, meaning)))
                            Toast.makeText(context, s.copied, Toast.LENGTH_SHORT).show()
                        }) { Icon(Icons.Rounded.ContentCopy, s.copy, tint = colors.onSurfaceVariant) }
                        IconButton({
                            val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                                .putExtra(Intent.EXTRA_TEXT, quote(surah, verse, text, meaning))
                            context.startActivity(Intent.createChooser(send, s.share))
                        }) { Icon(Icons.Rounded.Share, s.share, tint = colors.onSurfaceVariant) }
                    }
                }
                HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.5f))
            }
            item {
                Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (surah.number > 1) {
                        FilledTonalButton({ switch(surah.number - 1) }, Modifier.weight(1f)) { Text(s.previousSurah) }
                    }
                    if (surah.number < 114) {
                        FilledTonalButton({ switch(surah.number + 1) }, Modifier.weight(1f)) { Text(s.nextSurah) }
                    }
                }
            }
        }
    }

    if (settings) {
        Sheet({ settings = false }) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(s.readerSettings, style = MaterialTheme.typography.headlineSmall)
                Text(s.quranTextSize, style = MaterialTheme.typography.titleSmall)
                Slider(size.toFloat(), {
                    size = it.toInt()
                    prefs.quranSize = size
                }, valueRange = 18f..44f)
                Text(
                    BASMALA, Modifier.fillMaxWidth(),
                    style = TextStyle(fontFamily = quranFont, fontSize = size.sp, textDirection = TextDirection.Rtl, color = colors.onSurface),
                )
                HorizontalDivider()
                Toggle(s.translation, showTranslation, Quran.translationName(loc.lang)) {
                    showTranslation = it
                    prefs.showTranslation = it
                }
                if (showTranslation && translation == null) {
                    Text(s.translationHint, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    if (Quran.downloading) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            Text(s.downloadingTranslation)
                        }
                    } else {
                        FilledTonalButton({ Quran.download(context, loc.lang) }, Modifier.fillMaxWidth()) { Text(s.downloadTranslation) }
                    }
                    if (Quran.failed) Text(s.translationFailed, color = colors.error, style = MaterialTheme.typography.bodySmall)
                }
                HorizontalDivider()
                Text(s.reciter, style = MaterialTheme.typography.titleSmall)
                var chosen by remember { mutableStateOf(prefs.reciter) }
                RECITERS.forEach { who ->
                    Row(
                        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable {
                            chosen = who.id
                            prefs.reciter = who.id
                            if (Recitation.playing) Recitation.play(context, surah, Recitation.verse.coerceAtLeast(1))
                        }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        androidx.compose.material3.RadioButton(chosen == who.id, null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (loc.lang == Lang.En) who.english else who.arabic)
                    }
                }
            }
        }
    }
}

private fun quote(surah: Surah, verse: Int, text: String, meaning: String?) =
    buildString {
        append(text).append(" ۝").append(arabicDigits(verse))
        if (!meaning.isNullOrBlank()) append("\n\n").append(meaning)
        append("\n\n").append("${surah.name} ${surah.number}:$verse")
    }
