package com.deep.expense.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.deep.expense.Store
import com.deep.expense.core.insights.Time
import com.deep.expense.core.ledger.Categories
import com.deep.expense.data.AccountEntity
import com.deep.expense.data.TxnEntity
import com.deep.expense.util.Fmt
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

/** Category look: one emoji and one colour per group, like Axio's category chips. */
object CatStyle {
    private val group = mapOf(
        "Food" to ("🍔" to Color(0xFFE59A5B)), "Home" to ("🏠" to Color(0xFF7FA7E8)), "Utilities" to ("💡" to Color(0xFFE8C872)),
        "Transport" to ("🚕" to Color(0xFF5FC6C6)), "Shopping" to ("🛍️" to Color(0xFFB48CE0)), "Health" to ("💊" to Color(0xFF6CC28A)),
        "Life" to ("🎬" to Color(0xFFE26D8F)), "Financial" to ("🏦" to Color(0xFF9AA7B8)), "Other" to ("📦" to Color(0xFF9A9A9A)),
    )
    private val specific = mapOf(
        "food.groceries" to "🛒", "food.cafe" to "☕", "food.dining" to "🍽️", "home.rent" to "🔑", "home.help" to "🧹",
        "util.mobile" to "📱", "util.broadband" to "🌐", "util.ott" to "📺", "util.gas" to "🔥", "util.water" to "🚰",
        "transport.fuel" to "⛽", "transport.transit" to "🚇", "transport.tolls" to "🅿️", "transport.service" to "🔧",
        "shop.ecommerce" to "📦", "shop.apparel" to "👕", "shop.electronics" to "💻", "shop.personal" to "💇",
        "health.doctor" to "🩺", "health.fitness" to "🏋️", "health.insurance" to "🛡️", "life.travel" to "✈️", "life.education" to "🎓",
        "life.gifts" to "🎁", "life.family" to "👪", "fin.emi" to "📆", "fin.fees" to "💳", "fin.taxes" to "🧾", "other.p2p" to "👤",
        Categories.UNCATEGORISED to "❔", Categories.TRANSFER to "🔁", Categories.INVESTMENT to "📈", Categories.INCOME to "💰",
        Categories.REFUND to "↩️", Categories.CASH to "💵", Categories.PEOPLE to "👥",
    )
    fun emoji(id: String?): String = specific[id] ?: group[Categories.get(id).group]?.first ?: "📦"
    fun color(id: String?): Color = when (id) {
        Categories.INCOME -> Palette.down; Categories.INVESTMENT -> Palette.blue; Categories.TRANSFER, Categories.PEOPLE -> Palette.muted
        else -> group[Categories.get(id).group]?.second ?: Palette.muted
    }
}

val accountSwatches = listOf(0xFF7FA7E8, 0xFFE8C872, 0xFF6CC28A, 0xFFE26D5A, 0xFFB48CE0, 0xFF5FC6C6, 0xFFE59A5B, 0xFFE26D8F).map { it.toInt() }
fun accountColor(a: AccountEntity?): Color = a?.color?.let { Color(it) } ?: Palette.series[((a?.accountKey?.hashCode() ?: 0) and 0x7fffffff) % Palette.series.size]

@Composable
fun AxCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(18.dp)).background(Palette.surface)
            .border(1.dp, Palette.line, RoundedCornerShape(18.dp)).let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(16.dp),
        content = content,
    )
}

@Composable
fun CardHeader(title: String, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        if (action != null) Text(action, color = Palette.gold, fontSize = 13.sp, modifier = Modifier.clickable { onAction?.invoke() }.padding(4.dp))
    }
}

