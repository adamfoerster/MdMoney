package com.mdmoney.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mdmoney.LocalCurrencySymbol
import com.mdmoney.LocalDecimalSeparator
import com.mdmoney.LocalStrings
import com.mdmoney.data.formatMoney
import com.mdmoney.data.parseAmount
import com.mdmoney.domain.Ledger
import com.mdmoney.domain.LedgerEntry
import com.mdmoney.domain.categoryTitle
import com.mdmoney.ui.AppModel
import com.mdmoney.ui.OneOffDates
import com.mdmoney.ui.OneOffState
import com.mdmoney.ui.components.Icons24
import com.mdmoney.ui.components.LineIcon
import com.mdmoney.ui.components.chipRowScroll
import com.mdmoney.ui.theme.D
import com.mdmoney.ui.theme.LocalReinoType

private val Plum = Color(0xFF463A6B)
private val Field = Color(0xFFC9C0AF)
private val ChipBorder = Color(0xFFD6CDBC)
private val AddBorder = Color(0xFFB8AE9A)

/**
 * Records one purchase. It lands as a row in `<year> <Mon> - <group>.md` rather than a note of its
 * own, so a month of coffees stays one file. Two pages, like the expense editor: the form, and the
 * category picker it opens.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OneOffSheet(model: AppModel, state: OneOffState) {
    val s = LocalStrings.current
    val sep = LocalDecimalSeparator.current
    val cur = LocalCurrencySymbol.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val year = state.year

    var group by remember { mutableStateOf(state.group) }
    var category by remember { mutableStateOf<String?>(null) }
    var date by remember { mutableStateOf(state.date) }
    var note by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    var transfer by remember { mutableStateOf(false) }
    var target by remember { mutableStateOf(state.otherAccounts.singleOrNull()) }
    var picking by remember { mutableStateOf(false) }
    var showAllGroups by remember { mutableStateOf(false) }
    var typingGroup by remember { mutableStateOf(state.knownGroups.isEmpty() || (state.group.isNotBlank() && state.group !in state.knownGroups)) }
    var pickingDay by remember { mutableStateOf(false) }

    val value = parseAmount(amount)
    val ready = (if (transfer) target != null else group.isNotBlank()) && value != null && date.length == 8

    ModalBottomSheet(
        onDismissRequest = { model.closeOneOff() },
        sheetState = sheetState,
        containerColor = D.bg,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
    ) {
        if (picking) {
            CategoryPickerPage(
                categories = state.knownCategories,
                mostUsed = state.mostUsed,
                selected = category,
                onPick = { category = it; picking = false },
                onBack = { picking = false },
            )
            return@ModalBottomSheet
        }

        Column(Modifier.fillMaxWidth()) {
            // The form outgrows a phone's sheet; it scrolls while Save stays pinned beneath it.
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f).padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "${state.accountTitle} · ${s.month(state.month)} $year".uppercase(),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            color = D.soft,
                        )
                        Text(
                            s.oneOffTitle,
                            style = TextStyle(fontFamily = LocalReinoType.current.serif, fontWeight = FontWeight.SemiBold, fontSize = 28.sp, lineHeight = 30.sp),
                            color = D.ink,
                        )
                        Text(s.oneOffHint, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp), color = D.soft)
                    }
                    Box(Modifier.size(44.dp).clip(RoundedCornerShape(999.dp)).clickable { model.closeOneOff() }, contentAlignment = Alignment.Center) {
                        LineIcon(Icons24.Close, D.ink, size = 20.dp, strokeWidth = 2f)
                    }
                }

                Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    Labelled(s.amountLabel) { BigMoneyInput(amount, { amount = it }, cur) }

                    LabelledOptional(s.noteLabel, s.optional) {
                        SheetInput(note, { note = it }, placeholder = s.notePlaceholder)
                    }

                    Labelled(s.dateLabel) {
                        val yesterday = OneOffDates.dayBefore(state.today)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            // Today/Yesterday only when they land in the ledger this sheet writes to.
                            if (OneOffDates.inMonth(state.today, year, state.month)) {
                                Chip(s.today, on = date == state.today) { date = state.today; pickingDay = false }
                            }
                            if (OneOffDates.inMonth(yesterday, year, state.month)) {
                                Chip(s.yesterday, on = date == yesterday) { date = yesterday; pickingDay = false }
                            }
                            Row(
                                Modifier.weight(1f).height(36.dp).clip(RoundedCornerShape(999.dp)).background(D.card)
                                    .border(1.dp, if (pickingDay) D.ink else ChipBorder, RoundedCornerShape(999.dp))
                                    .clickable { pickingDay = !pickingDay }.padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    if (date.length == 8) OneOffDates.label(date, s) else s.pickDate,
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, fontFeatureSettings = "tnum"),
                                    color = D.ink,
                                    modifier = Modifier.weight(1f),
                                )
                                LineIcon(Icons24.Annual, D.soft, size = 16.dp, strokeWidth = 1.8f)
                            }
                        }
                        if (pickingDay) {
                            DayGrid(year, state.month.number, date) { date = it; pickingDay = false }
                        }
                    }

                    if (!transfer) {
                        Labelled(s.groupLabel) {
                            Row(Modifier.chipRowScroll(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                val shown = if (showAllGroups) state.knownGroups else visibleGroups(state.knownGroups, group)
                                shown.forEach { g ->
                                    Chip(g, on = !typingGroup && group == g, check = true) { group = g; typingGroup = false }
                                }
                                if (!showAllGroups && state.knownGroups.size > shown.size) {
                                    Chip(s.seeAll(state.knownGroups.size), dashed = true) { showAllGroups = true }
                                }
                                Chip("+ ${s.newGroupChip}", on = typingGroup, dashed = !typingGroup) {
                                    if (!typingGroup) group = ""
                                    typingGroup = true
                                }
                            }
                            if (typingGroup) SheetInput(group, { group = it }, placeholder = s.newGroupLabel)
                            Text(
                                if (group.isBlank()) buildAnnotatedString { append(s.groupHint) } else buildAnnotatedString {
                                    append(s.goesToPrefix)
                                    withStyle(SpanStyle(fontFamily = FontFamily.Monospace, color = D.ink)) {
                                        append(Ledger.idFor(year, state.month, group))
                                    }
                                    append(s.goesToSuffix)
                                },
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 17.sp),
                                color = D.soft,
                            )
                        }

                        Labelled(s.categoryLabel) {
                            Row(
                                Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(10.dp)).background(D.card)
                                    .border(1.dp, Field, RoundedCornerShape(10.dp)).clickable { picking = true }
                                    .padding(start = 14.dp, end = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(Modifier.size(10.dp).clip(RoundedCornerShape(999.dp)).background(Plum))
                                Text(
                                    categoryTitle(category, state.knownCategories) ?: "—",
                                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp),
                                    color = D.ink,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(s.change, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp), color = D.soft)
                                LineIcon(Icons24.ChevronRight, Color(0xFF8A847A), size = 16.dp, strokeWidth = 2f)
                            }
                        }
                    }

                    TransferToggle(transfer) { transfer = it }
                    if (transfer) {
                        Labelled(s.transferToLabel) {
                            if (state.otherAccounts.isEmpty()) {
                                Text(s.noOtherAccounts, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp), color = D.soft)
                            } else {
                                Row(Modifier.chipRowScroll(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    state.otherAccounts.forEach { a -> Chip(a, on = target == a, check = true) { target = a } }
                                }
                            }
                        }
                    }
                }
            }

            Column(Modifier.fillMaxWidth().background(D.card)) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(D.cardBorder))
                Box(
                    Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 28.dp).fillMaxWidth().height(52.dp)
                        .clip(RoundedCornerShape(10.dp)).background(if (ready) D.dark else D.dim)
                        .then(if (ready) Modifier.clickable {
                            val to = target
                            if (transfer && to != null) {
                                model.saveTransfer(to, s.transferOutTitle(to), s.transferInTitle(model.state.value.selectedAccount ?: ""), date, note, value)
                            } else {
                                model.saveOneOff(group.trim(), category, date, note, value)
                            }
                        } else Modifier),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (value != null) "${s.save} · ${formatMoney(value, sep, cur)}" else s.save,
                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.Medium,
                        color = D.onDark,
                    )
                }
            }
        }
    }
}

/**
 * The group chips shown before "See all": the first four, with the chosen one pulled in front when
 * it would otherwise be hidden behind the fold.
 */
