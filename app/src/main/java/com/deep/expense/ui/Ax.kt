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
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.*
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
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

/** Bumped when you add/edit a category, so pickers redraw. */
object CategoryVersion { var v by androidx.compose.runtime.mutableIntStateOf(0); fun bump() { v++ } }

/** Icons you can give your own categories. */
val pickableIcons: List<Pair<String, ImageVector>> = listOf(
    "star" to Icons.Rounded.Star, "pets" to Icons.Rounded.Pets, "child" to Icons.Rounded.ChildCare, "sports" to Icons.Rounded.SportsSoccer,
    "music" to Icons.Rounded.MusicNote, "book" to Icons.Rounded.MenuBook, "game" to Icons.Rounded.SportsEsports, "camera" to Icons.Rounded.PhotoCamera,
    "car" to Icons.Rounded.DirectionsCar, "bike" to Icons.Rounded.TwoWheeler, "home" to Icons.Rounded.Home, "build" to Icons.Rounded.Build,
    "plant" to Icons.Rounded.LocalFlorist, "heart" to Icons.Rounded.Favorite, "church" to Icons.Rounded.TempleHindu, "work" to Icons.Rounded.Work,
    "laptop" to Icons.Rounded.Laptop, "phone" to Icons.Rounded.Smartphone, "bag" to Icons.Rounded.ShoppingBag, "gift" to Icons.Rounded.CardGiftcard,
    "drink" to Icons.Rounded.LocalBar, "smoke" to Icons.Rounded.SmokingRooms, "beach" to Icons.Rounded.BeachAccess, "medical" to Icons.Rounded.MedicalServices,
    "school" to Icons.Rounded.School, "diamond" to Icons.Rounded.Diamond, "savings" to Icons.Rounded.Savings, "receipt" to Icons.Rounded.Receipt,
)

/** Category look: one icon and one colour per category, shown in a soft circle (Axio-style chips). */
object CatStyle {
    private val I = Icons.Rounded
    private val icons: Map<String, ImageVector> = mapOf(
        "food.delivery" to I.DeliveryDining, "food.dining" to I.Restaurant, "food.groceries" to I.LocalGroceryStore, "food.cafe" to I.LocalCafe,
        "home.rent" to I.House, "home.maintenance" to I.Apartment, "home.help" to I.CleaningServices, "home.services" to I.Handyman, "home.furnishing" to I.Chair,
        "util.electricity" to I.Bolt, "util.mobile" to I.PhoneAndroid, "util.broadband" to I.Wifi, "util.ott" to I.LiveTv, "util.gas" to I.LocalFireDepartment, "util.water" to I.WaterDrop,
        "transport.cabs" to I.LocalTaxi, "transport.fuel" to I.LocalGasStation, "transport.transit" to I.Train, "transport.tolls" to I.LocalParking, "transport.service" to I.CarRepair,
        "shop.ecommerce" to I.ShoppingBag, "shop.apparel" to I.Checkroom, "shop.electronics" to I.Devices, "shop.personal" to I.Spa,
        "health.pharmacy" to I.LocalPharmacy, "health.doctor" to I.MedicalServices, "health.fitness" to I.FitnessCenter, "health.insurance" to I.HealthAndSafety,
        "life.entertainment" to I.Movie, "life.travel" to I.Flight, "life.education" to I.School, "life.gifts" to I.CardGiftcard, "life.family" to I.FamilyRestroom,
        "fin.emi" to I.CalendarMonth, "fin.fees" to I.CreditCard, "fin.charges" to I.AccountBalance, "fin.taxes" to Icons.AutoMirrored.Rounded.ReceiptLong,
        "other.p2p" to I.Person, Categories.UNCATEGORISED to I.QuestionMark,
        Categories.TRANSFER to I.SwapHoriz, Categories.SELF to I.SyncAlt, Categories.CARD_BILL to I.CreditScore, Categories.INVESTMENT to Icons.AutoMirrored.Rounded.TrendingUp,
        Categories.REFUND to Icons.AutoMirrored.Rounded.Undo, Categories.CASH to I.LocalAtm, Categories.PEOPLE to I.Group,
        "income.salary" to I.Work, "income.interest" to I.Savings, "income.dividend" to Icons.AutoMirrored.Rounded.ShowChart, "income.rent" to I.Key,
        "income.business" to I.Storefront, "income.gift" to I.Redeem, Categories.INCOME to I.Payments,
        "big.vehicle" to I.TwoWheeler, "big.gadgets" to I.Kitchen, "big.furniture" to I.Weekend, "big.property" to I.HomeWork,
        "big.jewellery" to I.Diamond, "big.wedding" to I.Celebration, "big.medical" to I.LocalHospital, "big.travel" to I.Luggage, "big.other" to I.Inventory2,
    )
    private val groupColor = mapOf(
        "Food" to Color(0xFFEA9648), "Home" to Color(0xFF6591ED), "Utilities" to Color(0xFFE2A400), "Transport" to Color(0xFF00A6B4),
        "Shopping" to Color(0xFFAA00FF), "Health" to Color(0xFF2EAF6B), "Life" to Color(0xFFE5487D), "Financial" to Color(0xFF607D8B),
        "Other" to Color(0xFF8D8D8D), "Income" to Color(0xFF539600), "Flows" to Color(0xFF4456E3), "One-time" to Color(0xFFFF7043),
    )
    fun icon(id: String?): ImageVector = icons[id] ?: Categories.get(id).icon?.let { k -> pickableIcons.firstOrNull { it.first == k }?.second } ?: I.Category
    fun color(id: String?): Color { val c = Categories.get(id); return c.color?.let { Color(it) } ?: groupColor[c.group] ?: Color(0xFF26A69A) }
    fun emoji(id: String?): String = ""
}

val accountSwatches = listOf(0xFF7FA7E8, 0xFFE8C872, 0xFF6CC28A, 0xFFE26D5A, 0xFFB48CE0, 0xFF5FC6C6, 0xFFE59A5B, 0xFFE26D8F).map { it.toInt() }
fun accountColor(a: AccountEntity?): Color = a?.color?.let { Color(it) } ?: Palette.series[((a?.accountKey?.hashCode() ?: 0) and 0x7fffffff) % Palette.series.size]

@Composable
fun AxCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().padding(vertical = 6.dp).shadow(1.dp, RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp)).background(Palette.surface)
            .border(1.dp, Palette.line, RoundedCornerShape(16.dp)).let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(16.dp),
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
fun CatIcon(category: String?, size: Dp = 40.dp) {
    val c = CatStyle.color(category)
    Box(Modifier.size(size).clip(CircleShape).background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(c.copy(alpha = 0.38f), c.copy(alpha = 0.12f)))), contentAlignment = Alignment.Center) {
        Icon(CatStyle.icon(category), Categories.name(category), tint = c, modifier = Modifier.size(size * 0.55f))
    }
}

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
