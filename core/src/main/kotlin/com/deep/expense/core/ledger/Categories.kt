package com.deep.expense.core.ledger

/** F1: India-tuned two-level taxonomy. Flow types (transfer, investment, income...) are not categories. */
data class Category(val id: String, val group: String, val name: String, val fixed: Boolean = false)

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

    val all: List<Category> = listOf(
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
        Category(SELF, "Flows", "Transfer to self"),
        Category(CARD_BILL, "Flows", "Credit card bill"),
        Category(REFUND, "Flows", "Refund"),
        Category(CASH, "Flows", "Cash withdrawal"),
        Category(PEOPLE, "Flows", "People (not reviewed)"),
    )
    private val byId = all.associateBy { it.id }
    fun get(id: String?): Category = byId[id] ?: byId[UNCATEGORISED]!!
    fun name(id: String?): String = get(id).name
    fun isFixed(id: String?): Boolean = get(id).fixed
    val spendCategories get() = all.filter { it.group != "Flows" && it.group != "Income" }
    val incomeCategories get() = all.filter { it.group == "Income" }
    fun isIncome(id: String?) = get(id).group == "Income"
    val feeCategories = setOf("fin.fees", "fin.charges")
}