@Composable
fun Bubble(text: String, color: Color, size: Dp = 40.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(color.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
        Text(text, fontSize = (size.value * 0.45f).sp, color = color, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
fun CatIcon(category: String?, size: Dp = 40.dp) = Bubble(CatStyle.emoji(category), CatStyle.color(category), size)

@Composable
fun InitialIcon(name: String, color: Color, size: Dp = 40.dp) = Bubble(name.trim().firstOrNull()?.uppercase() ?: "?", color, size)

@Composable
fun ThinBar(fraction: Float, color: Color, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Palette.surface2)) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(6.dp).clip(RoundedCornerShape(3.dp)).background(color))
    }
}

@Composable
fun StatusChip(text: String, color: Color) {
    Text(text, color = color, fontSize = 11.sp, fontWeight = FontWeight.Medium,
        modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(color.copy(alpha = 0.15f)).padding(horizontal = 8.dp, vertical = 3.dp))
}

@Composable
fun MonthSwitcher(ym: YearMonth, onChange: (YearMonth) -> Unit, min: YearMonth? = null) {
    val now = YearMonth.now(Time.IST)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        IconButton(onClick = { onChange(ym.minusMonths(1)) }, enabled = min == null || ym.isAfter(min)) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous month") }
        Text(ym.format(DateTimeFormatter.ofPattern("MMMM yyyy")), style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(150.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        IconButton(onClick = { onChange(ym.plusMonths(1)) }, enabled = ym.isBefore(now)) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next month") }
    }
}

fun dayLabel(ms: Long): String {
    val d = Time.date(ms); val today = LocalDate.now(Time.IST)
    return when (d) { today -> "Today"; today.minusDays(1) -> "Yesterday"; else -> d.format(DateTimeFormatter.ofPattern(if (d.year == today.year) "EEE, d MMM" else "EEE, d MMM yyyy")) }
}

fun timeLabel(ms: Long): String = Instant.ofEpochMilli(ms).atZone(Time.IST).format(DateTimeFormatter.ofPattern("h:mm a"))

fun txnTitle(t: TxnEntity): String = t.merchant ?: t.person ?: t.counterpartyRaw?.let { com.deep.expense.core.ledger.Merchants.clean(it) } ?: Categories.name(t.category)

/** Axio-style transaction row: category bubble, payee, category · account, amount and time. */
@Composable
fun AxTxnRow(t: TxnEntity, accounts: Map<String, AccountEntity>, showDate: Boolean = false, onClick: () -> Unit) {
    val credit = t.direction == "CREDIT"
    val amtColor = when { !t.live -> Palette.faint; credit -> Palette.down; t.flow == "TRANSFER" || t.flow == "INVESTMENT" || !t.countsAsSpend -> Palette.muted; else -> Palette.text }
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        CatIcon(t.category)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(txnTitle(t), maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (t.live) Palette.text else Palette.faint)
            val sub = buildString {
                append(Categories.name(t.category)); append(" · "); append(Store.repo.accountLabel(t.accountKey, accounts))
                if (!t.countsAsSpend && t.direction == "DEBIT" && t.live && t.flow == "EXPENSE") append(" · not counted")
                if (t.tags.isNotBlank()) append(" · #" + t.tags.replace(",", " #"))
            }
            Text(sub, color = Palette.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text((if (credit) "+ " else "") + Fmt.money(t.amount, decimals = true), color = amtColor, fontWeight = FontWeight.Medium)
            Text(if (showDate) Fmt.shortDate(t.at) else timeLabel(t.at), color = Palette.faint, fontSize = 11.sp)
        }
    }
}

@Composable
fun EmptyNote(title: String, sub: String? = null) {
    Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, color = Palette.muted, style = MaterialTheme.typography.titleMedium)
        sub?.let { Spacer(Modifier.height(4.dp)); Text(it, color = Palette.faint, fontSize = 13.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
    }
}

/** Big amount header used on Home and Spends. */
@Composable
fun BigAmount(label: String, amount: Long, sub: String? = null) {
    Text(label, color = Palette.muted, fontSize = 13.sp)
    Text(Fmt.money(amount), style = MaterialTheme.typography.displaySmall)
    sub?.let { Text(it, color = Palette.muted, fontSize = 13.sp) }
}
