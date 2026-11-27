# Expense Tracker

A private Android expense tracker that reads your bank SMS on the phone and builds a de-duplicated ledger. It has **no internet permission**, so nothing can leave the device except backups and exports you make yourself.

This build covers phases 0–6 (weeks 1–10) of the build plan, 88 features in total. Feature IDs like `A4` and `D2` match `sms-expense-tracker-feature-spec.md`.

## Install

1. Push to `main`. GitHub Actions runs the core tests and builds the APK.
2. Download the `expense-tracker-apk` artifact from the run, then install it.
3. On first launch, allow SMS. If Android blocks it (this happens for sideloaded apps on Android 13 and later): **App info → ⋮ → Allow restricted settings**, then try again. The onboarding screen walks you through this.

Every CI build is signed with the committed `app/debug.keystore`, so each new APK installs over the old one and your encrypted ledger is kept. Don't change this key: a different key forces an uninstall, which wipes the data.

### Your own release key (M6, recommended before 2027)

Google's developer verification starts blocking unregistered sideloaded apps on certified phones in 2027. To prepare:

1. Create a release keystore and add four repo secrets: `RELEASE_KEYSTORE_BASE64`, `RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`. CI then signs with your key instead.
2. Create a free **limited distribution** account in the Android Developer Console (up to 20 devices, no ID or fee) and register the package `com.deep.expense` with that signed APK.
3. Switching from the debug key to the release key needs one uninstall. **Take a backup first** (Settings → Backup), then restore after reinstalling.

`adb install` stays exempt as a fallback.

## Layout

```
core/   pure Kotlin, no Android: parser, ledger engine, insights, statement parsing. Tested in CI.
app/    Android: Room + SQLCipher, SMS receiver + reconcile sweep, workers, import, backup, Compose UI
```

| Area | Where |
|---|---|
| Parsing (B1–B8) | `core/.../parser` — `Classifier` (incl. failed/declined guard), `Templates` (per bank), `Extract` (amount, date, a/c, VPA, ref), `SmsParser` |
| Ledger integrity (D1–D7) | `core/.../ledger/Ledger.kt` — dedup, self-transfers, card bill = transfer, investments, refunds, UPI Lite, cash |
| Merchants (E1–E6) | `core/.../ledger/Merchants.kt` — seed dictionary (~200), VPA/QR handling, person vs merchant |
| Rules / learner (F2, F6) | `core/.../ledger/Rules.kt`, `Learner.kt` |
| Insights (G1–G11, H, I, L3) | `core/.../insights` |
| Statements (A10, A11, A13) | `core/.../importers/Statements.kt` + `app/.../importer/ImportManager.kt` (PDF via PDFBox, XLSX, CSV, undo) |

## The parser corpus (B7): read this before changing a template

`core/src/test/resources/corpus.tsv` holds the golden test messages. CI fails if precision drops below 98%. The starter corpus is **synthetic**, shaped like common Indian alerts. Your banks' real wording will differ.

1. Open **More → Sender census** and export the JSON. Names, VPAs and long numbers are redacted.
2. For each of your top senders, add 5–10 real (anonymised) messages to `corpus.tsv` with the expected type, amount, direction, last4 and counterparty.
3. Run the tests. Every failure is a template to add or fix in `Templates.kt` or `Extract.kt`.
4. Bump `SmsParser.VERSION`. The app re-parses all history on the next open and keeps your edits and rules.

Run locally with `gradle :core:test`.

## Phase gates to run on your phone

| Gate | How |
|---|---|
| Census done (Phase 0) | More → Sender census → export |
| Precision ≥98%, recall ≥95% (Phase 1) | CI corpus test + More → Coverage |
| One month within ±2% of statements (Phase 2) | Pick a month, compute true spend by hand from statements, compare with Insights → Last month |
| 7 days using only this app (Phase 3) | Daily use; backup + restore reproduces identical totals |
| Within ±1%, no balance gaps above ₹500 (Phase 4) | Import that month's statements; Account → Missing transactions check |
| All known subscriptions detected (Phase 5) | Write your list first, then check Plan |
| ≥95% categorised, <10 corrections/week (Phase 6) | Breakdown → Category ("Uncategorised" share) |

## Known limits

- **RCS-only alerts:** if your bank sends RCS, those messages aren't in the SMS inbox. Turn on Settings → Capture app notifications, and use the balance-gap check to find what's missing.
- **UPI Lite:** there's no per-payment SMS. Import your UPI-app statement with the account set to "UPI Lite".
- **Old `.xls` statements:** not supported. Download CSV, XLSX or PDF instead.
- **iPhone (M7):** not in this build; it's phase 8.
