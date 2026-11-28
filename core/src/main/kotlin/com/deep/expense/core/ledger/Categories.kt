package com.deep.expense.core.ledger

/** F1: India-tuned two-level taxonomy. Flow types (transfer, investment, income...) are not categories. */
data class Category(val id: String, val group: String, val name: String, val fixed: Boolean = false, val icon: String? = null, val color: Long? = null, val custom: Boolean = false)

object Categories {
    const val UNCATEGORISED = "other.uncategorised"
    const val TRANSFER = "flow.transfer"
    const val INVESTMENT = "flow.investment"
    const val INCOME = "flow.income"
    const val REFUND = "flow.refund"
    const val CASH = "flow.cash"
    /** Money to/from people you haven't classified yet: not spend, not income, until you review the person. */
    const val PEOPLE = "flow.people"
    const val CARD_BILL = "flow.cardbill"
    const val SELF = "flow.self"

    const val ONE_TIME_GROUP = "One-time"
    private val builtIn: List<Category> = listOf(
        Category("food.delivery", "Food", "Food delivery"),
        Category("food.dining", "Food", "Dining out"),
        Category("food.groceries", "Food", "Groceries and quick commerce"),
        Category("food.cafe", "Food", "Cafés and snacks"),
        Category("home.rent", "Home", "Rent", fixed = true),
        Category("home.maintenance", "Home", "Maintenance and society", fixed = true),
        Category("home.help", "Home", "Household help", fixed = true),
        Category("home.services", "Home", "Repairs and services"),
        Category("home.furnishing", "Home", "Furnishing"),
        Category("util.electricity", "Utilities", "Electricity", fixed = true),
        Category("util.mobile", "Utilities", "Mobile", fixed = true),
        Category("util.broadband", "Utilities", "Broadband", fixed = true),
        Category("util.ott", "Utilities", "DTH and OTT", fixed = true),
        Category("util.gas", "Utilities", "Gas and LPG", fixed = true),
        Category("util.water", "Utilities", "Water", fixed = true),
        Category("transport.cabs", "Transport", "Cabs and autos"),
        Category("transport.fuel", "Transport", "Fuel"),
        Category("transport.transit", "Transport", "Metro and rail"),
        Category("transport.tolls", "Transport", "Parking and tolls"),
        Category("transport.service", "Transport", "Vehicle service"),
        Category("shop.ecommerce", "Shopping", "E-commerce"),
        Category("shop.apparel", "Shopping", "Apparel"),
        Category("shop.electronics", "Shopping", "Electronics"),
        Category("shop.personal", "Shopping", "Personal care"),
        Category("health.pharmacy", "Health", "Pharmacy"),
        Category("health.doctor", "Health", "Doctor and diagnostics"),
        Category("health.fitness", "Health", "Fitness"),
        Category("health.insurance", "Health", "Insurance premium", fixed = true),
        Category("life.entertainment", "Life", "Entertainment"),
        Category("life.travel", "Life", "Travel"),
        Category("life.education", "Life", "Education", fixed = true),
        Category("life.gifts", "Life", "Gifts and donations"),
        Category("life.family", "Life", "Family support"),
        Category("fin.emi", "Financial", "EMI", fixed = true),
        Category("fin.fees", "Financial", "Card fees and interest"),
        Category("fin.charges", "Financial", "Bank charges"),
        Category("fin.taxes", "Financial", "Taxes"),
        Category("other.p2p", "Other", "Payments to people"),
        Category(UNCATEGORISED, "Other", "Uncategorised"),
        Category(TRANSFER, "Flows", "Transfer"),
        Category(INVESTMENT, "Flows", "Investment"),
        Category("income.salary", "Income", "Salary"),
        Category("income.interest", "Income", "Interest"),
        Category("income.dividend", "Income", "Dividends and payouts"),
        Category("income.rent", "Income", "Rent received"),
        Category("income.business", "Income", "Business and freelance"),
        Category("income.gift", "Income", "Gifts received"),
        Category(INCOME, "Income", "Other income"),
        // One-time big purchases: counted in spends, but shown apart so they don't distort the month (budget, pace, safe-to-spend)
        Category("big.vehicle", ONE_TIME_GROUP, "Vehicle purchase"),
        Category("big.gadgets", ONE_TIME_GROUP, "Gadgets and appliances"),
        Category("big.furniture", ONE_TIME_GROUP, "Furniture and interiors"),
        Category("big.property", ONE_TIME_GROUP, "Property and renovation"),
        Category("big.jewellery", ONE_TIME_GROUP, "Jewellery and gold"),
        Category("big.wedding", ONE_TIME_GROUP, "Wedding and functions"),
        Category("big.medical", ONE_TIME_GROUP, "Medical emergency"),
        Category("big.travel", ONE_TIME_GROUP, "Big trip"),
        Category("big.other", ONE_TIME_GROUP, "Other big purchase"),
        Category(SELF, "Flows", "Transfer to self"),
        Category(CARD_BILL, "Flows", "Credit card bill"),
        Category(REFUND, "Flows", "Refund"),
        Category(CASH, "Flows", "Cash withdrawal"),
        Category(PEOPLE, "Flows", "People (not reviewed)"),
    )
    /** Categories you created in the app. Set at startup and whenever you add or edit one. */
    @Volatile var custom: List<Category> = emptyList()
        set(v) { field = v; byIdCache = (builtIn + v).associateBy { it.id } }
    val all: List<Category> get() = builtIn + custom
    @Volatile private var byIdCache: Map<String, Category> = builtIn.associateBy { it.id }
    fun get(id: String?): Category = byIdCache[id] ?: byIdCache[UNCATEGORISED]!!
    fun isOneTime(id: String?): Boolean = get(id).group == ONE_TIME_GROUP
    val groups: List<String> get() = all.map { it.group }.distinct().filter { it != "Flows" && it != "Income" }

    /** "id|group|name|icon|color" per line. */
    fun encodeCustom(list: List<Category>): String = list.joinToString("\n") { listOf(it.id, it.group, it.name, it.icon ?: "", it.color?.toString() ?: "").joinToString("|") { s -> s.replace("|", "/").replace("\n", " ") } }
    fun decodeCustom(s: String): List<Category> = s.lines().filter { it.isNotBlank() }.mapNotNull { l ->
        val f = l.split("|"); if (f.size < 3) null else Category(f[0], f[1], f[2], icon = f.getOrNull(3)?.ifBlank { null }, color = f.getOrNull(4)?.toLongOrNull(), custom = true)
    }
    fun name(id: String?): String = get(id).name
    fun isFixed(id: String?): Boolean = get(id).fixed
    val spendCategories get() = all.filter { it.group != "Flows" && it.group != "Income" }
    val incomeCategories get() = all.filter { it.group == "Income" }
    fun isIncome(id: String?) = get(id).group == "Income"
    val feeCategories = setOf("fin.fees", "fin.charges")
}
