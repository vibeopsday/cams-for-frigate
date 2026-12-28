package app.cams.client.ui

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.cams.client.R
import app.cams.client.domain.AlertDay
import app.cams.client.domain.monthCells
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import java.util.Locale

/** The language in use, which can be another than the phone's. */
@Composable
internal fun currentLocale(): Locale = LocalConfiguration.current.locales[0]

/** Formats the fields of [skeleton] (e.g. "EEEEdMMM") in the order usual for [locale]. */
internal fun localFormat(skeleton: String, locale: Locale): DateTimeFormatter =
    DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale)

/** Picks a day. Material's own picker cannot mark days, so this one shows which have alerts and which have new ones. */
@Composable
internal fun AlertCalendar(days: Map<LocalDate, AlertDay>, selected: LocalDate, today: LocalDate, onPick: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    var picked by remember { mutableStateOf(selected) }
    var month by remember { mutableStateOf(YearMonth.from(selected)) }
    val locale = currentLocale()
    val firstDay = WeekFields.of(locale).firstDayOfWeek
    val oldest = days.keys.minOrNull()?.let(YearMonth::from)
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { onPick(picked) }) { Text(stringResource(R.string.go_to_date)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        month.atDay(1).format(localFormat("LLLLyyyy", locale)).replaceFirstChar { it.titlecase(locale) },
                        style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f),
                    )
                    IconButton(enabled = oldest == null || month > oldest, onClick = { month = month.minusMonths(1) }) { Icon(Icons.ChevronLeft, contentDescription = stringResource(R.string.previous_month)) }
                    IconButton(enabled = month < YearMonth.from(today), onClick = { month = month.plusMonths(1) }) { Icon(Icons.ChevronRight, contentDescription = stringResource(R.string.next_month)) }
                }
                Row(Modifier.clearAndSetSemantics { }) {
                    for (i in 0L..6L) Text(firstDay.plus(i).getDisplayName(TextStyle.NARROW_STANDALONE, locale), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                }
                // Always six weeks, so the dialog does not change size from month to month.
                val cells = monthCells(month, firstDay)
                for (week in 0..5) Row {
                    for (i in 0..6) {
                        val day = cells.getOrNull(week * 7 + i)
                        Box(Modifier.weight(1f).aspectRatio(1f)) {
                            if (day != null) DayCell(day, days[day], day == picked, day == today, enabled = day <= today, locale) { picked = day }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Legend(MaterialTheme.colorScheme.onSurfaceVariant, stringResource(R.string.calendar_events))
                    Legend(MaterialTheme.colorScheme.primary, stringResource(R.string.calendar_new))
                }
            }
        },
    )
}

@Composable
private fun DayCell(day: LocalDate, alerts: AlertDay?, picked: Boolean, today: Boolean, enabled: Boolean, locale: Locale, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val spoken = listOfNotNull(
        day.format(localFormat("EEEEdMMMM", locale)),
        alerts?.let { pluralStringResource(R.plurals.day_events, it.total, it.total) },
        alerts?.takeIf { it.new > 0 }?.let { newCountText(it.new) },
    ).joinToString()
    Box(
        Modifier.fillMaxWidth().aspectRatio(1f).clip(CircleShape)
            .background(if (picked) scheme.primary else Color.Transparent)
            .then(if (today) Modifier.border(1.dp, scheme.primary, CircleShape) else Modifier)
            .selectable(picked, enabled = enabled, onClick = onClick)
            .semantics { contentDescription = spoken },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "${day.dayOfMonth}", style = MaterialTheme.typography.bodyMedium, fontWeight = if (picked) FontWeight.Bold else null,
            color = if (picked) scheme.onPrimary else if (enabled) scheme.onSurface else scheme.outline,
            modifier = Modifier.clearAndSetSemantics { },
        )
        if (alerts != null) {
            val dot = if (picked) scheme.onPrimary else if (alerts.new > 0) scheme.primary else scheme.onSurfaceVariant
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp).size(5.dp).clip(CircleShape).background(dot))
        }
    }
}

@Composable
private fun Legend(color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(color))
        Text(text, style = MaterialTheme.typography.bodySmall)
    }
}
