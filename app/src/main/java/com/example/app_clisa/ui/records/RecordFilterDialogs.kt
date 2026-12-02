package com.example.app_clisa.ui.records

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.app_clisa.ui.registration.RegisterIcon
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val Navy = Color(0xFF031329)
private val Blue = Color(0xFF0061FF)
private val Cyan = Color(0xFF00AAFF)
private val White = Color(0xFFF1F5FF)
private val Muted = Color(0xFFABC7EC)
private val Border = Color(0xFF07568B)
private val CalendarLocale = Locale.forLanguageTag("es-PE")
private val Lima = ZoneId.of("America/Lima")

internal enum class RecordPeriod(val label: String) {
    ALL("Todos"), TODAY("Hoy"), LAST_7("Últimos 7 días"), LAST_30("Últimos 30 días"),
    THIS_MONTH("Este mes"), PREVIOUS_MONTH("Mes anterior"), CUSTOM("Personalizado")
}

internal data class RecordDateFilter(val period: RecordPeriod = RecordPeriod.ALL,
    val start: LocalDate? = null, val end: LocalDate? = null) {
    fun bounds(today: LocalDate = LocalDate.now(Lima)): Pair<LocalDate, LocalDate>? = when (period) {
        RecordPeriod.ALL -> null
        RecordPeriod.TODAY -> today to today
        RecordPeriod.LAST_7 -> today.minusDays(6) to today
        RecordPeriod.LAST_30 -> today.minusDays(29) to today
        RecordPeriod.THIS_MONTH -> today.withDayOfMonth(1) to today
        RecordPeriod.PREVIOUS_MONTH -> today.minusMonths(1).withDayOfMonth(1) to today.withDayOfMonth(1).minusDays(1)
        RecordPeriod.CUSTOM -> if (start != null && end != null && end >= start) start to end else null
    }
}

@Composable
internal fun RecordDateFilterDialog(applied: RecordDateFilter, onDismiss: () -> Unit, onApply: (RecordDateFilter) -> Unit) {
    var period by rememberSaveable { mutableStateOf(applied.period.name) }
    var startText by rememberSaveable { mutableStateOf(applied.start?.toString().orEmpty()) }
    var endText by rememberSaveable { mutableStateOf(applied.end?.toString().orEmpty()) }
    var selectingEnd by rememberSaveable { mutableStateOf(false) }
    var monthText by rememberSaveable { mutableStateOf(YearMonth.from(applied.start ?: LocalDate.now(Lima)).toString()) }
    val chosen = RecordPeriod.valueOf(period)
    val start = startText.takeIf(String::isNotBlank)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    val end = endText.takeIf(String::isNotBlank)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    val valid = chosen != RecordPeriod.CUSTOM || (start != null && end != null && end >= start && end <= start.plusDays(365))
    val month = YearMonth.parse(monthText)
    val first = month.atDay(1).minusDays((month.atDay(1).dayOfWeek.value - 1).toLong())
    val cellCount = ((month.atDay(1).dayOfWeek.value - 1 + month.lengthOfMonth() + 6) / 7) * 7
    val days = remember(month) { List(cellCount) { first.plusDays(it.toLong()) } }
    val spoken = remember { DateTimeFormatter.ofPattern("d 'de' MMMM 'de' yyyy", CalendarLocale) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.padding(horizontal = 16.dp, vertical = 20.dp).widthIn(max = 420.dp).fillMaxWidth(),
            shape = RoundedCornerShape(26.dp), color = Navy, border = BorderStroke(1.dp, Border), tonalElevation = 0.dp) {
            Column(Modifier.heightIn(max = 760.dp).verticalScroll(rememberScrollState())) {
                Box(Modifier.fillMaxWidth().height(5.dp).background(Brush.horizontalGradient(listOf(Color.Transparent, Blue, Cyan, Color.Transparent))))
                Column(Modifier.padding(horizontal = 16.dp).padding(top = 16.dp, bottom = 14.dp)) {
                    Text("Filtrar por fecha", color = White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(10.dp))
                    RecordPeriod.entries.forEach { option ->
                        val active = option == chosen
                        Surface(onClick = { period = option.name }, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            shape = RoundedCornerShape(11.dp), color = if (active) Color(0xFF082D58) else Color.Transparent,
                            border = BorderStroke(1.dp, if (active) Cyan else Color.Transparent)) {
                            Row(Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                RadioButton(selected = active, onClick = { period = option.name }, colors = RadioButtonDefaults.colors(selectedColor = Cyan, unselectedColor = Muted))
                                Text(option.label, color = if (active) White else Muted, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                    if (chosen == RecordPeriod.CUSTOM) {
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            DateEndpoint("Desde", start?.format(DateTimeFormatter.ofPattern("dd/MM/yyyy")) ?: "Selecciona", !selectingEnd, Modifier.weight(1f)) {
                                selectingEnd = false
                            }
                            DateEndpoint("Hasta", end?.format(DateTimeFormatter.ofPattern("dd/MM/yyyy")) ?: "Selecciona", selectingEnd, Modifier.weight(1f)) {
                                selectingEnd = true
                            }
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            MonthArrow(false) { monthText = month.minusMonths(1).toString() }
                            Text(month.format(DateTimeFormatter.ofPattern("MMMM yyyy", CalendarLocale)).replaceFirstChar { it.titlecase(CalendarLocale) },
                                color = White, textAlign = TextAlign.Center, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            MonthArrow(true) { monthText = month.plusMonths(1).toString() }
                        }
                        Row(Modifier.fillMaxWidth()) { listOf("L", "M", "X", "J", "V", "S", "D").forEach {
                            Text(it, color = Muted, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.weight(1f).padding(vertical = 5.dp))
                        } }
                        days.chunked(7).forEach { week -> Row(Modifier.fillMaxWidth()) { week.forEach { day ->
                            val endpoint = day == start || day == end
                            val inRange = start != null && end != null && day >= start && day <= end
                            Box(Modifier.weight(1f).height(42.dp).background(if (inRange && !endpoint) Blue.copy(alpha = .16f) else Color.Transparent)
                                .clip(RoundedCornerShape(8.dp)).semantics { contentDescription = day.format(spoken); selected = endpoint }
                                .clickable(role = Role.Button) {
                                    if (!selectingEnd) {
                                        startText = day.toString()
                                        if (end != null && end < day) endText = ""
                                        selectingEnd = true
                                    } else if (start == null || day < start) {
                                        startText = day.toString()
                                        endText = ""
                                    } else {
                                        endText = day.toString()
                                        selectingEnd = false
                                    }
                                    monthText = YearMonth.from(day).toString()
                                }, contentAlignment = Alignment.Center) {
                                Box(Modifier.size(32.dp).background(if (endpoint) Blue else Color.Transparent, CircleShape), contentAlignment = Alignment.Center) {
                                    Text(day.dayOfMonth.toString(), color = when { endpoint -> White; YearMonth.from(day) == month -> Muted; else -> Muted.copy(alpha = .35f) }, fontSize = 13.sp)
                                }
                            }
                        } } }
                        if (!valid) Text("Selecciona un período válido de hasta 366 días.", color = Color(0xFFFFAB13), style = MaterialTheme.typography.bodySmall)
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, Border),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Muted)) { Text("Cancelar") }
                        Button(onClick = { onApply(RecordDateFilter(chosen, start, end)) }, enabled = valid, modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp), colors = ButtonDefaults.buttonColors(containerColor = Blue, contentColor = White)) { Text("Aplicar") }
                    }
                }
            }
        }
    }
}

