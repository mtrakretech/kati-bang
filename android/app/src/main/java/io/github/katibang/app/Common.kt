package io.github.katibang.app

import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.WbTwilight
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

enum class Page(val icon: ImageVector) {
    Today(Icons.Rounded.WbTwilight),
    Calendar(Icons.Rounded.CalendarMonth),
    Alarms(Icons.Rounded.Alarm),
    Quran(Icons.AutoMirrored.Rounded.MenuBook),
    Tools(Icons.Rounded.Explore),
    Settings(Icons.Rounded.Settings);

    fun label(s: Strings) = when (this) {
        Today -> s.today
        Calendar -> s.calendar
        Alarms -> s.tabAlarms
        Quran -> s.quran
        Tools -> s.tabTools
        Settings -> s.settings
    }
}

/** A floating translucent capsule with a sliding highlight, in the style of iOS tab bars. */
@Composable
fun GlassTabBar(selected: Page, select: (Page) -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val s = LocalLoc.current.s
    Surface(
        modifier.navigationBarsPadding().padding(horizontal = 12.dp, vertical = 10.dp).fillMaxWidth(),
        shape = CircleShape,
        color = colors.surfaceContainerHigh.copy(alpha = 0.93f),
        border = BorderStroke(1.dp, colors.onSurface.copy(alpha = 0.12f)),
        shadowElevation = 14.dp,
    ) {
        BoxWithConstraints(Modifier.padding(6.dp).height(56.dp)) {
            val item = maxWidth / Page.entries.size
            val x by animateDpAsState(item * selected.ordinal, spring(dampingRatio = 0.75f, stiffness = 380f), label = "tab")
            // A rounded pill inside the bar, so it never reaches past the bar's edge.
            Box(
                Modifier.offset(x = x).width(item).fillMaxHeight().padding(horizontal = 2.dp, vertical = 2.dp)
                    .background(colors.primary.copy(alpha = 0.18f), RoundedCornerShape(22.dp)),
            )
            Row {
                Page.entries.forEach { page ->
                    val tint = if (page == selected) colors.primary else colors.onSurfaceVariant
                    val label = MaterialTheme.typography.labelSmall
                    Column(
                        Modifier.width(item).fillMaxHeight().clip(RoundedCornerShape(22.dp)).clickable { select(page) }
                            .padding(horizontal = 3.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(page.icon, null, Modifier.size(22.dp), tint = tint)
                        // Long words in any language or font shrink to fit instead of being cut.
                        BasicText(
                            page.label(s),
                            style = label.copy(color = tint, textAlign = TextAlign.Center),
                            maxLines = 1,
                            softWrap = false,
                            autoSize = TextAutoSize.StepBased(
                                minFontSize = 6.sp,
                                maxFontSize = if (label.fontSize.isSp) label.fontSize else 11.sp,
                                stepSize = 0.25.sp,
                            ),
                        )
                    }
                }
            }
        }
    }
}

/** Screenshot tests cannot capture popup windows, so they draw sheets inline. */
val LocalInlineSheets = staticCompositionLocalOf { false }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(close: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    if (LocalInlineSheets.current) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLow) { Column(content = content) }
    } else {
        ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), content = content)
    }
}

@Composable
fun Section(title: String, icon: ImageVector? = null, content: @Composable ColumnScope.() -> Unit) {
    Column {
        Row(Modifier.padding(start = 8.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, null, Modifier.padding(end = 6.dp).size(18.dp), tint = MaterialTheme.colorScheme.primary)
            }
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        }
        Card(
            colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainer),
            shape = MaterialTheme.shapes.large,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
        }
    }
}

@Composable
fun Toggle(label: String, checked: Boolean, hint: String? = null, set: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable { set(!checked) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (hint != null) {
                Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked, set)
    }
}

/** The current time, updated on each second. */
@Composable
fun clock(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000 - System.currentTimeMillis() % 1000)
            now = System.currentTimeMillis()
        }
    }
    return now
}

/** A row that opens something, with a value or hint under its label. */
@Composable
fun LinkRow(label: String, value: String? = null, icon: ImageVector? = null, open: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(onClick = open).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, Modifier.padding(end = 12.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (value != null) {
                Text(value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Icon(
            Icons.AutoMirrored.Rounded.KeyboardArrowRight, null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
