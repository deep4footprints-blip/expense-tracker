package com.deep.expense.ui

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.AccountBox
import androidx.compose.material.icons.rounded.SpaceDashboard
import androidx.compose.material.icons.rounded.DonutLarge
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.EventNote
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.deep.expense.Store
import com.deep.expense.notify.Notifier
import com.deep.expense.security.AppLock
import com.deep.expense.sms.Sync
import com.deep.expense.ui.screens.AccountDetailScreen
import com.deep.expense.ui.screens.AccountsScreen
import com.deep.expense.ui.screens.ActivityScreen
import com.deep.expense.ui.screens.AddTxnScreen
import com.deep.expense.ui.screens.BreakdownScreen
import com.deep.expense.ui.screens.CensusScreen
import com.deep.expense.ui.screens.CoverageScreen
import com.deep.expense.ui.screens.EventsScreen
import com.deep.expense.ui.screens.HomeScreen
import com.deep.expense.ui.screens.ImportsScreen
import com.deep.expense.ui.screens.InsightsScreen
import com.deep.expense.ui.screens.MerchantScreen
import com.deep.expense.ui.screens.MerchantsScreen
import com.deep.expense.ui.screens.MoreScreen
import com.deep.expense.ui.screens.OnboardingScreen
import com.deep.expense.ui.screens.PeopleScreen
import com.deep.expense.ui.screens.PlanScreen
import com.deep.expense.ui.screens.ReviewScreen
import com.deep.expense.ui.screens.RuleEditScreen
import com.deep.expense.ui.screens.RulesScreen
import com.deep.expense.ui.screens.SettingsScreen
import com.deep.expense.ui.screens.TidyScreen
import com.deep.expense.ui.screens.TxnDetailScreen
import com.deep.expense.ui.screens.YearReviewScreen
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {
    private var pendingTxn = mutableStateOf<Long?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppLock.install()
        applySecure()
        pendingTxn.value = intent.getLongExtra(Notifier.EXTRA_TXN, -1).takeIf { it > 0 }
        setContent { AppTheme { Root(this, pendingTxn.value) { pendingTxn.value = null } } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        pendingTxn.value = intent.getLongExtra(Notifier.EXTRA_TXN, -1).takeIf { it > 0 }
    }

    override fun onResume() {
        super.onResume()
        applySecure()
        if (Store.prefs.onboarded && Sync.hasSmsPermission(this)) lifecycleScope.launch { runCatching { Sync.sweep(applicationContext) } }
    }

    fun applySecure() {
        if (Store.prefs.secureScreen) window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
}

private data class Tab(val route: String, val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)
private val tabs = listOf(
    Tab("home", "Home", androidx.compose.material.icons.Icons.Rounded.SpaceDashboard), Tab("spends", "Spends", androidx.compose.material.icons.Icons.Rounded.DonutLarge),
    Tab("accountsTab", "Accounts", androidx.compose.material.icons.Icons.Rounded.AccountBalanceWallet), Tab("bills", "Bills", androidx.compose.material.icons.Icons.Rounded.EventNote),
    Tab("more", "More", androidx.compose.material.icons.Icons.Rounded.GridView),
)

@Composable
fun Root(activity: MainActivity, openTxn: Long?, consumed: () -> Unit) {
    val locked by AppLock.locked.collectAsStateWithLifecycle()
    var onboarded by remember { mutableStateOf(Store.prefs.onboarded) }
    if (Store.prefs.lockEnabled && locked) { LockScreen(activity); return }
    if (!onboarded) { OnboardingScreen(onDone = { Store.prefs.onboarded = true; onboarded = true }); return }
    val nav = rememberNavController()
    val dark = Palette.dark
    SideEffect { androidx.core.view.WindowCompat.getInsetsController(activity.window, activity.window.decorView).apply { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark } }
    LaunchedEffect(openTxn) { if (openTxn != null) { nav.navigate("txn/$openTxn"); consumed() } }
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    Scaffold(containerColor = Palette.bg, bottomBar = {
        if (route in tabs.map { it.route }) NavigationBar(containerColor = Palette.surface, tonalElevation = 0.dp) {
            tabs.forEach { t ->
                NavigationBarItem(selected = route == t.route, onClick = {
                    if (route != t.route) {
                        if (t.route == "home") { if (!nav.popBackStack("home", inclusive = false)) nav.navigate("home") { launchSingleTop = true } }
                        else nav.navigate(t.route) { popUpTo("home") { inclusive = false }; launchSingleTop = true }
                    }
                }, icon = { Icon(t.icon, t.label) }, label = { Text(t.label) },
                    colors = NavigationBarItemDefaults.colors(indicatorColor = Palette.gold.copy(alpha = 0.22f), selectedIconColor = Palette.gold, selectedTextColor = Palette.gold,
                        unselectedIconColor = Palette.muted, unselectedTextColor = Palette.muted))
            }
        }
    }) { pad ->
        AppNav(nav, Modifier.padding(bottom = pad.calculateBottomPadding()))
    }
}

@Composable
private fun AppNav(nav: NavHostController, modifier: Modifier) {
    val back: () -> Unit = { nav.popBackStack() }
    NavHost(nav, startDestination = "home", modifier = modifier,
        enterTransition = { androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(160)) + androidx.compose.animation.slideInHorizontally(androidx.compose.animation.core.tween(200)) { it / 12 } },
        exitTransition = { androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(120)) },
        popEnterTransition = { androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(160)) },
        popExitTransition = { androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(120)) + androidx.compose.animation.slideOutHorizontally(androidx.compose.animation.core.tween(200)) { it / 12 } }) {
        composable("categories") { com.deep.expense.ui.screens.CategoriesScreen(back) }
        composable("quicktag") { com.deep.expense.ui.screens.QuickTagScreen(nav, back) }
        composable("home") { HomeScreen(nav) }
        composable("spends") { com.deep.expense.ui.screens.SpendsScreen(nav) }
        composable("accountsTab") { AccountsScreen(nav, null) }
        composable("bills") { com.deep.expense.ui.screens.BillsScreen(nav) }
        composable("reminder/{id}", listOf(navArgument("id") { type = NavType.LongType })) { com.deep.expense.ui.screens.ReminderEditScreen(it.arguments!!.getLong("id"), back) }
        composable("missed") { com.deep.expense.ui.screens.MissedScreen(nav, back) }
        composable("map") { com.deep.expense.ui.screens.MapScreen(nav, back) }
        composable("activity") { ActivityScreen(nav) }
        composable("insights") { InsightsScreen(nav) }
        composable("plan") { PlanScreen(nav) }
        composable("more") { MoreScreen(nav) }
        composable("breakdown") { BreakdownScreen(nav, back) }
        composable("txn/{id}", listOf(navArgument("id") { type = NavType.LongType })) { TxnDetailScreen(nav, it.arguments!!.getLong("id"), back) }
        composable("add") { AddTxnScreen(back) }
        composable("review") { ReviewScreen(nav, back) }
        composable("accounts") { AccountsScreen(nav, back) }
        composable("account/{key}") { AccountDetailScreen(nav, android.net.Uri.decode(it.arguments!!.getString("key")!!), back) }
        composable("merchants") { MerchantsScreen(nav, back) }
        composable("merchant/{name}") { MerchantScreen(nav, android.net.Uri.decode(it.arguments!!.getString("name")!!), back) }
        composable("people") { PeopleScreen(nav, back) }
        composable("rules") { RulesScreen(nav, back) }
        composable("rule/{id}", listOf(navArgument("id") { type = NavType.LongType })) { RuleEditScreen(it.arguments!!.getLong("id"), back) }
        composable("events") { EventsScreen(nav, back) }
        composable("imports") { ImportsScreen(back) }
        composable("coverage") { CoverageScreen(nav, back) }
        composable("census") { CensusScreen(back) }
        composable("settings") { SettingsScreen(back) }
        composable("yearreview") { YearReviewScreen(back) }
        composable("tidy") { TidyScreen(nav, back) }
    }
}

@Composable
private fun LockScreen(activity: MainActivity) {
    var msg by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { AppLock.prompt(activity) { ok, m -> if (!ok) msg = m } }
    Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(Icons.Default.Lock, null, tint = Palette.gold)
        Spacer(Modifier.height(16.dp))
        Text("Expense Tracker is locked", style = MaterialTheme.typography.titleLarge)
        msg?.let { Spacer(Modifier.height(8.dp)); Muted(it) }
        Spacer(Modifier.height(24.dp))
        Button(onClick = { AppLock.prompt(activity) { ok, m -> if (!ok) msg = m } }) { Text("Unlock") }
    }
}

/** Shared filter handed to the Activity screen when drilling down from a breakdown. */
object Drill {
    data class Filter(val label: String, val category: String? = null, val merchant: String? = null, val account: String? = null,
                      val channel: String? = null, val person: String? = null, val tag: String? = null, val from: Long? = null, val to: Long? = null)
    var pending: Filter? = null
}