internal fun visibleGroups(known: List<String>, selected: String, limit: Int = 4): List<String> {
    val head = known.take(limit)
    return if (selected.isBlank() || selected in head || selected !in known) head
    else listOf(selected) + known.filter { it != selected }.take(limit - 1)
}

@Composable
private fun LabelledOptional(label: String, optional: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = D.ink)) { append(label) }
                withStyle(SpanStyle(fontWeight = FontWeight.Normal, color = D.soft)) { append(" · $optional") }
            },
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
        )
        content()
    }
}

/** The amount: the screen's lead field, larger and outlined in ink. */
@Composable
private fun BigMoneyInput(value: String, onChange: (String) -> Unit, symbol: String) {
    Row(
        Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(12.dp)).background(D.card)
            .border(2.dp, D.ink, RoundedCornerShape(12.dp)).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (symbol.isNotEmpty()) Text(symbol, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 20.sp), color = D.soft)
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            val style = MaterialTheme.typography.bodyLarge.copy(fontSize = 28.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum", color = D.ink)
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = style,
                cursorBrush = SolidColor(D.ink),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
            )
            if (value.isEmpty()) Text("0${LocalDecimalSeparator.current}00", style = style.copy(color = D.dim))
        }
    }
}

@Composable
private fun Chip(label: String, on: Boolean = false, check: Boolean = false, dashed: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(999.dp)
    Row(
        Modifier.height(36.dp).clip(shape)
            .background(if (on) D.dark else if (dashed) Color.Transparent else D.card)
            .border(1.dp, if (on) D.dark else if (dashed) AddBorder else ChipBorder, shape)
            .clickable(onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (on && check) LineIcon(Icons24.Check, D.onDark, size = 13.dp, strokeWidth = 2.6f)
        Text(
            label,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
            color = if (on) D.onDark else if (dashed) D.soft else D.ink,
        )
    }
}

/** The days of the ledger's month, a week to a row starting on Monday. */
@Composable
private fun DayGrid(year: Int, month: Int, selected: String, onPick: (String) -> Unit) {
    val s = LocalStrings.current
    val lead = OneOffDates.weekday(year, month, 1)
    val days = OneOffDates.daysInMonth(year, month)
    val cells = List(lead) { null } + (1..days).toList()
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(D.card)
            .border(1.dp, D.cardBorder, RoundedCornerShape(12.dp)).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row {
            (0..6).forEach { i ->
                Text(
                    s.weekdayShort(i).take(3),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    color = D.soft,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        cells.chunked(7).forEach { week ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                week.forEach { d -> DayCell(d, year, month, selected, onPick) }
                repeat(7 - week.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun RowScope.DayCell(day: Int?, year: Int, month: Int, selected: String, onPick: (String) -> Unit) {
    if (day == null) {
        Spacer(Modifier.weight(1f))
        return
    }
    val date = LedgerEntry.dateOf(year, month, day)
    val on = date == selected
    Box(
        Modifier.weight(1f).height(36.dp).clip(RoundedCornerShape(8.dp))
            .background(if (on) D.dark else Color.Transparent).clickable { onPick(date) },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            day.toString(),
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, fontFeatureSettings = "tnum"),
            color = if (on) D.onDark else D.ink,
        )
    }
}

@Composable
private fun TransferToggle(on: Boolean, onChange: (Boolean) -> Unit) {
    val s = LocalStrings.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(D.card)
            .border(1.dp, D.cardBorder, RoundedCornerShape(12.dp)).clickable { onChange(!on) }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        LineIcon(listOf("M4 8h14M14 4l4 4-4 4", "M20 16H6M10 12l-4 4 4 4"), D.soft, size = 20.dp, strokeWidth = 1.8f)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(s.isTransfer, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp), color = D.ink)
            Text(s.isTransferSub, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp), color = D.soft)
        }
        Switch(
            checked = on,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = Plum, checkedThumbColor = D.onDark),
        )
    }
}