@Composable
internal fun RecordReceiverFilterDialog(applied: String, options: List<String>, onDismiss: () -> Unit, onApply: (String) -> Unit) {
    var selected by rememberSaveable { mutableStateOf(applied) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.padding(horizontal = 16.dp, vertical = 24.dp).widthIn(max = 420.dp).fillMaxWidth().heightIn(max = 720.dp),
            shape = RoundedCornerShape(26.dp), color = Navy, border = BorderStroke(1.dp, Border), tonalElevation = 0.dp) {
            Column(Modifier.fillMaxHeight()) {
                Box(Modifier.fillMaxWidth().height(5.dp).background(Brush.horizontalGradient(listOf(Color.Transparent, Blue, Cyan, Color.Transparent))))
                Text("Filtrar por receptor", color = White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp))
                LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("receiver-options"), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                    val values = listOf("") + options.distinct().sorted()
                    items(values) { value ->
                        val active = selected == value
                        Surface(onClick = { selected = value }, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp), shape = RoundedCornerShape(10.dp),
                            color = if (active) Color(0xFF082D58) else Color.Transparent,
                            border = BorderStroke(1.dp, if (active) Cyan else Color.Transparent)) {
                            Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(active, onClick = { selected = value }, colors = RadioButtonDefaults.colors(selectedColor = Cyan, unselectedColor = Muted))
                                Text(value.ifBlank { "Todos" }, color = if (active) White else Muted, modifier = Modifier.padding(start = 8.dp))
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, Border),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Muted)) { Text("Cancelar") }
                    Button(onClick = { onApply(selected) }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Blue, contentColor = White)) { Text("Aplicar") }
                }
            }
        }
    }
}

@Composable
private fun DateEndpoint(label: String, date: String, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Surface(onClick = onClick, modifier = modifier, shape = RoundedCornerShape(12.dp), color = if (active) Color(0xFF082D58) else Color(0xFF051C36),
        border = BorderStroke(1.dp, if (active) Cyan else Border)) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(label, color = if (active) Cyan else Muted, style = MaterialTheme.typography.labelSmall)
            Text(date, color = White, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun MonthArrow(next: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(42.dp).background(Color(0xFF06203D), CircleShape)) {
        RegisterIcon("back", White, if (next) "Mes siguiente" else "Mes anterior", 20.dp,
            Modifier.rotate(if (next) 180f else 0f))
    }
}
