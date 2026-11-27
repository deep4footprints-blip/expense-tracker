package com.deep.expense.core.parser

import com.deep.expense.core.model.SenderId

/** A5: normalises DLT headers like "AX-HDFCBK-T" into (HDFCBK, 'T') and maps them to an institution. */
object Senders {
    private val dlt = Regex("^[A-Z]{2}-([A-Z0-9]{3,11})(?:-([PSTG]))?$")
    private val bare = Regex("^([A-Z0-9]{5,11})(?:-([PSTG]))?$")

    fun normalise(raw: String): SenderId {
        val s = raw.trim().uppercase()
        dlt.matchEntire(s)?.let { return SenderId(raw, it.groupValues[1], it.groupValues[2].firstOrNull()) }
        if (s.any { it.isLetter() }) bare.matchEntire(s)?.let { return SenderId(raw, it.groupValues[1], it.groupValues[2].firstOrNull()) }
        val digits = s.filter { it.isDigit() }
        return SenderId(raw, if (digits.isNotEmpty()) digits.takeLast(10) else s, null)
    }

    /** True for alphanumeric business headers (not personal phone numbers). */
    fun isBusiness(id: SenderId): Boolean = id.header.any { it.isLetter() }

    /**
     * Header fragment -> institution. Best-effort seed list; the sender census shows the real headers on your phone.
     * Order matters: more specific fragments first.
     */
    private val institutions: List<Pair<String, String>> = listOf(
        "SBICRD" to "SBI Card", "SBICARD" to "SBI Card", "SBIPSG" to "SBI", "SBIUPI" to "SBI", "SBIINB" to "SBI",
        "ATMSBI" to "SBI", "CBSSBI" to "SBI", "SBIBNK" to "SBI", "SBI" to "SBI",
        "HDFC" to "HDFC Bank", "ICICI" to "ICICI Bank", "AXIS" to "Axis Bank", "KOTAK" to "Kotak Bank",
        "KMBL" to "Kotak Bank", "IDFC" to "IDFC First", "INDUS" to "IndusInd Bank", "YESB" to "Yes Bank",
        "BOBTXN" to "Bank of Baroda", "BOBSMS" to "Bank of Baroda", "BOBCRD" to "BOBCARD", "BOB" to "Bank of Baroda",
        "PNB" to "PNB", "CANB" to "Canara Bank", "UNIONB" to "Union Bank", "UBOI" to "Union Bank",
        "FEDBNK" to "Federal Bank", "FEDERL" to "Federal Bank", "AUBANK" to "AU Bank", "RBL" to "RBL Bank",
        "IDBI" to "IDBI Bank", "BOI" to "Bank of India", "CENTBK" to "Central Bank", "INDBNK" to "Indian Bank",
        "IOB" to "IOB", "DBS" to "DBS", "HSBC" to "HSBC", "SCB" to "Standard Chartered", "CITI" to "Citi",
        "AMEX" to "American Express", "ONECRD" to "OneCard", "SLCE" to "slice", "JUPITR" to "Jupiter",
        "FIMONY" to "Fi", "PAYTM" to "Paytm", "AIRBNK" to "Airtel Payments Bank", "AMAZON" to "Amazon Pay",
        "APAY" to "Amazon Pay", "PHONPE" to "PhonePe", "GPAY" to "Google Pay", "CRED" to "CRED",
        "MOBIKW" to "MobiKwik", "NSDLPB" to "NSDL Payments Bank", "EQUITS" to "Equitas", "UJJIVN" to "Ujjivan",
        "BANDHN" to "Bandhan Bank", "KVB" to "Karur Vysya", "CUB" to "City Union Bank", "SIB" to "South Indian Bank",
        "JTEDGE" to "Jupiter Edge (CSB)", "JPTR" to "Jupiter", "JUPTR" to "Jupiter", "PAYZAP" to "PayZapp", "SBMSMS" to "SBI",
        "SCAPIA" to "Scapia (Federal)", "FEDSCP" to "Scapia (Federal)", "TNUCRD" to "Tata Neu HDFC card",
        "JUSPAY" to "Amazon Pay", "IRSMSA" to "IRCTC eWallet",
    )

    fun institutionFor(id: SenderId): String? {
        if (!isBusiness(id)) return null
        val h = id.header
        return institutions.firstOrNull { h.contains(it.first) }?.second
    }

    /** Institutions that only issue credit cards: their card spends are always credit-card spends. */
    val cardOnlyIssuers = setOf("SBI Card", "American Express", "OneCard", "BOBCARD", "slice", "Jupiter Edge (CSB)", "Scapia (Federal)")

    /**
     * Senders whose messages are never ledger rows: exchanges, depositories, merchants, apps, telcos, EPFO.
     * Their money mentions are trade confirmations, order notes, promos or balances, and the real money movement
     * arrives separately from your bank. Counting them would double count. Seeded from your census.
     */
    private val infoHeaders = setOf(
        "NSESMS", "NSETRA", "NSEIPO", "BSELTD", "BSESMS", "CDSLTX", "CDSLEV", "NSDLCA", "NSDLTX", "KOTAKN", "KOTAKS", "ZERODH", "GROWWI", "UPSTOX",
        "ZOMATO", "SWIGGY", "BIGBKT", "ZEPTON", "ZEPTO", "GROFRS", "BLNKIT", "FLPKRT", "AMAZON", "MYNTRA", "AIRTEL", "AIRINF", "JIOPAY", "JIOINF",
        "HOWZAT", "MPLPRO", "JNGRMY", "DREAM1", "NBHOME", "EPFOHO", "UIDAI", "TATANU", "MYTNEU", "PTNNPS", "ITDCPC", "SMRTBY", "SBIGEN", "ZRODHA", "PFGAME", "WINZOG", "BABAZI", "RUMCLT", "CWINKS", "MEESHO", "PORTER", "MYCLIQ", "POSTPE", "OLAMNY", "SMPLPL",
    )
    fun isInfoSender(id: SenderId): Boolean = id.header in infoHeaders
}
