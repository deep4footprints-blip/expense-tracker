package com.deep.expense.core.parser

import com.deep.expense.core.model.Direction

/**
 * B1: per-institution templates. Each template is a regex with named groups:
 *   amt (required), acct, cp (counterparty), ref, bal.
 * These are best-effort shapes of common Indian alert formats. Verify against your own sender census and
 * add a corpus case for every template you add or change.
 */
data class Template(
    val id: String,
    val institution: String?,          // null = any institution
    val direction: Direction,
    val regex: Regex,
    val cardSpend: Boolean = false,
)

object Templates {
    private fun t(id: String, inst: String?, dir: Direction, p: String, card: Boolean = false) =
        Template(id, inst, dir, Regex(p, setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), card)

    private const val A = "(?:rs\\.?|inr|₹)\\s*(?<amt>[0-9][0-9,]*(?:\\.[0-9]{1,2})?)"
    private const val ACCT = "[x*]*(?<acct>[0-9]{3,6})"

    val all: List<Template> = listOf(
        // HDFC Bank
        t("hdfc.upi.sent.v1", "HDFC Bank", Direction.DEBIT, "sent\\s+$A\\s+from\\s+hdfc bank a/c\\s*$ACCT\\s+to\\s+(?<cp>.+?)\\s+on\\s+.*?ref\\s*(?<ref>[0-9]{6,})"),
        t("hdfc.upi.recv.v1", "HDFC Bank", Direction.CREDIT, "$A\\s+credited to hdfc bank a/c\\s*$ACCT\\s+on\\s+.*?from\\s+(?:vpa\\s+)?(?<cp>\\S+)\\s*\\(upi\\s*(?<ref>[0-9]{6,})\\)"),
        t("hdfc.card.spent.v1", "HDFC Bank", Direction.DEBIT, "spent\\s+$A\\s+on\\s+hdfc bank card\\s*$ACCT\\s+at\\s+(?<cp>.+?)\\s+on\\s+", card = true),
        t("hdfc.debit.v1", "HDFC Bank", Direction.DEBIT, "$A\\s+(?:has been\\s+)?debited from (?:a/c|account)\\s*$ACCT\\s+(?:on\\s+\\S+\\s+)?(?:to|towards)\\s+(?<cp>.+?)(?:\\.|\\s+on\\s|\\s+ref|$)"),
        // ICICI Bank
        t("icici.upi.debit.v1", "ICICI Bank", Direction.DEBIT, "icici bank acct\\s*$ACCT\\s+debited for\\s+$A\\s+on\\s+\\S+;\\s*(?<cp>.+?)\\s+credited\\.\\s*upi[:\\s]*(?<ref>[0-9]{6,})"),
        t("icici.credit.v1", "ICICI Bank", Direction.CREDIT, "icici bank account\\s*$ACCT\\s+(?:is\\s+)?credited with\\s+$A\\s+on\\s+\\S+\\s+(?:by|from|info)\\s+(?<cp>.+?)(?:\\.|\\s+upi|\\s+ref|$)"),
        t("icici.card.spent.v1", "ICICI Bank", Direction.DEBIT, "$A\\s+spent (?:using|on) icici bank card\\s*$ACCT\\s+on\\s+\\S+\\s+(?:on|at)\\s+(?<cp>.+?)\\.\\s*avl", card = true),
        // SBI
        t("sbi.upi.debit.v1", "SBI", Direction.DEBIT, "a/c\\s*$ACCT\\s+debited by\\s+(?<amt>[0-9][0-9,]*(?:\\.[0-9]{1,2})?)\\s+on date\\s+\\S+\\s+trf to\\s+(?<cp>.+?)\\s+ref\\s*no\\s*(?<ref>[0-9]{6,})"),
        t("sbi.upi.credit.v1", "SBI", Direction.CREDIT, "a/c\\s*$ACCT[-\\s]*credited by\\s+$A\\s+on\\s+\\S+\\s+transfer from\\s+(?<cp>.+?)\\s+ref\\s*no\\s*(?<ref>[0-9]{6,})"),
        t("sbicard.spent.v1", "SBI Card", Direction.DEBIT, "(?:rs\\.?|inr|₹)\\s*(?<amt>[0-9][0-9,]*(?:\\.[0-9]{1,2})?)\\s+spent on your sbi credit card ending\\s*(?<acct>[0-9]{4})\\s+at\\s+(?<cp>.+?)\\s+on\\s+", card = true),
        // Axis
        t("axis.debit.v1", "Axis Bank", Direction.DEBIT, "$A\\s+debited\\s+a/c no\\.?\\s*$ACCT\\s+.*?(?:upi|imps|neft)/(?:p2[am]/)?(?<ref>[0-9]{6,})/(?<cp>[^\\n/]+?)(?:\\s+not you|\\s*$|\\.)"),
        t("axis.credit.v1", "Axis Bank", Direction.CREDIT, "$A\\s+credited to\\s+a/c no\\.?\\s*$ACCT\\s+.*?(?:upi|imps|neft)/(?:p2[am]/)?(?<ref>[0-9]{6,})/(?<cp>[^\\n/]+?)(?:\\s+not you|\\s*$|\\.)"),
        t("axis.card.spent.v1", "Axis Bank", Direction.DEBIT, "spent\\s+card no\\.?\\s*$ACCT\\s+$A\\s+\\S+\\s+\\S+\\s+(?<cp>.+?)\\s+avl", card = true),
        // AU Small Finance Bank: "Dr INR 191.49 - AU A/c X6853 21-NOV-2026 UPI/DR/6325.../ZOMATO LTD/HDFC/50 Bal INR ..."
        t("au.upi.dr.v1", "AU Bank", Direction.DEBIT, "^\\s*dr\\.?\\s+$A\\s*-\\s*au a/c\\s*$ACCT\\s+\\S+[.\\s]+(?:upi|imps|neft)/dr/(?<ref>[0-9]{6,})/(?<cp>[^/]+?)/"),
        t("au.upi.cr.v1", "AU Bank", Direction.CREDIT, "^\\s*cr\\.?\\s+$A\\s*-\\s*au a/c\\s*$ACCT\\s+\\S+[.\\s]+(?:upi|imps|neft)/cr/(?<ref>[0-9]{6,})/(?<cp>[^/]+?)/"),
        t("au.card.dr.v1", "AU Bank", Direction.DEBIT, "^\\s*dr\\.?\\s+$A\\s*-\\s*au a/c\\s*$ACCT\\s+\\S+[.\\s]+[a-z]{2,4}-[0-9]{3,6}-(?<ref>[0-9]{6,})\\s+-\\s*(?<cp>.+?)\\s*[.\\s]\\s*bal\\b"),
        t("au.generic.dr.v1", "AU Bank", Direction.DEBIT, "^\\s*dr\\.?\\s+$A\\s*-\\s*au a/c\\s*$ACCT\\b"),
        t("au.generic.cr.v1", "AU Bank", Direction.CREDIT, "^\\s*cr\\.?\\s+$A\\s*-\\s*au a/c\\s*$ACCT\\b"),
        // Kotak
        t("kotak.upi.sent.v1", "Kotak Bank", Direction.DEBIT, "sent\\s+$A\\s+from kotak bank a/?c\\s*$ACCT\\s+to\\s+(?<cp>\\S+)\\s+on\\s+.*?upi ref[:\\s]*(?<ref>[0-9]{6,})"),
        t("kotak.upi.recv.v1", "Kotak Bank", Direction.CREDIT, "received\\s+$A\\s+in your kotak bank a/?c\\s*$ACCT\\s+from\\s+(?<cp>\\S+)\\s+on\\s+.*?upi ref[:\\s]*(?<ref>[0-9]{6,})"),
        // Generic card shape used by several issuers
        t("generic.card.spent.v1", null, Direction.DEBIT, "$A\\s+(?:was\\s+)?spent (?:on|using|via) (?:your\\s+)?(?:\\S+\\s+){0,3}(?:credit\\s+)?card\\s*(?:no\\.?\\s*)?(?:ending\\s*(?:with|in)?\\s*)?$ACCT\\s+(?:at|on)\\s+(?<cp>.+?)\\s+on\\s+", card = true),
    )
}
