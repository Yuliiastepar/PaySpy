# PaySpy – Implementation Design

*Version 1.5 · 24 November 2026 · Status: ready for implementation*
*Changes in 1.5: the parser accepts NBSP (U+00A0) and narrow NBSP (U+202F) between the number and the currency (6.3); open retrofits of already-built code are assigned to the first step that depends on them, as that step's first bullets: the parser fix to step 7, the test WorkManager to step 7, the design 1.3 future-date rule in `RateResolver`/`syncPending` and the small step-4 verifier notes to step 9, negative values in `MoneyMath` (design 1.2) to step 10. Signed amounts (refunds) stay open until step 14 (D9). No new steps, no schema change.*
*Changes in 1.4: new feature "Balance correction" (D17–D19, 1.2, 4.1, 4.2, 4.5, 4.8, 5.1, 5.3, 6.7, 6.8, new 6.9, section 7, F10, step 15, R12, Appendix A). The user enters a card's real balance from the bank app; the difference is stored as an ADJUSTMENT row that counts in card balances and free money but never in income, expenses or the report. Steps 1–14 are not renumbered; step 15 lists the changes to the already-built steps 2–4.*
*Changes in 1.3: payment dates in the future never get another day's rate and are not a sync failure (D6, 5.2, 6.2, step 4 tests). Reason: NBU also publishes weekend rates, so "no rate for this date" in practice means a future date.*
*Changes in 1.2: NBU rate is an estimate ("~" marker, D15); new rate rule — no rate is stored when NBU fails, provisional rates are replaced (D6, D7, 4.5 `rate_provisional`, 5.2, 6.2, F3-06, F3-07, R6); card balance in the card's own currency (D16, 4.2, 6.7); negative amounts in conversions (5.1).*
*Sources: `docs/design/SPEC.md`, `docs/design/ACCEPTANCE_CRITERIA.md`, `docs/design/PaySpy – Design Document.md` (v1.0). This document supersedes v1.0 for implementation and is self-contained: an implementer must not need any other file except the two source documents it cites.*

> **For the implementing LLM.** The hard decisions are made here. Do not redesign. Follow section 9 (Implementation steps) in order, one step at a time: implement, write the step's tests, run them, then move on. If something cannot be done as written, do the closest faithful thing and record the deviation. Every rule below has a *Basis* tag pointing to the SPEC (S1.1 … S5.3, SPEC §n) or to an acceptance criterion (F1-01 … F9-10, AC §n).

---

## 1. Goal and scope

### 1.1 Problem

> "I have several cards in EUR and UAH, and I need to see where my money goes and how much free money I really have left."

PaySpy is a personal Android app for **one person on one phone**. It records Google Wallet payments automatically from their notifications, lets the user add and edit transactions by hand, converts everything into one base currency (EUR or UAH) with the National Bank of Ukraine (NBU) rate of the payment day, and shows card balances, total free money and a monthly overview.

### 1.2 In scope (MVP)

| Area | SPEC |
|---|---|
| Capture of Google Wallet payment notifications, even when the app is closed or after a reboot | S1.1, S1.4 |
| "Nerozpoznané" (unrecognised) records with raw text, completed by hand | S1.2 |
| Duplicate protection (same amount, currency and merchant within 120 s) | S1.3 |
| Manual add, edit and delete of expense, income and transfer | S2.1, S2.2 |
| Automatic category from merchant rules, editable | S2.3, S5.3 |
| Transaction list filtered by month, category and card | S2.4 |
| Original amount plus EUR and UAH snapshots at the NBU rate of the payment day | S2.5 |
| Cards with initial balance, computed current balance, total free money | S3.1–S3.3 |
| Balance correction: the user enters a card's real balance, the difference is stored as an adjustment (design 1.4) | D17, F10 |
| Monthly overview: income, expenses, balance, pie chart, category list, largest category, average daily expense | S4.1–S4.4 |
| Settings: notification-access guide and status, base currency EUR/UAH, categories and rules | S5.1–S5.3 |

### 1.3 Out of scope (do not build)

Sign-in, PIN or biometrics, SMS parsing, parsing of bank-app notifications, backup/export/import, limits and alerts, period comparison or yearly views, iOS, Google Play, cloud or accounts, bank APIs, receipt scanning, budgets, savings goals, self-learning categories, deleting cards. *Basis: SPEC §5; card deletion: v1.0 §7 item 4.*

### 1.4 Fixed constraints

- Native Android, **Kotlin + Jetpack Compose, MVVM**, one Gradle module `:app`. *SPEC §4.*
- No server. All data stays on the phone. The only network traffic is the NBU exchange-rate request. *SPEC §4 Data.*
- Libraries: Room, DataStore, WorkManager, Retrofit (NBU only), NotificationListenerService. Nothing else at runtime except AndroidX/Compose/Navigation basics, OkHttp (comes with Retrofit) and kotlinx.serialization. **No DI framework, no chart library** (the pie chart is drawn with Compose `Canvas`; Vico is not added because it has no pie chart). *SPEC §4 Technologies ("bez zbytočných knižníc").*
- **UI language: Slovak only.** All user-visible text goes in `res/values/strings.xml`. No other locales.
- **minSdk 26**, targetSdk/compileSdk 35.
- Distribution: a signed APK installed with `adb`. Not Google Play. *SPEC §4.*

### 1.5 Decisions made for this version (resolving open questions)

| # | Question | Decision |
|---|---|---|
| D1 | UI language | Slovak only. |
| D2 | F3-03 vs F3-08 contradiction | A EUR transaction with base EUR makes **no NBU request while it is being saved**. Its base amount equals the original. Its UAH snapshot and `rate_x10000` are filled from a **cached exact-date** NBU rate if one exists, otherwise left empty and filled later by the background sync. F3-03's "stored rate = 1,0000" is **superseded** (see the amended F3-03 in section 8). |
| D3 | minSdk | 26 (Android 8.0). |
| D4 | Real notification samples | Not available yet. The parser is written against provisional formats, with **synthetic** fixtures. F1-02 stays open until stage E1 adds ≥ 20 real anonymised samples per bank (section 9, step 14, done later by a human). |
| D5 | Month | Calendar month in the device time zone. *SPEC §6.* |
| D6 | Missing rate for a day | **NBU answered that the day has no rate** (empty answer; NBU publishes weekend rates too, so this is rare for past dates): the rate of the closest earlier day is used and its date is stored in `rate_date`; this rate is final. **A payment date after today** (`clock`) never gets another day's rate: only that day's exact rate is used once NBU publishes it; until then the row stays "bez kurzu" and this is not a sync failure. **NBU did not answer** (HTTP error, timeout, no network): sync stores nothing and retries later. Only manual entry may store an earlier-day rate in that case, marked provisional; sync replaces it with the payment day's rate as soon as that is available (6.2). *SPEC §6, F3-06, F3-07.* |
| D7 | Rate after editing amount/date | Never re-fetched. An amount or currency edit recomputes snapshots from the **stored** rate. A **final** rate is never changed; a **provisional** rate is replaced only by sync (6.2). *SPEC §6, F3-05.* |
| D8 | Card for a captured payment | The only card whose currency equals the payment currency. If there are zero or several, `card_id` stays NULL and the row is marked "vyber kartu". *SPEC §6.* |
| D9 | Refunds/declined payments | Saved as "Nerozpoznané" until real samples show their format. *SPEC §6.* Known gap until step 14: the provisional parser ignores a leading sign, so a signed amount such as `−12,40 €` is captured as an expense of 12,40 €. Step 14 decides the refund rule from real samples (design 1.5). |
| D10 | Transfers between currencies | Both amounts are entered. *SPEC §6.* |
| D11 | Initial balance date | First app launch; no date is stored. *SPEC §6.* |
| D12 | Total free money in mixed currencies | A non-base card balance is converted with the **latest cached** NBU rate. |
| D13 | Expense/income whose currency ≠ card currency | The card balance uses that row's stored snapshot in the card's currency. |
| D14 | Unrecognised notifications and dedup | Not deduplicated by the 120 s rule (they have no amount). Only an exact re-delivery (same `received_at` **and** same raw title + text) is skipped. |
| D15 | Accuracy of converted amounts | The bank debits at its own rate, so an NBU conversion is only an estimate. Every amount shown in a currency other than its original one, and every total that includes such an amount, is prefixed with "~" (4.5, section 7). |
| D16 | Currency of a card balance | Always the card's own currency (4.2, 6.7). Conversion to the base currency happens only for total free money (D12). |
| D17 | Balance correction (design 1.4) | On the Karty screen the user enters a card's **real balance in the card's own currency**, taken from the bank app. The app computes `adjustment = real − calculated` (calculated = the balance of 6.7 at that moment) and stores it as **one `transactions` row of type `ADJUSTMENT`**, signed, in the card's currency, dated now (`occurred_at = created_at = clock.millis()`). An ADJUSTMENT counts in the card balance and therefore in total free money, but **never** in income, expenses, category sums or the monthly report. The card shows the date of its latest ADJUSTMENT. An ADJUSTMENT cannot be edited, only deleted (6.9). |
| D18 | Correction while rates are pending | Refused while the card has income/expense rows without a card-currency snapshot (`rowsWithoutRate > 0`) or with a provisional rate (`provisionalRows > 0`): the calculated balance will still change when sync fills those rates, so the adjustment would count the same money twice. The UI says which rows to wait for (6.9). |
| D19 | Real balance equals the calculated one | No row is written; the UI shows "Zostatok sedí" and the last-correction date stays unchanged (a zero ADJUSTMENT is never stored). |

---

## 2. Architecture overview

```
NotificationListenerService (PaySpyListener)
        │ pkg, title, text, postTime
        ▼
CaptureService ──► NotificationParser (pure) ──► Dedup (DB query) ──► CategoryMatcher (pure)
        │                                                                 │
        ▼                                                                 ▼
   RateResolver ◄── exchange_rate cache ◄── RateSyncWorker ◄── NbuRateSource (Retrofit)
        │
        ▼
   Room DB (transactions, card, category, merchant_rule, exchange_rate)
        ▲
Repositories (Flow) ◄── ViewModels ◄── Compose screens
        ▲
SettingsRepository (DataStore: base currency)
```

- **Layers.** `domain` = pure Kotlin, no `android.*` imports. Repositories use Room/DataStore/WorkManager. ViewModels talk only to repositories. Composables talk only to ViewModels.
- **Wiring.** Manual, through `AppContainer`, created in `PaySpyApp : Application`. ViewModels are built with `viewModelFactory { initializer { … } }`.
- **Reactivity.** Every read API returns `Flow`, so screens update without a restart. *F6-07.*
- **Testability.** `java.time.Clock` and `RateSource` are injected everywhere time or rates are used. *AC §8.*

---

## 3. Project structure and affected files

Package and namespace: **`sk.payspy`**. `applicationId = "sk.payspy"`; the debug build uses `applicationIdSuffix = ".debug"`.

```
payspy/
├─ settings.gradle.kts
├─ build.gradle.kts
├─ gradle.properties
├─ gradle/libs.versions.toml
├─ gradle/wrapper/…                          # Gradle wrapper (committed)
├─ keystore.properties                       # NOT committed (in .gitignore); optional
├─ .gitignore
├─ README.md
├─ docs/
│  ├─ design/ (SPEC.md, ACCEPTANCE_CRITERIA.md, this file)
│  └─ MANUAL_ACCEPTANCE.md                   # manual on-phone checklist (step 13)
└─ app/
   ├─ build.gradle.kts
   ├─ proguard-rules.pro
   ├─ schemas/                               # exported Room schemas (committed)
   └─ src/
      ├─ main/
      │  ├─ AndroidManifest.xml
      │  ├─ res/values/strings.xml, colors.xml, themes.xml
      │  ├─ res/xml/data_extraction_rules.xml, backup_rules.xml
      │  └─ java/sk/payspy/
      │     ├─ PaySpyApp.kt
      │     ├─ AppContainer.kt
      │     ├─ MainActivity.kt
      │     ├─ domain/
      │     │  ├─ Currency.kt                # enum Currency, TxType, TxSource, CategoryKind
      │     │  ├─ MoneyMath.kt               # divHalfUp, convert, snapshots
      │     │  ├─ AmountInput.kt             # user text → minor units
      │     │  ├─ MoneyFormatter.kt          # minor units → "1 000,00 €"
      │     │  ├─ Merchant.kt                # merchantKey()
      │     │  ├─ NotificationParser.kt      # ParseResult, parse()
      │     │  ├─ CategoryMatcher.kt
      │     │  ├─ BalanceCalculator.kt
      │     │  └─ ReportCalculator.kt        # MonthReport, BalanceSign, CategorySlice
      │     ├─ data/
      │     │  ├─ db/PaySpyDatabase.kt, Converters.kt, SeedCallback.kt
      │     │  ├─ db/entity/{Card,Category,MerchantRule,Transaction,ExchangeRate}Entity.kt
      │     │  ├─ db/dao/{Card,Category,MerchantRule,Transaction,ExchangeRate}Dao.kt
      │     │  ├─ rates/NbuApi.kt, NbuRateSource.kt, RateSource.kt, RateResolver.kt,
      │     │  │        RateRepository.kt, RateSyncWorker.kt
      │     │  ├─ prefs/SettingsRepository.kt
      │     │  └─ repo/TransactionRepository.kt, CardRepository.kt, CategoryRepository.kt,
      │     │          RuleRepository.kt, ReportRepository.kt
      │     ├─ capture/
      │     │  ├─ PaySpyListener.kt
      │     │  ├─ CaptureService.kt
      │     │  └─ AllowedPackages.kt         # main set (Google Wallet) + BuildTypePackages.EXTRA
      │     └─ ui/
      │        ├─ PaySpyNavHost.kt, theme/
      │        ├─ components/ (MoneyText, MonthSwitcher, Badge, PieChart)
      │        ├─ transactions/ TransactionListScreen.kt, TransactionListViewModel.kt
      │        ├─ editor/       TransactionEditorScreen.kt, TransactionEditorViewModel.kt
      │        ├─ cards/        CardsScreen.kt, CardEditorScreen.kt, CardsViewModel.kt,
      │        │                BalanceCorrectionDialog.kt (step 15)
      │        ├─ report/       ReportScreen.kt, ReportViewModel.kt
      │        └─ settings/     SettingsScreen.kt, CategoriesScreen.kt, RulesScreen.kt, SettingsViewModel.kt
      ├─ debug/java/sk/payspy/capture/BuildTypePackages.kt    # EXTRA = setOf("com.android.shell")
      ├─ release/java/sk/payspy/capture/BuildTypePackages.kt  # EXTRA = emptySet()
      └─ test/
         ├─ java/sk/payspy/… (unit + Robolectric tests, see section 10)
         └─ resources/notifications/{tatra,monobank,sense}.json
```

### 3.1 Toolchain and dependency versions

Use these versions, or newer stable versions that compile together. Record any change as a deviation.

| Item | Version |
|---|---|
| JDK | 17 |
| Gradle wrapper | 8.11.1 |
| Android Gradle Plugin | 8.7.3 |
| Kotlin (+ `plugin.compose`, `plugin.serialization`) | 2.1.0 |
| KSP | 2.1.0-1.0.29 |
| Compose BOM | 2024.12.01 (material3, ui, ui-tooling-preview; ui-tooling as debugImplementation) |
| activity-compose | 1.9.3 |
| lifecycle (runtime-compose, viewmodel-compose) | 2.8.7 |
| navigation-compose | 2.8.5 |
| Room (runtime, ktx, compiler via KSP, testing) | 2.6.1 |
| DataStore preferences | 1.1.1 |
| WorkManager (runtime-ktx, testing) | 2.10.0 |
| Retrofit + converter-kotlinx-serialization | 2.11.0 |
| OkHttp | 4.12.0 |
| kotlinx-serialization-json | 1.7.3 |
| kotlinx-coroutines (android, test) | 1.9.0 |
| JUnit 4 | 4.13.2 |
| Robolectric | 4.14.1 |
| androidx.test:core-ktx | 1.6.1 |

`app/build.gradle.kts` essentials:

- `compileSdk = 35`, `minSdk = 26`, `targetSdk = 35`, Java/Kotlin target 17.
- `buildFeatures { compose = true; buildConfig = true }`.
- `ksp { arg("room.schemaLocation", "$projectDir/schemas") }`.
- `testOptions { unitTests { isIncludeAndroidResources = true } }` (Robolectric).
- Release: `isMinifyEnabled = false` (keeps the build simple). `signingConfig` comes from `keystore.properties` **only if that file exists**; otherwise the release build is unsigned.

---

## 4. Data model

### 4.1 Conventions

- **Money is `Long` in minor units** (cents / kopiykas). `Float`/`Double` are never used for money anywhere: storage, parsing, arithmetic or tests. *AC §2, F6-06.*
- **The NBU rate is `Long` = UAH per 1 EUR × 10 000** (50.0000 → `500000`). *F3-09 (4 decimals).*
- **Timestamps** are epoch milliseconds (`Long`). Calendar dates and months are derived in `clock.zone`. Dates stored as text use ISO `yyyy-MM-dd` (Room `TypeConverter` for `LocalDate`).
- **Enums** are stored as TEXT (their `name`).
- Supported currencies are exactly `EUR` and `UAH`. *SPEC §4.*

```kotlin
enum class Currency { EUR, UAH }
enum class TxType { EXPENSE, INCOME, TRANSFER, UNRECOGNIZED, ADJUSTMENT }   // ADJUSTMENT: design 1.4, D17
enum class TxSource { NOTIFICATION, MANUAL }
enum class CategoryKind { EXPENSE, INCOME }
```

### 4.2 Table `card`  *(S3.1, S3.2)*

| Column | Kotlin | Notes |
|---|---|---|
| `id` | `Long` PK autoGenerate | |
| `name` | `String` | e.g. "Tatra"; non-blank |
| `bank` | `String` | free text (Tatra banka, monobank, Sense Bank) |
| `currency` | `Currency` | **cannot be changed after creation** (it would break the stored history) |
| `initial_balance_minor` | `Long` | may be negative |

No stored balance column; balances are computed (section 6.7). No stored "last correction" column either: it is `MAX(occurred_at)` of the card's ADJUSTMENT rows (6.7, D17), so deleting an adjustment brings back the previous date by itself.

**The balance is always computed and shown in the card's own `currency`** (D16), never in the base currency; switching the base does not change it. The currency is read from this table by the balance query, never passed in by the caller (6.7). A balance may be negative; converting it for free money follows 5.1 (negative values allowed).

### 4.3 Table `category`  *(S2.3, S4.2, S5.3)*

| Column | Kotlin | Notes |
|---|---|---|
| `id` | `Long` PK | |
| `name` | `String` | editable, unique per kind |
| `kind` | `CategoryKind` | |
| `is_default` | `Boolean` | exactly one default per kind; default rows cannot be deleted |

**Seed** (inserted in `RoomDatabase.Callback.onCreate`, in this order):
EXPENSE: **Nezaradené** (default), Potraviny, Doprava, Bývanie a účty, Reštaurácie a kaviarne, Zábava, Zdravie, Oblečenie.
INCOME: **Iný príjem** (default), Štipendium, Brigáda.
*Basis: F1-01 (every record has a category), T6 test set.*

**Deleting a non-default category** (in one DB transaction): its transactions are reassigned to the default category of the same kind, and its merchant rules are deleted.

### 4.4 Table `merchant_rule`  *(S2.3, S5.3)*

| Column | Kotlin | Notes |
|---|---|---|
| `id` | `Long` PK | |
| `pattern` | `String` | stored already normalised with `merchantKey()`; non-blank; unique |
| `category_id` | `Long` FK → category (CASCADE delete) | must be an EXPENSE category |

No rules are seeded.

### 4.5 Table `transactions`  *(S1.1–S1.3, S2.1–S2.5, AC §2, §8)*

It is named `transactions` because `transaction` is an SQL keyword.

| Column | Kotlin | Basis / meaning |
|---|---|---|
| `id` | `Long` PK | |
| `type` | `TxType` | S2.1, S1.2 |
| `source` | `TxSource` | F1-01, F9-09 |
| `occurred_at` | `Long` | payment time. Notifications: `postTime`. Manual: the chosen date at 12:00 local time (avoids time-zone edge shifts). |
| `received_at` | `Long?` | AC "čas prijatia" = `postTime`. Only NOTIFICATION rows. Used by dedup. |
| `created_at` | `Long` | AC "čas zápisu" = `clock.millis()` at insert. Never changed by edits. F1-01. |
| `card_id` | `Long?` FK → card (RESTRICT) | NULL = card not chosen yet ("vyber kartu"), or UNRECOGNIZED |
| `transfer_card_id` | `Long?` FK → card (RESTRICT) | TRANSFER target |
| `category_id` | `Long?` FK → category (RESTRICT) | required for EXPENSE/INCOME; NULL for TRANSFER/UNRECOGNIZED |
| `merchant` | `String?` | display value, trimmed |
| `merchant_key` | `String?` | `merchantKey(merchant)`, computed in Kotlin (SQLite `LOWER()` handles only ASCII). F9-06. |
| `note` | `String?` | S2.1 |
| `amount_minor` | `Long?` | original amount, always ≥ 0 (the type gives the direction), **except ADJUSTMENT**, where it is signed and ≠ 0 (negative = the real balance is lower than calculated). NULL only for UNRECOGNIZED. |
| `currency` | `Currency?` | original currency. NULL only for UNRECOGNIZED. ADJUSTMENT: always the card's currency. |
| `transfer_amount_minor` | `Long?` | TRANSFER only: amount received, in the target card's currency |
| `amount_eur_minor` | `Long?` | EUR snapshot. Equals `amount_minor` if the original is EUR. NULL = no rate yet. |
| `amount_uah_minor` | `Long?` | UAH snapshot. Equals `amount_minor` if the original is UAH. NULL = no rate yet. |
| `rate_x10000` | `Long?` | NBU UAH/EUR rate used. A **final** rate is never overwritten; a **provisional** one is replaced only by sync (6.2). F3-05. |
| `rate_date` | `LocalDate?` | date of the rate actually used (differs from the payment date when NBU has no rate for that day, or for a provisional rate). F3-06. |
| `rate_provisional` | `Boolean`, NOT NULL, default `false` | `true` ⇔ the stored rate is an earlier day's cached rate taken because NBU could not be reached (manual entry only, 6.2). Sync replaces it. Always `false` when `rate_x10000` is NULL. F3-07. |
| `raw_title` | `String?` | notification title exactly as received |
| `raw_text` | `String?` | notification text (big text if present, else text) exactly as received, char for char. Never modified after insert. F1-05, F1-07. |

Raw fields are stored for **every** NOTIFICATION row, parsed or not.

**Indexes:** `occurred_at`; `card_id`; `transfer_card_id`; `category_id`; `(source, currency, amount_minor, merchant_key, received_at)`; `(received_at)`.

**Validation** (in `TransactionRepository`, throws `IllegalArgumentException` with a Slovak message used by the editor). Room has no CHECK support, so these are enforced in code:

| Type | Required | Must be NULL |
|---|---|---|
| EXPENSE / INCOME | `amount_minor ≥ 0`, `currency`, `category_id` whose kind matches the type (EXPENSE→EXPENSE, INCOME→INCOME), `card_id` **for MANUAL rows** | `transfer_*` |
| TRANSFER | `card_id ≠ transfer_card_id`, `amount_minor > 0`, `currency` = source card currency, `transfer_amount_minor > 0` (= `amount_minor` when both cards have the same currency) | `category_id`, `merchant`, snapshots, rate |
| UNRECOGNIZED | `raw_text` (may be empty string), `source = NOTIFICATION` | amount, currency, category, card, snapshots, rate |
| ADJUSTMENT | `card_id`, `amount_minor ≠ 0` (signed), `currency` = that card's currency, `source = MANUAL`, `occurred_at = created_at` | `transfer_*`, `category_id`, `merchant`, `merchant_key`, `note`, `received_at`, snapshots, rate (`rate_provisional = false`), `raw_*` |

TRANSFER and ADJUSTMENT rows have no snapshots: they never enter the report, and balances use the original amounts. ADJUSTMENT rows are written only by `CardRepository.correctBalance` (6.9); `addManual` and `update` reject them.

**Display flags** (derived, not stored):
- **"Nerozpoznané"** ⇔ `type == UNRECOGNIZED`.
- **"bez kurzu"** ⇔ type ∈ {EXPENSE, INCOME} and the snapshot column of the **current base currency** is NULL. *F3-07.*
- **"vyber kartu"** ⇔ type ∈ {EXPENSE, INCOME} and `card_id == null`.
- **"~" (approximate)** ⇔ the amount shown is a snapshot in a currency ≠ the row's original `currency` (D15). A total (report income/expenses/balance, category sum, card balance, free money) gets "~" if it includes at least one such amount. Original amounts, the two amounts of a TRANSFER, and an ADJUSTMENT amount never get "~".
- **"Korekcia zostatku"** ⇔ `type == ADJUSTMENT` (badge in the list, D17). A provisional rate gets "~" like any other conversion; the editor additionally shows its rate date.

### 4.6 Table `exchange_rate`  *(S2.5, F3)*

| Column | Kotlin |
|---|---|
| `rate_date` | `LocalDate` PK |
| `uah_per_eur_x10000` | `Long` |

Insert with `OnConflictStrategy.REPLACE`; this changes only the cache, never transactions.

### 4.7 DataStore preferences  *(S5.2)*

One key: `base_currency` (String, default `"EUR"`). Notification-access and battery state are read live from the system, never stored. *S5.1.*

### 4.8 Migrations

`exportSchema = true`, schema JSON committed under `app/schemas/`. Version 1 for the MVP. Version 1 has not been released yet, so the `rate_provisional` column (design 1.2) is added to version 1 itself, and the committed `1.json` is regenerated; this is allowed only until the first release build is installed. **`fallbackToDestructiveMigration` is forbidden**: the DB is the only copy of the user's data (no backup, SPEC §5). Any later change needs an explicit `Migration` and a migration test.

Design 1.4 (ADJUSTMENT) changes **no column and no index**: `type` is TEXT, so `ADJUSTMENT` is just a new value. The schema stays version 1 and the committed `1.json` must come out unchanged (step 15 checks this). The app is not released, so there is no existing data to migrate.

---

## 5. Interfaces

### 5.1 Domain (pure Kotlin, package `sk.payspy.domain`)

```kotlin
object MoneyMath {
    /** n any sign, d > 0. RoundingMode.HALF_UP (half away from zero), so f(−x) = −f(x).
     *  Uses BigDecimal internally (no overflow). Negative n occurs only for card balances
     *  converted for free money (4.2, 6.7); stored transaction amounts stay ≥ 0 (4.5). */
    fun divHalfUp(n: Long, d: Long): Long
    fun uahToEur(uahMinor: Long, rateX10000: Long): Long = divHalfUp(uahMinor * 10_000, rateX10000)   // use BigDecimal for the product
    fun eurToUah(eurMinor: Long, rateX10000: Long): Long = divHalfUp(eurMinor * rateX10000, 10_000)
    /** Snapshots for an original amount; the missing side is null when rate is null. */
    fun snapshots(amountMinor: Long, currency: Currency, rateX10000: Long?): Snapshots
}
data class Snapshots(val eurMinor: Long?, val uahMinor: Long?)

object AmountInput {
    /** "12,40" "12.40" "1 000,00" "1000" → minor units. Null if empty, negative, >2 decimals or not a number. Uses BigDecimal. */
    fun parse(input: String): Long?
    /** Design 1.4 (6.9): like parse(), but an optional leading "-" or "−" (U+2212) is allowed, so a real
     *  balance may be negative. "-50,00" → −5000; "−0,00" → 0; "--5", "5-" → null. parse() is unchanged. */
    fun parseSigned(input: String): Long?
}

object MoneyFormatter {
    /** 1240,EUR → "12,40 €"; 100000,UAH → "1 000,00 UAH"; thousands separator U+00A0, decimal comma.
     *  signed=true: positive "+264,50 €", negative "−235,50 €" (U+2212), zero "0,00 €". signed=false: negative still gets "−". */
    fun format(minor: Long, currency: Currency, signed: Boolean = false): String
    /** 500000 → "50,0000" */
    fun formatRate(rateX10000: Long): String
}

/** trim() + lowercase(Locale.ROOT). Nothing else (AC: case and edge whitespace only). */
fun merchantKey(merchant: String): String

sealed interface ParseResult {
    data class Parsed(val amountMinor: Long, val currency: Currency, val merchant: String) : ParseResult
    data object Unrecognized : ParseResult
}
object NotificationParser {
    /** Never throws (catch-all inside returns Unrecognized). */
    fun parse(title: String?, text: String?): ParseResult
}

data class Rule(val id: Long, val pattern: String, val categoryId: Long)
object CategoryMatcher {
    /** Longest pattern contained in merchantKey wins; ties → lowest id; none → null. */
    fun match(merchantKey: String, rules: List<Rule>): Long?
}

data class CardFlows(
    val incomeMinor: Long,          // Σ INCOME snapshots in card currency
    val expenseMinor: Long,         // Σ EXPENSE snapshots in card currency
    val transferOutMinor: Long,     // Σ amount_minor where card is source
    val transferInMinor: Long,      // Σ transfer_amount_minor where card is target
    val rowsWithoutRate: Int,       // income/expense rows on this card whose card-currency snapshot is NULL
    val convertedRows: Int,         // income/expense rows counted above whose original currency ≠ card currency ("~", D15)
    val adjustmentMinor: Long = 0,  // design 1.4: Σ signed amount_minor of ADJUSTMENT rows on this card (D17)
    val provisionalRows: Int = 0,   // design 1.4: income/expense rows on this card with rate_provisional = 1 (D18)
)
object BalanceCalculator {
    fun balance(initialMinor: Long, f: CardFlows): Long =
        initialMinor + f.incomeMinor - f.expenseMinor - f.transferOutMinor + f.transferInMinor + f.adjustmentMinor
}

enum class BalanceSign { POSITIVE, NEGATIVE, ZERO }
data class CategorySlice(val categoryId: Long, val name: String, val amountMinor: Long, val percent: Int)
data class MonthReport(
    val month: YearMonth, val base: Currency,
    val incomeMinor: Long, val expenseMinor: Long, val balanceMinor: Long, val sign: BalanceSign,
    val slices: List<CategorySlice>,          // expense categories, amount desc, then name asc; only > 0
    val largest: CategorySlice?,              // slices.firstOrNull()
    val avgDailyExpenseMinor: Long,
    val excludedWithoutRate: Int,             // income/expense rows in month whose base snapshot is NULL
    val approximate: Boolean,                 // at least one counted row has original currency ≠ base ("~", D15)
)
object ReportCalculator {
    fun daysForAverage(month: YearMonth, today: LocalDate): Int  // past: month length; current: today.dayOfMonth; future: 0
    fun build(month: YearMonth, today: LocalDate, base: Currency, incomeMinor: Long, expenseMinor: Long,
              categorySums: List<Triple<Long, String, Long>>, excludedWithoutRate: Int, approximate: Boolean): MonthReport
}
```

### 5.2 Rates (package `sk.payspy.data.rates`)

```kotlin
sealed interface FetchResult {
    data class Rate(val rateX10000: Long) : FetchResult   // NBU returned a positive rate for exactly this date
    data object NoRateForDate : FetchResult               // NBU answered, but the list is empty (weekend, holiday, future date)
    data object Failed : FetchResult                      // HTTP error, timeout, no network, malformed JSON, rate ≤ 0
}
interface RateSource {                       // mocked in tests
    /** Never throws (except CancellationException). */
    suspend fun fetch(date: LocalDate): FetchResult
}

interface NbuApi {                           // Retrofit, base URL https://bank.gov.ua/
    @GET("NBUStatService/v1/statdirectory/exchange?json")
    suspend fun rate(@Query("valcode") valcode: String, @Query("date") date: String /* yyyyMMdd */): List<NbuRateDto>
}
@Serializable data class NbuRateDto(val rate: Double? = null, val exchangedate: String? = null, val cc: String? = null)
```

`NbuRateSource` converts `rate` to ×10000 by going through `BigDecimal(rateDto.rate.toString()).setScale(4, HALF_UP)` (the JSON number is parsed via its string form, never used in arithmetic as Double). The JSON parser uses `ignoreUnknownKeys = true`. OkHttp timeouts: connect 5 s, call 10 s. The exact URL shape must be checked against NBU documentation during step 4. If it differs, adapt `NbuApi` and record a deviation.

```kotlin
enum class NetworkPolicy { NONE, FAST /* the whole network part under withTimeoutOrNull(2_000); timeout = Failed */, FULL }
enum class Fallback {
    NEVER,           // no earlier-day rate at all
    IF_NO_RATE,      // only when NBU answered NoRateForDate → final earlier-day rate
    ALSO_ON_FAILURE, // additionally, when NBU could not be reached → provisional earlier-day rate from the cache
}
sealed interface RateLookup {
    data class Found(val date: LocalDate, val rateX10000: Long, val provisional: Boolean) : RateLookup
    data object None : RateLookup
}
class RateResolver(private val dao: ExchangeRateDao, private val source: RateSource, private val clock: Clock) {
    /** 0) date > today (clock.zone): only steps 1 and 3-Rate apply; NoRateForDate, Failed or NONE → None
     *     (no walk-back, no fallback, whatever `fallback` says)
     *  1) exact date in cache → Found(date, final)
     *  2) if network == NONE → go to 4 (counts as "not reached")
     *  3) source.fetch(date):
     *     Rate          → cache it → Found(date, final)
     *     NoRateForDate → if fallback == NEVER → None. Otherwise walk back d = date−1 … date−7:
     *                     cached d → Found(d, final); else fetch(d): Rate → cache → Found(d, final);
     *                     NoRateForDate → next d; Failed → go to 4. Nothing within 7 days → go to 4.
     *     Failed        → go to 4
     *  4) "not reached": if fallback == ALSO_ON_FAILURE and a cached rate with rate_date < date exists
     *     → Found(that date, provisional = true); else None */
    suspend fun resolve(date: LocalDate, network: NetworkPolicy, fallback: Fallback): RateLookup
}

class RateRepository(/* resolver, dao, txDao, clock, workManager */) {
    suspend fun latestCached(): RateLookup.Found?
    /** Fetch today's and tomorrow's rate (FULL, Fallback.NEVER; their absence is not a failure).
     *  Then, for every EXPENSE/INCOME row with rate_x10000 IS NULL OR rate_provisional = 1, independently
     *  (an exception on one row is caught, logged and counts as unresolved; it never stops the other rows):
     *    resolve(local date of occurred_at, FULL, Fallback.IF_NO_RATE);
     *    Found → one conditional UPDATE of only rate_x10000, rate_date, both snapshots and rate_provisional = 0,
     *      with snapshots computed from the amount read just before, guarded by
     *      WHERE id = :id AND type IN ('EXPENSE','INCOME') AND occurred_at = :occurredAt
     *        AND amount_minor = :amount AND currency = :currency
     *        AND (rate_x10000 IS NULL OR rate_provisional = 1).
     *      0 rows updated → re-read and retry, at most 3 attempts; still 0 → unresolved.
     *    None → row unchanged, unresolved. No earlier-day rate is ever written because NBU failed.
     *    Exception: a row whose payment date is after today and gets None is skipped, not unresolved;
     *    the daily sync picks it up once its date has come.
     *  Returns failure if at least one row is unresolved (the worker then returns Result.retry()). */
    suspend fun syncPending(): Result<Unit>
    fun enqueueSyncNow()                   // unique one-time work "rate-sync-now", KEEP, NetworkType.CONNECTED
    fun schedulePeriodic()                 // unique periodic work "rate-sync-daily", 24 h, KEEP, NetworkType.CONNECTED
}

class RateSyncWorker : CoroutineWorker   // calls RateRepository.syncPending(); Result.retry() on failure
```

`RateSyncWorker` gets its dependencies from `(applicationContext as PaySpyApp).container`. No custom `WorkerFactory`.

### 5.3 Repositories (package `sk.payspy.data.repo` / `prefs`)

```kotlin
data class TxFilter(val month: YearMonth, val categoryId: Long? = null, val cardId: Long? = null)

class TransactionRepository {
    fun observe(filter: TxFilter): Flow<List<TransactionWithRefs>>   // occurred_at DESC, id DESC; card filter matches card_id OR transfer_card_id
    fun observeById(id: Long): Flow<TransactionWithRefs?>
    suspend fun addManual(input: TxInput): Long                     // source = MANUAL
    suspend fun update(id: Long, input: TxInput)                    // also completes UNRECOGNIZED rows (F1-07); a stored ADJUSTMENT → IllegalArgumentException
    suspend fun delete(id: Long)                                    // works for every type, ADJUSTMENT included
}
data class TxInput(
    val type: TxType,                // EXPENSE, INCOME or TRANSFER (UNRECOGNIZED and ADJUSTMENT cannot be created here)
    val date: LocalDate,
    val amountMinor: Long, val currency: Currency,
    val cardId: Long?, val transferCardId: Long? = null, val transferAmountMinor: Long? = null,
    val categoryId: Long?,           // null for EXPENSE → CategoryMatcher on merchant, else the default category
    val merchant: String?, val note: String?,
)
// TransactionWithRefs = entity + card name/currency + transfer card name + category name (Room @Relation or JOIN POJO)

class CardRepository {
    fun observeWithBalances(): Flow<List<CardBalance>>               // CardBalance(card, balanceMinor, rowsWithoutRate,
                                                                     //   provisionalRows, lastCorrectionAt: Long?)  ← last two: design 1.4
    fun observeTotalFreeMoney(): Flow<FreeMoney>                     // in current base; FreeMoney(totalMinor, base, approximate: Boolean)
    suspend fun add(name: String, bank: String, currency: Currency, initialBalanceMinor: Long): Long
    suspend fun update(id: Long, name: String, bank: String, initialBalanceMinor: Long)   // currency is immutable
    /** Design 1.4, 6.9. realBalanceMinor is in the card's own currency, any sign. */
    suspend fun correctBalance(cardId: Long, realBalanceMinor: Long): CorrectionResult
}
sealed interface CorrectionResult {
    data class Saved(val id: Long, val adjustmentMinor: Long, val currency: Currency) : CorrectionResult
    data object NoDifference : CorrectionResult                                   // D19, nothing written
    data class RatesPending(val rowsWithoutRate: Int, val provisionalRows: Int) : CorrectionResult   // D18, nothing written
}

class CategoryRepository { observe(kind?), add(name, kind), rename(id, name), delete(id) /* rules of 4.3 */ }
class RuleRepository     { observe(), add(pattern, categoryId) /* stores merchantKey(pattern) */, update(...), delete(id) }

class ReportRepository { fun observeMonth(month: YearMonth): Flow<MonthReport> }   // combines base-currency flow + DB flows + clock

class SettingsRepository(dataStore) {
    val baseCurrency: Flow<Currency>
    suspend fun setBaseCurrency(c: Currency)
}
```

### 5.4 Capture (package `sk.payspy.capture`)

```kotlin
object AllowedPackages {
    const val GOOGLE_WALLET = "com.google.android.apps.walletnfcrel"
    val ALL: Set<String> = setOf(GOOGLE_WALLET) + BuildTypePackages.EXTRA
}
// src/debug:   object BuildTypePackages { val EXTRA = setOf("com.android.shell") }
// src/release: object BuildTypePackages { val EXTRA = emptySet<String>() }

sealed interface CaptureOutcome {
    data class Saved(val id: Long, val type: TxType) : CaptureOutcome
    data object IgnoredPackage : CaptureOutcome
    data object Duplicate : CaptureOutcome
    data object Redelivery : CaptureOutcome
}
class CaptureService(db, clock, rateResolver, rateRepository, ruleDao, cardDao, txDao) {
    suspend fun onNotification(pkg: String, title: String?, text: String?, postTime: Long): CaptureOutcome
}

class PaySpyListener : NotificationListenerService()
```

### 5.5 Android system interfaces

| Interface | Use | Basis |
|---|---|---|
| `NotificationListenerService` | `PaySpyListener`, bound by the system even when the app is closed or never opened since boot | S1.4, F1-03 |
| `Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS` | button in Settings | S5.1 |
| `NotificationManagerCompat.getEnabledListenerPackages(ctx)` | access status, re-checked in `ON_RESUME` | S5.1 |
| `PowerManager.isIgnoringBatteryOptimizations` + `Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS` | battery hint and status (no extra permission) | SPEC §4 Permissions |
| WorkManager | `RateSyncWorker` | F3-05, F3-07 |
| Debug only: `adb shell cmd notification post -S bigtext -t '<title>' <tag> '<text>'` | simulates a notification from `com.android.shell` | AC §8 |

**Manifest:**
- Permissions: only `android.permission.INTERNET`.
- `<application android:name=".PaySpyApp" android:allowBackup="false" android:fullBackupContent="@xml/backup_rules" android:dataExtractionRules="@xml/data_extraction_rules" …>`. Both XML files exclude everything (domains `root`, `file`, `database`, `sharedpref`) for cloud backup and device transfer. *SPEC §4 Data, "žiadny cloud".*
- `MainActivity`: exported (launcher only).
- `PaySpyListener`: `android:exported="true"`, `android:permission="android.permission.BIND_NOTIFICATION_LISTENER_SERVICE"`, intent filter `android.service.notification.NotificationListenerService`.
- No `ContentProvider`, receiver or other exported component (the WorkManager/startup ones from libraries are fine).

---

## 6. Key logic

### 6.1 Rounding and conversion  *(AC §2, F3-02, F6-06)*

- `divHalfUp(n, d)` = `BigDecimal(n).divide(BigDecimal(d), 0, RoundingMode.HALF_UP).longValueExact()`. All products go through `BigDecimal`/`Math.multiplyExact`; no silent overflow.
- UAH→EUR: `divHalfUp(uah × 10000, rate)`. EUR→UAH: `divHalfUp(eur × rate, 10000)`.
- Each transaction is rounded on its own when it is saved. Sums are sums of the stored integers.

Reference values (they must appear in tests):

| Input | Rate | Result |
|---|---|---|
| 100000 kop (1 000,00 UAH) | 500000 | 2000 c (20,00 €) |
| 33333 kop | 500000 | 667 c |
| 10000 kop | 485000 | 206 c |
| 1 kop | 500000 | 0 c |
| 100000 kop | 510000 | 1961 c |
| 1240 c (12,40 €) | 500000 | 62000 kop (620,00 UAH) |
| 200000 kop | 500000 | 4000 c |

### 6.2 Rate rules  *(S2.5, SPEC §4, F3-01…F3-09)*

The **payment date** is `LocalDate` of `occurred_at` in `clock.zone`. Today's date is never used for conversion (F3-04).

"Base snapshot needed" ⇔ the transaction currency ≠ current base currency.

| Situation | Call |
|---|---|
| Manual add/update, base snapshot needed, no stored rate | `resolve(date, FAST, Fallback.ALSO_ON_FAILURE)`; `Found.provisional` is stored in `rate_provisional` |
| Manual add/update, base snapshot not needed (e.g. EUR with base EUR), no stored rate | `resolve(date, NONE, Fallback.NEVER)`. **No network.** (D2, F3-03) |
| Capture from notification | `resolve(date, NONE, Fallback.NEVER)` (cache only, keeps capture fast and deterministic) |
| `syncPending()` (worker) | `resolve(date, FULL, Fallback.IF_NO_RATE)` for every EXPENSE/INCOME row with `rate_x10000 IS NULL` or `rate_provisional = 1` (5.2) |
| Row already has `rate_x10000` (final or provisional) | **no resolve** in add/update/capture; recompute snapshots from the stored rate, keep `rate_provisional` |

After any save or capture that leaves `rate_x10000 == null` or `rate_provisional = true` on an EXPENSE/INCOME row, call `rateRepository.enqueueSyncNow()`.

**Failure is never turned into a rate by sync.** If NBU cannot be reached, sync leaves the row as it is ("bez kurzu", or its provisional rate) and the worker retries. An earlier day's rate becomes final only when NBU itself answered that a **past or current** payment day has no rate (D6). A future payment date gets only its own exact rate (5.2 step 0).

`PaySpyApp.onCreate` calls `schedulePeriodic()`. The Settings button "Stiahnuť kurzy" calls `enqueueSyncNow()`.

**Immutability** (F3-05, D7): once a **final** rate is stored (`rate_x10000` non-NULL and `rate_provisional = false`), nothing changes it: not sync, not a date edit, not a base-currency switch. A **provisional** rate is changed only by `syncPending()`, which replaces it with a final rate as described in 5.2; nothing else changes it. An amount or currency edit recomputes **both** snapshots from the stored rate. A base-currency switch changes only which snapshot column is read (F3-08, works offline).

### 6.3 Notification parser (provisional until E1)  *(S1.1, S1.2, F1-02, F1-06)*

Inputs: `title` (expected to be the merchant) and `text` (expected to contain the amount, e.g. `12,40 € · Visa •••• 0000`). The real Google Wallet formats are not known yet (D4). Implement this provisional algorithm. Keep the regexes in one place with comments, so stage E1 can adjust them without touching other code.

1. Wrap everything in `try { … } catch (e: Exception) { Unrecognized }`.
2. If `text` is null/blank → `Unrecognized`.
3. Find the **first** amount-with-currency match in `text`, in either order:
   - currency token: `€`, `EUR`, `₴`, `UAH`, `грн` or `грн.` (case-insensitive for letters). Any other token (e.g. `XYZ`, `USD`) does not match.
   - number: `\d{1,3}(?:[   ]\d{3})+(?:[.,]\d{1,2})?` or `\d+(?:[.,]\d{3})*(?:[.,]\d{1,2})?`. Prefix form `TOKEN\s?NUMBER`, suffix form `NUMBER[\s\u00A0\u202F]?TOKEN`: between the number and a following token there may be one space, NBSP (U+00A0) or narrow NBSP (U+202F), because Android formats amounts as `12,40 €` with a non-breaking space (design 1.5). Kotlin's `\s` matches neither U+00A0 nor U+202F, so both are listed explicitly. Token boundaries: a letter token must not be part of a longer word.
4. Normalise the number: remove spaces/NBSP/NNBSP; if both `.` and `,` appear, the **last** one is the decimal separator and the others are grouping; if only one kind appears and the last occurrence is followed by exactly 1–2 digits, it is the decimal separator, otherwise it is grouping. Convert with `BigDecimal(...).setScale(2)` (exact; throws on >2 decimals → caught → `Unrecognized`) → minor units.
5. Merchant = `title?.trim()`. If it is blank → `Unrecognized`.
6. Return `Parsed(amountMinor, currency, merchant)`.

Required behaviour (F1-06): empty text, text without a number, a number without a currency, and `12,40 XYZ` → `Unrecognized`, with no exception and no amount.

### 6.4 Capture pipeline  *(S1.1–S1.4, S2.3, F1, F9)*

`PaySpyListener`:
- `onNotificationPosted(sbn)`: return immediately if `sbn.packageName !in AllowedPackages.ALL` (F1-04) or the notification has `FLAG_GROUP_SUMMARY`. Read `title = extras.getCharSequence(EXTRA_TITLE)?.toString()`, `text = (extras.getCharSequence(EXTRA_BIG_TEXT) ?: extras.getCharSequence(EXTRA_TEXT))?.toString()`. Launch `container.captureService.onNotification(pkg, title, text, sbn.postTime)` on `container.appScope` (`CoroutineScope(SupervisorJob() + Dispatchers.IO)`, owned by the Application, so it is not cancelled when the service unbinds). Log failures with `Log.e` and never crash.
- `onListenerConnected()`: iterate `activeNotifications` and handle the allowed ones the same way. This catches payments posted while the listener was not bound (e.g. right after a reboot, F1-03). The re-delivery check makes this idempotent.

`CaptureService.onNotification`. The whole body runs under a process-wide `Mutex`, and steps 2–8 run inside `db.withTransaction { }`, so two notifications that arrive together cannot both pass the dedup check:

1. `pkg !in AllowedPackages.ALL` → `IgnoredPackage` (no row).
2. **Re-delivery:** a NOTIFICATION row exists with `received_at == postTime AND raw_title IS title AND raw_text IS text` → `Redelivery`. (Use `IS` for NULL-safe comparison.)
3. `parse(title, text)`.
4. `Unrecognized` → insert `type = UNRECOGNIZED, source = NOTIFICATION, occurred_at = received_at = postTime, created_at = clock.millis(), raw_title, raw_text` and nothing else → `Saved`. (D9, F1-05)
5. **Dedup** (section 6.5): on a match → `Duplicate` (nothing is written).
6. **Category:** `CategoryMatcher.match(merchantKey, rules)` ?: default EXPENSE category ("Nezaradené"). (S2.3, F1-01)
7. **Card:** cards with `currency == parsed.currency`. If there is exactly one → its id, else NULL. (D8)
8. **Rate:** `resolve(localDate(postTime), NONE, false)` → snapshots. Insert `type = EXPENSE, source = NOTIFICATION, occurred_at = received_at = postTime, created_at = clock.millis()`, merchant, merchant_key, raw fields → `Saved`.
9. After the transaction: if the saved EXPENSE has no rate → `enqueueSyncNow()`.

Nothing in the pipeline uses the network, so the 5 s limit from receipt to storage (F1-01) is met by design.

### 6.5 Duplicate rule  *(S1.3, F9-01…F9-10)*

A parsed notification is a duplicate if a stored row satisfies:

```sql
source = 'NOTIFICATION' AND currency = :currency AND amount_minor = :amountMinor
AND merchant_key = :merchantKey AND ABS(received_at - :postTime) <= 120000
```

- 120 s is **inclusive** (F9-02).
- Only **stored** rows are compared, so a dropped duplicate is not a reference point (F9-07: t, t+100, t+200 → rows at t and t+200).
- The check is a DB query, so it survives a process kill (F9-08).
- MANUAL rows have `received_at = NULL` and never match; a manual add is never checked against notifications (F9-09).
- A duplicate writes nothing, so balances and the report are untouched (F9-10).
- A completed (formerly UNRECOGNIZED) row keeps `source = NOTIFICATION` and `received_at`, so it takes part in dedup from then on.

### 6.6 Manual add, edit, delete, completing unrecognised rows  *(S2.1, S2.2, F1-07, F3-05)*

`addManual(input)`: validate (4.5) → if EXPENSE and `categoryId == null` → matcher on `merchantKey(merchant)` ?: default EXPENSE; if INCOME and null → default INCOME → rates per 6.2 → insert with `source = MANUAL, received_at = null, created_at = clock.millis()`. No dedup check.

`update(id, input)` keeps: `id, source, received_at, created_at, raw_title, raw_text`. Then:
- If the stored `rate_x10000` is non-NULL → snapshots from the stored rate (D7). Otherwise resolve per 6.2.
- `occurred_at`: if the date did not change, keep the original time; if it changed → the new date at 12:00 local.
- **Completing an UNRECOGNIZED row** (F1-07): the stored type is UNRECOGNIZED and `input.type` is EXPENSE or INCOME. The type becomes the input type; amount, currency, merchant, card and category are set (the category comes from the matcher if not chosen); `raw_text` stays unchanged; the "Nerozpoznané" mark disappears.
- TRANSFER rows: snapshots and rate are NULL.

`delete(id)`: hard delete, after a confirmation dialog in the UI.

### 6.7 Card balances and free money  *(S3.2, S3.3, F9-10)*

Every card balance is in the **card's own currency** (D16). For each card, one DAO query (or a few) produces `CardFlows`. The query **joins the `card` table** and reads `card.currency` itself; the currency is never a caller-supplied parameter:
- income/expense: `SUM(CASE card.currency WHEN 'EUR' THEN amount_eur_minor ELSE amount_uah_minor END)` over rows with `card_id = card.id` (NULL snapshots are skipped by `SUM`; `COALESCE(…, 0)`); `rowsWithoutRate` counts those NULLs; `convertedRows` counts the counted rows whose `currency ≠ card.currency`;
- transfer out: `SUM(amount_minor)` where `type = 'TRANSFER' AND card_id = card.id`;
- transfer in: `SUM(transfer_amount_minor)` where `type = 'TRANSFER' AND transfer_card_id = card.id`;
- adjustment *(design 1.4)*: `SUM(amount_minor)` where `type = 'ADJUSTMENT' AND card_id = card.id` (signed, already in the card's currency, no snapshot);
- provisional rows *(design 1.4)*: count of `type IN ('INCOME','EXPENSE') AND card_id = card.id AND rate_provisional = 1`;
- last correction *(design 1.4)*: `MAX(occurred_at)` where `type = 'ADJUSTMENT' AND card_id = card.id` (NULL = never corrected).

**Balance formula:**

```
balance = initial + income − expenses − transfer out + transfer in + adjustments
```

`balance = BalanceCalculator.balance(initial, flows)`. Income and expenses count only `type IN ('INCOME','EXPENSE')`; ADJUSTMENT rows never enter `rowsWithoutRate`, `convertedRows` or `provisionalRows`, and never make a balance "~". If `rowsWithoutRate > 0`, the card shows "vrátane záznamov bez kurzu" (D13). If `convertedRows > 0`, the balance is shown with "~" (D15).

**Free money** = Σ balances in the base currency. A card in the other currency is converted with `latestCached()` (D12) via `MoneyMath`; a negative balance is converted as is (5.1: f(−x) = −f(x)). If there is no cached rate, those cards are left out and `approximate = true` ("bez kurzu"). `approximate` is also true if any card was converted, or any card has `rowsWithoutRate > 0` or `convertedRows > 0`. When `approximate`, the total is shown with "~".

Free money is a sum of card balances, so it includes adjustments with no extra rule (D17).

UNRECOGNIZED rows and rows with `card_id = NULL` do not affect any card.

### 6.8 Monthly report  *(S4.1–S4.4, F6-01…F6-10)*

Month range: `[month.atDay(1) 00:00, month.plusMonths(1).atDay(1) 00:00)` in `clock.zone`, as epoch millis; filter on `occurred_at`. `col` = `amount_eur_minor` if base is EUR, else `amount_uah_minor`.

- Income = `COALESCE(SUM(col),0)` over `type = 'INCOME'`; Expenses = the same over `type = 'EXPENSE'`. TRANSFER, UNRECOGNIZED and ADJUSTMENT are never counted (F6-01, D17); this holds for income, expenses, balance, category slices, the average and `excludedWithoutRate`. `excludedWithoutRate` = count of INCOME/EXPENSE rows in the month with `col IS NULL`. If it is > 0, the screen shows "N záznamov bez kurzu nie je započítaných". `approximate` = at least one counted INCOME/EXPENSE row in the month has `currency ≠ base`; then income, expenses, balance and the category amounts that include such a row are shown with "~" (D15).
- Balance = Income − Expenses. `sign` = POSITIVE (> 0), NEGATIVE (< 0), ZERO. UI: POSITIVE → green `#2E7D32` with "+"; NEGATIVE → red `#C62828` with "−"; ZERO → `MaterialTheme.colorScheme.onSurface`, no sign (F6-01…F6-03).
- Category slices: `SUM(col)` per `category_id` for EXPENSE rows; only sums > 0; sorted by amount desc, then name asc. `percent = divHalfUp(amount × 100, expenses)` (120,00/186,00 → 65, F6-10). Largest = first slice; if there is none, show "—".
  *Known gap (MVP, step 11):* `CategorySlice` has no per-slice approximate flag, so when `approximate` is true the screen marks every category amount with "~", including sums made only of base-currency rows.
- Average daily expense = `divHalfUp(expenses, days)`, where `days = daysForAverage(month, today)`: a past month → its length; the current month → `today.dayOfMonth` (inclusive); a future month → 0. If `days == 0` → 0. Never NaN, never division by zero (F6-04, F6-09).
  The average is derived from expenses, so it is shown with "~" whenever `approximate` is true (D15).
- Tapping a slice or a category row navigates to Transactions with `TxFilter(month, categoryId)` (S4.3).

### 6.9 Balance correction  *(design 1.4, D17–D19, F10)*

`CardRepository.correctBalance(cardId, realBalanceMinor)`. Everything from step 1 to the insert runs inside one `db.withTransaction { }`, so a notification captured at the same moment cannot fall between reading the balance and writing the adjustment:

1. Read the card (unknown id → `IllegalArgumentException`). Its `currency` is the adjustment currency; the caller never passes a currency.
2. Read the card flows with the same DAO query as 6.7 (`suspend` variant) and compute `calculated = BalanceCalculator.balance(initial, flows)`.
3. If `rowsWithoutRate > 0` or `provisionalRows > 0` → return `RatesPending(rowsWithoutRate, provisionalRows)`; nothing is written (D18).
4. `adjustment = Math.subtractExact(realBalanceMinor, calculated)`. If it is 0 → return `NoDifference`; nothing is written (D19).
5. Insert `type = ADJUSTMENT, source = MANUAL, card_id = cardId, currency = card.currency, amount_minor = adjustment, occurred_at = created_at = clock.millis()`; every other column NULL (`rate_provisional = false`) per the 4.5 validation row. No rate is resolved, no sync is enqueued, no dedup check.
6. Return `Saved(id, adjustment, card.currency)`.

After `Saved`, the card balance equals `realBalanceMinor` exactly. Rows added, edited or deleted later change the balance as usual; the adjustment is a fixed amount and is never recomputed.

**Other code paths:**
- `TransactionRepository.addManual` and `update` reject `type = ADJUSTMENT` in the input, and `update` rejects a stored ADJUSTMENT row (`IllegalArgumentException`). `delete` removes it like any row; the balance and the last-correction date then follow from the remaining rows.
- `RateRepository.syncPending`, `CaptureService` dedup and re-delivery, and the 6.8 report never select ADJUSTMENT rows (they filter on type or on `source = 'NOTIFICATION'`).
- `observe(TxFilter)`: ADJUSTMENT rows appear in the list for their month and with the card filter; with a category filter they never match (`category_id` is NULL).

---

## 7. UI (Compose, Material 3, Slovak strings)

Navigation: `Scaffold` with a bottom bar of 4 destinations: **Prehľad** (report, start), **Transakcie**, **Karty**, **Nastavenia**. Extra routes: `editor/{id?}?type=…`, `cardEditor/{id?}`, `categories`, `rules`, `transactions?month=&categoryId=&cardId=`. A FAB "+" on Transakcie opens the editor.

Shared components: `MonthSwitcher` ("‹ september 2026 ›", Slovak month names in the nominative case, from strings), `MoneyText` (uses `MoneyFormatter`; parameter `approximate: Boolean` prefixes "~" per 4.5 / D15), `Badge` (small chips "Nerozpoznané", "bez kurzu", "vyber kartu", "Korekcia zostatku"), `PieChart` (`Canvas`, `drawArc` per slice, a fixed palette of 8 colours that repeats, an empty state circle in `outlineVariant` when there are no expenses).

| Screen | Content | Basis |
|---|---|---|
| **Prehľad** | MonthSwitcher; three KPI rows: Príjmy, Výdavky, Bilancia (coloured as in 6.8); "Priemerný denný výdavok"; "Najväčšia kategória: <name> (<p> %)"; pie chart; category list (name, amount, %), each row clickable; "bez kurzu" note if needed. | S4.1–S4.4, F6 |
| **Transakcie** | MonthSwitcher; filter chips for category and card (dropdowns, "Všetky" option); list rows: date, merchant or category or "Prevod: A → B", base-currency amount (expense as −, income as +, transfer neutral), original amount in small text when its currency ≠ base, badges. ADJUSTMENT rows: "Korekcia zostatku: <card>", the signed amount in the card's currency (no "~", no base amount), badge "Korekcia zostatku". Tap → editor. Empty state text. | S2.4, F1-05, F3-07, F3-08, D17 |
| **Editor** | Type segmented control (Výdavok / Príjem / Prevod); amount (`AmountInput`, decimal keyboard); currency (EUR/UAH); date (Material3 DatePicker); card (dropdown); for Prevod: target card and, if the currencies differ, "Prijatá suma"; category (dropdown filtered by kind; optional for Výdavok = auto); merchant; note. For UNRECOGNIZED rows: a read-only "Pôvodný text notifikácie" box showing `raw_title` + `raw_text`. Shows the stored rate and rate date read-only ("Kurz NBU 50,0000 zo dňa 20. 9. 2026") or "bez kurzu". Buttons Uložiť / Vymazať (with confirmation). Validation errors are shown inline. An ADJUSTMENT row opens read-only (card, signed amount, date and time) with only Vymazať. | S2.1, S2.2, F1-07, F3-05, D17 |
| **Karty** | Header card "Voľné peniaze" (free money in base, "~" prefix when approximate); list of cards: name, bank, balance in the card's own currency ("~" when `convertedRows > 0`), note "vrátane záznamov bez kurzu"; "Posledná korekcia: 23. 11. 2026" when `lastCorrectionAt != null` (date in `clock.zone`); action "Opraviť zostatok" per card; tap → card editor; FAB → add. Empty state: "Pridaj prvú kartu". | S3, D17 |
| **Balance correction dialog** (design 1.4) | Card name; "Vypočítaný zostatok" (the current balance); field "Skutočný zostatok z banky" in the card's currency (`AmountInput.parseSigned`, decimal keyboard with minus); live preview "Rozdiel: −10,00 €"; buttons Uložiť / Zrušiť. Result: `Saved` → close, snackbar "Zostatok opravený o −10,00 €"; `NoDifference` → "Zostatok sedí", nothing saved; `RatesPending` → "Najprv treba doplniť kurzy (N záznamov bez kurzu / s dočasným kurzom)", nothing saved. Invalid input → inline error, Uložiť disabled. | D17–D19, F10 |
| **Card editor** | name, bank, currency (only when creating), initial balance. | S3.1 |
| **Nastavenia** | (1) Notification access: status "Povolený ✓ / Nepovolený", button "Otvoriť nastavenia", plus a short guide that includes: *on Android 13+ for an APK installed outside Google Play, first open App info › ⋮ › "Povoliť obmedzené nastavenia"*. (2) Battery: status and button. (3) Základná mena: EUR / UAH segmented control. (4) Button "Stiahnuť kurzy" plus the date of the latest cached rate. (5) Links to Kategórie and Pravidlá. | S5.1–S5.3 |
| **Kategórie** | Two sections (Výdavky / Príjmy); add, rename; delete for non-default (confirmation says that transactions move to the default category). | S5.3 |
| **Pravidlá** | List "pattern → category"; add/edit (text field + EXPENSE category dropdown), delete. | S5.3 |

ViewModels expose `StateFlow<UiState>` built with `stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)`. The current month in the ViewModels comes from the injected `Clock`.

---

## 8. Acceptance criteria

The source of truth is `docs/design/ACCEPTANCE_CRITERIA.md` (Slovak). The English summary below is binding for the implementation; **F3-03 is amended** per decision D2. "Auto" = an automated test in `app/src/test`. "Manual" = an on-phone check listed in `docs/MANUAL_ACCEPTANCE.md`.

### F1 – Capture

| ID | Given / When | Then | Verified by |
|---|---|---|---|
| F1-01 | App closed and screen locked; card "Tatra" (EUR) exists. Real Google Wallet payment. | Exactly 1 new row: EXPENSE, source NOTIFICATION; amount, currency and merchant as in the notification; has a category (may be "Nezaradené"); `created_at − received_at ≤ 5000 ms`. | Auto `CaptureServiceTest` (fields, card, category; fixed clock 1 s after postTime) + Manual M-01 |
| F1-02 | ≥ 20 real samples per bank (Tatra, monobank, Sense) with the expected amount/currency/merchant. | Parser 100 % correct; merchant exact to the character, amount exact to the cent. | Auto `NotificationParserFixturesTest` over all fixtures. **Open until E1** (fixtures are synthetic now). |
| F1-03 | Listener access granted; phone rebooted; PaySpy not opened. Pay or simulate. | Row saved with the correct amount, currency and merchant. | Manual M-03 |
| F1-04 | Notification from another app (e.g. Messenger "zaplatil som 15 EUR"); wait 30 s. | Row count unchanged; no row at all, not even "Nerozpoznané". | Auto `CaptureServiceTest` (pkg `com.facebook.orca`) |
| F1-05 | Wallet notification the parser cannot handle: text "Platba bola spracovaná". | 1 UNRECOGNIZED row; `raw_text` equals the notification text char for char (diacritics, spaces); marked "Nerozpoznané" in the list; no crash; the next valid notification is processed correctly. | Auto `CaptureServiceTest` + Manual M-05 (adb) |
| F1-06 | Parser inputs: (a) empty, (b) no number, (c) number without currency, (d) `12,40 XYZ`. | All → Unrecognized; no exception; no amount. | Auto `NotificationParserTest` |
| F1-07 | The UNRECOGNIZED row from F1-05. Fill in 12,40, EUR, "Tesco", a card; save. | Type EXPENSE with these values; `raw_text` unchanged; no longer "Nerozpoznané". | Auto `TransactionRepositoryTest` |

### F3 – Currencies and NBU rates
Mock rates unless stated: base EUR; D = 2026-09-20 → 50.0000; D+1 = 2026-09-21 → 51.0000. EUR = UAH ÷ rate.

| ID | Given / When | Then | Verified by |
|---|---|---|---|
| F3-01 | Add expense 1 000,00 UAH dated D. | Base 20,00 €; original 1 000,00 UAH; rate 50.0000; rate_date D. | Auto `TransactionRepositoryTest` |
| F3-02 | (a) 333,33 UAH @50, (b) 100,00 UAH @48.5, (c) 0,01 UAH @50. | (a) 6,67 €; (b) 2,06 €; (c) 0,00 €. | Auto `MoneyMathTest` + repo test |
| F3-03 **(amended)** | Base EUR. Add expense 12,40 EUR. | Base 12,40 €. **No `RateSource.fetch` call while adding.** If the exact-date rate is cached, `rate_x10000` = that rate and the UAH snapshot is filled; otherwise both are NULL and a sync is enqueued. (Original wording "rate 1,0000" superseded by D2.) | Auto `TransactionRepositoryTest` (fake source counts calls) |
| F3-04 | 1 000,00 UAH on D and 1 000,00 UAH on D+1. | 20,00 € @50.0000 and 19,61 € @51.0000; today's date not used. | Auto |
| F3-05 | After F3-04, today's rate 60.0000 is added; run sync; open both; change the first to 2 000,00 UAH. | After sync: 20,00 €/50.0000 and 19,61 €/51.0000 unchanged. After edit: 40,00 €, rate still 50.0000. | Auto |
| F3-06 | Cache has D+1 (51), not D+2. (a) The source answers `NoRateForDate` for D+2. Add 1 000,00 UAH on D+2. (b) The source is offline (`Failed`). Add 1 000,00 UAH on D+2 by hand. | (a) 19,61 €; rate 51.0000; rate_date D+1; `rate_provisional = false`; a later sync does not change it. (b) 19,61 € shown as "~"; rate 51.0000; rate_date D+1; `rate_provisional = true`; a sync is enqueued. | Auto `RateResolverTest` / `TransactionRepositoryTest` |
| F3-07 **(amended)** | (a) Empty rate table, no network. Add 1 000,00 UAH on D. Run sync while NBU still fails. Then NBU answers 50.0000 for D; run sync. (b) Cache has D−1 (48.0000), NBU fails. Add 1 000,00 UAH on D by hand → provisional rate from D−1. Then NBU answers 50.0000 for D; run sync. | (a) Before: saved with original 1 000,00 UAH, marked "bez kurzu", no crash. After the failing sync: still NULL rate and "bez kurzu"; no other day's rate written; sync reports failure (worker retries). After the successful sync: mark gone; 20,00 €, shown as "~"; rate 50.0000; rate_date D; `rate_provisional = false`. (b) After the successful sync: the provisional 48.0000 / D−1 is replaced by 50.0000 / D, `rate_provisional = false`, 20,00 €; other columns (amount, category, note) unchanged. | Auto `RateSyncTest` / `TransactionRepositoryTest` |
| F3-08 | Offline. Rows 1 000,00 UAH and 12,40 EUR on D (rate 50 cached). Switch base to UAH. | Shows 1 000,00 UAH and 620,00 UAH; stored amounts and rates unchanged; works offline. | Auto (repo + report in UAH) |
| F3-09 | Real NBU API, UAH expenses on 3 different days (weekday, Saturday, Sunday). Compare with the browser `bank.gov.ua/NBUStatService/v1/statdirectory/exchange?valcode=EUR&date=YYYYMMDD&json`. | Stored rate = `rate` of that day to 4 decimals, or the date of the older rate used is shown. | Auto `NbuRateSourceTest` (JSON parsing of a recorded response) + Manual M-09 |

### F6 – Overview
Test set **T6** (all EUR): Income 1.9.2026 300,00 Štipendium; Income 15.9. 150,50 Brigáda; Expense 3.9. 12,40 Potraviny; Expense 5.9. 8,60 Potraviny; Expense 10.9. 45,00 Doprava; Expense 12.9. 120,00 Bývanie a účty; Transfer 8.9. 200,00 Tatra → monobank; Income 28.8. 1 000,00; Expense 2.10. 50,00.

| ID | Given / When | Then | Verified by |
|---|---|---|---|
| F6-01 | T6, September 2026. | Income 450,50; expenses 186,00; balance +264,50 green; the transfer and the Aug/Oct rows are not counted. | Auto `ReportRepositoryTest` |
| F6-02 | T6 + expense 500,00 on 20.9. | Expenses 686,00; balance −235,50 red. | Auto |
| F6-03 | Month with income 100,00 and expense 100,00. | 100,00 / 100,00 / 0,00, neutral colour (`BalanceSign.ZERO`). | Auto |
| F6-04 | Empty month (November 2026). | 0,00 / 0,00 / 0,00; no NaN, no blanks, no crash. | Auto |
| F6-05 | T6 + 1 000,00 UAH on 14.9. stored at 50.0000 (20,00 €); then today's rate changes to 60. | Expenses 206,00 before and after; balance 244,50; stored snapshot used. | Auto |
| F6-06 | (a) 3 × 0,10 €; (b) 1 000 × 0,01 €. | (a) 0,30 exactly; (b) 10,00 exactly; integer cents. | Auto |
| F6-07 | T6. Change 45,00 → 55,00; then delete it. | 196,00 / 254,50; then 141,00 / 309,50; updates without restart (Flow emits). | Auto |
| F6-08 | T6. Switch to August, then back to September. | Aug: 1 000,00 / 0,00 / +1 000,00. Sep: 450,50 / 186,00 / 264,50. | Auto |
| F6-09 | (a) T6 September (past month, 30 days). (b) today = 25.10.2026, October expenses 50,00 (2.10.) and 125,00 (20.10.). | (a) 6,20 €; (b) 7,00 € (175,00 ÷ 25). | Auto `ReportCalculatorTest` + repo |
| F6-10 | T6 September. | Largest category "Bývanie a účty", 65 %. | Auto |

### F9 – Duplicates
Base case: "Tesco", 12,40 EUR, card Tatra, time t. Times are `postTime` values passed directly to `CaptureService`.

| ID | Given / When | Then | Verified by |
|---|---|---|---|
| F9-01 | Empty DB, Tatra balance 100,00. Same notification at t and t+10 s. | 1 row. | Auto `CaptureServiceTest` |
| F9-02 | (a) t and t+120 s; (b) fresh DB, t and t+121 s. | (a) 1 row; (b) 2 rows. | Auto |
| F9-03 | Tesco 12,40 EUR and Tesco 12,41 EUR, 10 s apart. | 2 rows. | Auto |
| F9-04 | Tesco 12,40 EUR and Tesco 12,40 UAH. | 2 rows. | Auto |
| F9-05 | Tesco and Billa, both 12,40 EUR. | 2 rows. | Auto |
| F9-06 | "TESCO " (trailing space) and "Tesco", both 12,40 EUR. | 1 row. | Auto |
| F9-07 | Three identical ones at t, t+100, t+200. | 2 rows (t and t+200). | Auto |
| F9-08 | Notification at t; kill the process; same notification at t+30 s. | 1 row; the check does not rely on memory. | Auto (file-backed DB: close it, reopen it, new `CaptureService`) + Manual M-08 (`adb shell am force-stop`) |
| F9-09 | After F9-01, manually add Tesco 12,40 EUR within 2 min. | Saved (2 rows total). | Auto |
| F9-10 | After F9-01 (initial balance 100,00). | Tatra balance 87,60 (not 75,20); the report is unaffected by the duplicate. | Auto `CardRepositoryTest` |

### F10 – Balance correction *(design 1.4, D17–D19)*
Base case: base EUR; `clock` = 2026-11-23 10:00 Europe/Bratislava; card Tatra (EUR), initial balance 100,00, no rows, so the **calculated balance is 100,00 €**; card monobank (UAH), initial 1 000,00 UAH; cached rate 50.0000.

| ID | Given / When | Then | Verified by |
|---|---|---|---|
| F10-01 | Base case. Correct Tatra with real balance **90,00**. | `Saved` with **adjustment −10,00 €** (`amount_minor = −1000`). Exactly 1 new row: `type = ADJUSTMENT`, `source = MANUAL`, `card_id` = Tatra, `currency = EUR`, `occurred_at = created_at = clock.millis()`; category, merchant, snapshots and rate NULL, `rate_provisional = false`. Tatra balance 90,00 € (100,00 + (−10,00)), no "~". `lastCorrectionAt` = clock; the card shows "Posledná korekcia: 23. 11. 2026". | Auto `CardRepositoryTest` |
| F10-02 | After F10-01. November 2026 report; transaction list for November with no filter, with Tatra filter, with category "Nezaradené". | Report income 0,00, expenses 0,00, balance 0,00, no slices, average 0,00, `excludedWithoutRate = 0`. List: the adjustment appears with no filter and with the Tatra filter, not with the category filter. | Auto `ReportRepositoryTest`, `TransactionRepositoryTest` |
| F10-03 | After F10-01. Free money. | Before the correction 120,00 € (100,00 + 1 000,00 UAH ÷ 50); after it **110,00 €** (90,00 + 20,00), "~" only because monobank was converted. | Auto `CardRepositoryTest` |
| F10-04 | Base case. Real balance 112,35. | Adjustment +12,35 € (`amount_minor = 1235`); balance 112,35 €. | Auto |
| F10-05 | Base case. Real balance "-50,00" typed in the dialog. | `parseSigned` → −5000; adjustment −150,00 €; balance −50,00 €. `parse("-50,00")` still returns null. | Auto `AmountInputTest` + `CardRepositoryTest` |
| F10-06 | Base case. Real balance 100,00. | `NoDifference`; no row written; `lastCorrectionAt` stays NULL (D19). | Auto |
| F10-07 | After F10-01: add expense 5,00 € on Tatra (calculated 85,00), `clock` +1 day, correct with real 80,00. | Second adjustment −5,00 €; balance 80,00 €; sum of adjustments −15,00 €; `lastCorrectionAt` = the second one. | Auto |
| F10-08 | After F10-07, delete the second adjustment; then delete the first. | Balance 85,00 € and `lastCorrectionAt` = the first one's time; then 95,00 € and `lastCorrectionAt` NULL. | Auto |
| F10-09 | (a) Tatra has an expense 1 000,00 UAH with no rate yet. (b) Tatra has an expense 1 000,00 UAH with a provisional rate. Correct Tatra with real 70,00. | (a) `RatesPending(1, 0)`, (b) `RatesPending(0, 1)`; no row written in either case. After sync fills the rate (20,00 €), the same correction gives `Saved` with adjustment −10,00 € (calculated 80,00). | Auto `CardRepositoryTest` |
| F10-10 | Base case. Correct monobank with real 950,50 UAH. | Adjustment −49,50 UAH in UAH (`amount_minor = −4950`, `currency = UAH`); monobank 950,50 UAH with no "~"; free money 100,00 + 19,01 = 119,01 € ("~", converted). | Auto |
| F10-11 | After F10-01: run `syncPending()`; call `update()` on the adjustment; call `addManual` with `type = ADJUSTMENT`. | Sync leaves the row unchanged and is not counted as unresolved; both `update` and `addManual` throw `IllegalArgumentException`; the row is unchanged. | Auto `RateSyncTest`, `TransactionRepositoryTest` |
| F10-12 | Phone: Karty → Tatra → "Opraviť zostatok", type 90,00. | Preview "Rozdiel: −10,00 €"; after Uložiť the balance shows 90,00 € and "Posledná korekcia" shows today. | Manual M-10 + ViewModel test |

---

## 9. Implementation steps (in order)

Each step must end with `./gradlew testDebugUnitTest assembleDebug` passing. Do not start a step before the previous one is green.

**Step 1 – Project scaffold.**
Gradle wrapper, `libs.versions.toml`, root and app build files (section 3.1), `.gitignore` (build/, .gradle/, local.properties, keystore.properties, *.jks, *.keystore), manifest (5.5, without the listener for now), `PaySpyApp`, empty `AppContainer`, `MainActivity` with a Material3 theme and the 4-tab bottom navigation showing placeholder screens, `strings.xml` (Slovak), backup and data-extraction XML that exclude everything, debug/release `BuildTypePackages`. One trivial unit test.
*Done when:* debug APK builds; `assembleRelease` builds (unsigned if there is no keystore).

**Step 2 – Domain money.**
`Currency.kt` enums, `MoneyMath`, `AmountInput`, `MoneyFormatter`, `merchantKey`.
*Tests:* `MoneyMathTest` (all rows of the 6.1 table, F3-02, F6-06 sums of Longs, large values without overflow), `AmountInputTest` ("12,40", "12.40", "1 000,00", "1000", "0,01" valid; "", "-5", "1,234", "abc" invalid), `MoneyFormatterTest` ("12,40 €", "1 000,00 UAH", "+264,50 €", "−235,50 €", "0,00 €", rate "50,0000").

**Step 3 – Database.**
Entities, converters, DAOs, `PaySpyDatabase` (version 1, exportSchema), seed callback (4.3), DAO queries needed by sections 6.4–6.8 (dedup, re-delivery, month sums, category sums, card flows, rows without rate, latest rate before a date).
*Tests (Robolectric, in-memory DB):* seed contents; dedup query with the 120 000 ms boundary; card-flow query; month sums with NULL snapshots excluded. A schema JSON exists in `app/schemas/`.

**Step 4 – Rates.**
`RateSource`, `NbuApi`, `NbuRateSource`, `RateResolver`, `RateRepository` (`latestCached`, `syncPending`, enqueue/schedule), `RateSyncWorker`, `SettingsRepository`; wiring in `AppContainer`; `schedulePeriodic()` in `PaySpyApp`. Check the NBU URL against the official documentation and record the result.
*Tests:* `RateResolverTest` (exact hit, fetch-and-cache, F3-06 a and b, `Fallback.NEVER` / `IF_NO_RATE` / `ALSO_ON_FAILURE`, the 7-day walk-back, a future date (exact rate if published, otherwise None with every fallback and no walk-back), None, NONE policy never calls the source); `NbuRateSourceTest` (parse `[{"r030":978,"txt":"Євро","rate":48.1234,"cc":"EUR","exchangedate":"20.09.2026"}]` → `Rate(481234)`; empty array → `NoRateForDate`; malformed, HTTP error or exception → `Failed`); `RateSyncTest` (Robolectric; calls `syncPending()` directly: fills NULL rows, does not touch rows with a final rate, replaces provisional rates, writes nothing when the source fails, F3-05 step 2, F3-07 a and b, the race guard of 5.2 for concurrent edits of amount, date and type, one failing row does not stop the others, a future-dated row without a rate leaves `syncPending` successful). The schema JSON is regenerated with `rate_provisional` (4.8). No automated test may run `RateSyncWorker` against the real `NbuRateSource`.

**Step 5 – Transactions, cards, categories, rules repositories.**
`TransactionRepository`, `CardRepository`, `CategoryRepository`, `RuleRepository`, `CategoryMatcher`, `BalanceCalculator`; validation (4.5); logic from 6.2, 6.6, 6.7.
*Fix in step-3 code first (design 1.4):* the built `TransactionDao.observeCardFlows(cardId, cardCurrency)` and `cardFlows(cardId, cardCurrency)` take the card currency from the caller, which breaks 6.7. Change both to take only `cardId`, join the `card` table and read `card.currency` in SQL. Adapt the step-3 DAO test to the new signature and add a case where the card's currency decides which snapshot column is summed. No schema change.
*Tests:* `TransactionRepositoryTest` (F3-01, F3-02 via repo, F3-03 amended, F3-04, F3-05, F3-06, F3-07, F3-08, validation errors, category auto-assignment, date-edit keeps the rate), `CategoryMatcherTest` (longest wins, tie → lowest id, no match), `CardRepositoryTest` (income/expense/transfer in and out, cross-currency row uses the snapshot, free money with and without a cached rate), category delete reassigns to the default.

**Step 6 – Notification parser.**
`NotificationParser` per 6.3; synthetic fixtures: `tatra.json`, `monobank.json`, `sense.json`, each with ≥ 5 entries marked `"synthetic": true` covering `12,40 €`, `€12.40`, `1 234,56 €`, `1 000,00 ₴`, `250,00 грн`, `UAH 99.90`, plus 1–2 entries per file with `"expected": null` (unrecognised). Format:
```json
[{"id":"tatra-001","synthetic":true,"title":"Tesco","text":"12,40 € · Visa •••• 0000",
  "expected":{"amountMinor":1240,"currency":"EUR","merchant":"Tesco"}}]
```
*Tests:* `NotificationParserTest` (F1-06 a–d, never throws on random/garbage strings, the separator rules of 6.3), `NotificationParserFixturesTest` (loads all three files from the classpath, asserts 100 % match, prints the counts of real vs. synthetic samples).

**Step 7 – Capture.**
*Fix in already-built code first (design 1.5):*
- **Step-6 parser, NBSP before the currency (6.3).** In `NotificationParser`, the suffix form accepts one space, U+00A0 or U+202F between the number and the token (`[\s\u00A0\u202F]?` instead of `\s?`). Nothing else in the parser changes; the prefix form and the number patterns stay as they are. *Test* in `NotificationParserTest`: `"12,40\u00A0€"` → 1240 EUR, `"12,40\u202F€"` → 1240 EUR, `"1\u00A0234,56\u00A0€"` → 123456 EUR, `"250,00\u00A0грн"` → 25000 UAH; all earlier parser and fixture tests still pass. *Why here:* capture is the first step that feeds real Wallet text to the parser.
- **Step-4 test setup, no real WorkManager in tests.** `PaySpyApp.onCreate` calls `schedulePeriodic()`, which also runs under `TestPaySpyApp` against the real WorkManager. `TestPaySpyApp` must initialise the test WorkManager (`WorkManagerTestInitHelper`) before `super.onCreate()`, so no test enqueues real work. *Test* in `CaptureServiceTest`: a captured EXPENSE without a cached rate enqueues `rate-sync-now` (6.4 step 9); one with a cached exact-date rate does not. *Why here:* this step adds the capture path that enqueues sync, and its test has to observe the enqueue.

`AllowedPackages`, `CaptureService` (6.4, 6.5), `PaySpyListener` + manifest entry, `appScope` in `AppContainer`.
*Tests:* `CaptureServiceTest` (Robolectric, fixed `Clock`, fake `RateSource`): F1-01 fields and `created_at − received_at ≤ 5000`, card auto-pick (one EUR card → picked; two UAH cards → NULL), F1-04, F1-05 (raw text equality and next valid notification processed), re-delivery, F9-01 … F9-08 (F9-08: file-backed DB closed and reopened), F9-10 with `CardRepository`, and F1-07 continued via `TransactionRepository.update`.

**Step 8 – Report.**
`ReportCalculator`, `ReportRepository` (6.8).
*Tests:* `ReportCalculatorTest` (`daysForAverage` for past/current/future, percent rounding, sign), `ReportRepositoryTest` with the T6 fixture builder: F6-01 … F6-10, plus the report in UAH base for F3-08. F6-07 asserts the Flow emits new values after update/delete.

**Step 9 – UI: Transactions list and Editor.**
*Fix in already-built code first (design 1.5):*
- **Step-4 rates, future-date rule of design 1.3 (D6, 5.2 step 0, 6.2).** `RateResolver` takes `clock: Clock` (wired in `AppContainer`). For a date after today in `clock.zone` it only checks the cache for the exact date and, unless the policy is `NONE`, fetches that date: `Rate` → cache it → `Found(final)`; `NoRateForDate`, `Failed` or `NONE` → `None`, with no walk-back and no provisional rate, whatever `fallback` says. `RateRepository.syncPending` skips a future-dated row that gets `None`; it does not count as unresolved. *Tests:* the future-date cases already listed for step 4 that the built code lacks: `RateResolverTest` (future date: exact rate published → `Found` final; `NoRateForDate`, `Failed` and `NONE` with each `Fallback` → `None`, no fetch of an earlier day, no provisional rate even when an earlier rate is cached); `RateSyncTest` (a future-dated row without a rate leaves `syncPending` successful and the row unchanged; after the clock reaches that date and the source has the rate, sync fills it); `TransactionRepositoryTest` (a manual 1 000,00 UAH expense dated today + 2 with an earlier rate cached and the source offline is saved "bez kurzu" with no rate stored). *Why here:* the editor's date picker is the first way to create a future-dated row. Capture uses `NONE`/`NEVER`, where the rule changes nothing, and `postTime` is never in the future.
- **Step-4 verifier notes (small).** (a) `NbuRateSource` checks that `exchangedate` (`dd.MM.yyyy`) of the answer equals the requested date; a different or missing date → `Failed`, so another day's rate is never cached under the requested date. *Test* in `NbuRateSourceTest`. The editor shows the rate date (section 7), so it must be the date NBU actually published. (b) The comment in `NbuApi.kt` says only what was checked: the URL and response shape were confirmed by a live request in the step-4 verification (23 November 2026). (c) Test names follow section 10: the `RateResolverTest` walk-back test now named `F3-06b …` loses that prefix (it is not scenario F3-06 b), and an `F3-06b`-named test covers F3-06 (b); the `RateSyncTest` test that replaces a provisional rate is named `F3-07b …` and also asserts that amount, category and note are unchanged; no other test carries a mismatched ID.

Navigation host, `TransactionListScreen/ViewModel` (filters, badges, base/original amounts), `TransactionEditorScreen/ViewModel` (all modes of section 7, including completing UNRECOGNIZED rows and validation messages).
*Tests:* ViewModel tests with fake repositories or a Robolectric DB (filter changes, save of a valid input, an invalid amount gives an error state).

**Step 10 – UI: Cards.**
*Fix in already-built code first (design 1.5):*
- **Step-2 `MoneyMath`, negative values (design 1.2, 5.1).** `divHalfUp`, `uahToEur` and `eurToUah` accept `n` of any sign (only `d > 0` is still required); HALF_UP rounds half away from zero, so f(−x) = −f(x). `CardRepository` then drops its `convertSigned` workaround (abs, convert, re-sign) and calls `MoneyMath` directly; free money must give the same results as before. *Tests* in `MoneyMathTest`: every row of the 6.1 table negated gives the negated result; `divHalfUp(−5, 10) = −1`, `divHalfUp(−4, 10) = 0`; `d ≤ 0` still throws. The existing `CardRepositoryTest` free-money cases still pass. *Why here:* the Karty header is the first remaining consumer of free money, the only place where a negative amount is converted.

`CardsScreen`, `CardEditorScreen`, `CardsViewModel` (free-money header, approximate marker).
*Tests:* ViewModel test for free money in EUR and UAH base.

**Step 11 – UI: Overview.**
`ReportScreen/ViewModel`, `PieChart`, `MonthSwitcher`, navigation from a category to the filtered list.
*Tests:* ViewModel test: month switching (F6-08), `BalanceSign` exposed for colouring.

**Step 12 – UI: Settings, Categories, Rules.**
Notification-access status and guide (including the "restricted settings" hint), battery status, base-currency switch, "Stiahnuť kurzy" + latest rate date, Categories and Rules screens.
*Tests:* `SettingsRepository` round trip; ViewModel test that switching the base updates the report state (F3-08).

**Step 13 – Docs.**
`README.md` (prerequisites, build, install, adb simulation commands, how to grant notification access to a sideloaded APK, release signing with `keystore.properties`, warning: always sign with the same key or the user loses data on reinstall). `docs/MANUAL_ACCEPTANCE.md`: on-phone checks M-01 (F1-01), M-03 (F1-03), M-05 (F1-05 via `adb shell cmd notification post -S bigtext -t 'Google Wallet' t1 'Platba bola spracovaná'` on a debug build), M-08 (F9-08 with `adb shell am force-stop sk.payspy.debug`), M-09 (F3-09), M-11 (balance colours of F6-01…F6-03), M-12 (the overall screen flow, section 10), each with steps and a pass condition.

**Step 14 – Stage E1: real samples (later; a human, not the implementer in this run).**
Collect ≥ 20 anonymised real Google Wallet notifications per bank (replace card digits with `0000`), add them to the fixtures with `"synthetic": false`, adjust only the regexes in `NotificationParser`, keep `NotificationParserFixturesTest` at 100 %. Also verify how refunds, declined payments and card hints look. Decide how signed amounts are handled: the provisional parser ignores a leading sign, so `−12,40 €` is captured as an expense of 12,40 € instead of "Nerozpoznané" (D9); fix it here together with the regexes, with a fixture per sign form found. F1-02 is accepted only after this step.

**Step 15 – Balance correction (design 1.4).**
Implemented after step 13. It does not depend on step 14 (a later human step). Implements D17–D19, 4.5 (ADJUSTMENT validation row), 5.1 (`parseSigned`, `CardFlows`, `BalanceCalculator`), 5.3 (`correctBalance`, `CorrectionResult`, `CardBalance`), 6.7, 6.9, section 7 (Karty, correction dialog, list and editor handling) and F10.

*Changes to already-built steps.* The app has not been released, so there is no user data and no DB migration; old steps are not reopened or renumbered, their files are extended here:
- **Step 2 (domain money):** add `ADJUSTMENT` to `TxType` in `Currency.kt`; add `AmountInput.parseSigned` (5.1). `parse` and its existing tests stay unchanged.
- **Step 3 (database):** extend `CardFlowRow` and both card-flow queries (`observeCardFlows`, `cardFlows`) with `adjustmentMinor`, `provisionalRows` and `lastAdjustmentAt` (6.7). By then step 5 has already changed these queries to read `card.currency` themselves; keep it that way. The existing income/expense/transfer columns already filter by type, so ADJUSTMENT rows cannot leak into them. No entity, column or index changes: the schema stays version 1, and after the build the committed `app/schemas/…/1.json` must be byte-for-byte unchanged (4.8). If it changes, stop and report.
- **Step 4 (rates):** no code change. `getRowsWithoutRate`, `applyFinalRate` and `syncPending` already select only EXPENSE/INCOME. Add an F10-11 test to `RateSyncTest` that proves an ADJUSTMENT row is ignored.
- **Steps 5, 8, 9, 10** (built before this step): `CardFlows`, `BalanceCalculator`, `CardBalance` and `CardRepository` gain the fields and method of 5.1/5.3; `TransactionRepository` validation gains the ADJUSTMENT row and rejections (4.5, 6.9); the report needs no code change if it follows 6.8, but F10-02 must pass; the list, editor and Karty screens get the section 7 changes.

*Tests:* all F10 rows marked Auto (test names start with the ID); `AmountInputTest` for `parseSigned` ("-50,00", "−50,00" with U+2212, "0", "-0,00" → 0, "--5", "5-", "-" → null); `BalanceCalculatorTest` with a non-zero `adjustmentMinor`; a `TransactionDao` card-flow test with ADJUSTMENT, provisional and no-rate rows; a `CardsViewModel` test for the dialog preview and the three results; all earlier tests still pass. `docs/MANUAL_ACCEPTANCE.md` gets M-10 (F10-12).
*Done when:* `./gradlew testDebugUnitTest assembleDebug` passes and `1.json` is unchanged.

---

## 10. Test strategy

| Level | Tooling | Covers |
|---|---|---|
| Pure unit (JVM) | JUnit 4 | `domain/*`: money math, input parsing, formatting, parser, matcher, balance and report calculators |
| Data/integration (JVM) | JUnit 4 + Robolectric + Room in-memory (`allowMainThreadQueries` only in tests) + `kotlinx-coroutines-test` | DAOs, repositories, `CaptureService`, `RateRepository.syncPending`, report flows, ViewModels |
| Manual on phone | `docs/MANUAL_ACCEPTANCE.md` | F1-01, F1-03, F1-05 (adb), F3-09 (real NBU), F9-08 (force-stop), UI colours of F6-01…F6-03, the overall screen flow |

Shared test helpers in `app/src/test/java/sk/payspy/testutil/`:
- `MutableClock(instant, zone = ZoneId.of("Europe/Bratislava"))`: a `java.time.Clock` with `advanceBy(Duration)` and `set(Instant)`.
- `FakeRateSource(rates: MutableMap<LocalDate, Long>, online: Boolean = true)`: counts `fetch` calls; returns `FetchResult.Failed` when `online = false`, `NoRateForDate` for a date missing from `rates`, else `Rate`.
- `TestDb`: builds an in-memory `PaySpyDatabase` and runs the seed callback.
- `T6Fixture`: inserts the T6 set (section 8) with the needed cards (Tatra EUR, monobank UAH) and categories.

Rules:
- **No real network in automated tests.** `NbuRateSource` is tested on recorded JSON strings only.
- Money assertions compare `Long` minor units or exact formatted strings, never `Double`.
- Every acceptance criterion marked "Auto" in section 8 has at least one test whose name starts with its ID, e.g. `` `F9-02 boundary 120s is inclusive` ``.
- Commands: `./gradlew testDebugUnitTest` (all automated tests), `./gradlew assembleDebug assembleRelease` (build).

---

## 11. Risks and mitigations

| # | Risk | Impact | Mitigation |
|---|---|---|---|
| R1 | Real Google Wallet text formats differ from the provisional parser. | Payments end up as "Nerozpoznané"; F1-02 not met. | Unrecognised rows keep the raw text and can be completed by hand (no data loss). The regexes are isolated in one file; step 14 finalises them against real samples. |
| R2 | Android 13+ blocks notification-listener access for sideloaded APKs ("restricted setting"). | The user cannot grant access; nothing is captured. | Settings guide and README explain App info › ⋮ › "Povoliť obmedzené nastavenia". |
| R3 | Battery optimisation or OEM task killers unbind the listener. | Missed payments (S1.4). | Battery hint in Settings; `onListenerConnected` processes `activeNotifications`; manual check M-01/M-03. |
| R4 | The listener is bound before the first unlock after a reboot (credential storage locked). | The DB cannot open, so the notification is lost. | The listener is not direct-boot aware, so the system binds it after unlock. `onListenerConnected` replays active notifications. Exceptions are caught and logged, never crash. |
| R5 | NBU API URL/shape differs or the service is down. | No rates; rows stay "bez kurzu". | Rows are still saved with the original amount; WorkManager retries; URL checked in step 4; the report shows how many rows are excluded. |
| R6 | NBU cannot be reached (outage, timeout, no network), so a row would get another day's rate. | A wrong base amount that is never corrected. | Neither capture nor sync ever stores another day's rate because of a failure: capture uses the exact cached rate or nothing, and sync leaves the row unchanged and retries. Only manual entry may store an earlier cached rate, marked `rate_provisional`; sync replaces it with the payment day's rate as soon as NBU answers (6.2, F3-07). An earlier day's rate becomes final only when NBU itself says the payment day has no rate (D6). All converted amounts are shown with "~" (D15), and the editor shows the rate date. Remaining risk: the bank's own rate differs from NBU's; this is accepted, and "~" shows it. |
| R7 | Two UAH cards (monobank, Sense) make UAH payments ambiguous. | Many "vyber kartu" rows. | Explicit badge plus a quick card picker in the editor; revisit when the E1 samples show whether Wallet includes a card hint. |
| R8 | Destructive DB migration or a change of signing key. | Total data loss (there is no backup). | `fallbackToDestructiveMigration` forbidden; schemas committed; README warns about the signing key. |
| R9 | Race between two near-simultaneous notifications. | A duplicate row. | Global `Mutex` + `withTransaction` around check-and-insert. |
| R10 | The build environment has no JDK 17 / Android SDK. | Steps cannot be verified. | Prerequisite: JDK 17, Android SDK (platform 35, build-tools 35.x), `local.properties` with `sdk.dir`. The implementer stops and reports if they are missing instead of skipping tests. |
| R11 | The debug-only `com.android.shell` allow-list leaks into release. | Any shell command could inject fake transactions. | Separate `src/debug` / `src/release` source sets; the release file is an empty set; reviewed in verification. |
| R12 | The calculated balance includes something the bank does not yet show, or misses something it does: a payment still in "vyber kartu" (`card_id` NULL), a payment dated in the future, or a payment that arrives after the correction but happened before it. | The adjustment absorbs that amount, and the balance is off by it once the row is assigned, takes effect or is entered. | D18 blocks the case that sync would fix by itself (no rate or provisional rate). For the rest the adjustment is a plain, visible row: the user can delete it and correct again (6.9, F10-08). Accepted for the MVP. |

---

## Appendix A – Traceability

| SPEC | Data | Interface | Logic | Step |
|---|---|---|---|---|
| S1.1 | `transactions` | `PaySpyListener`, `CaptureService` | 6.3, 6.4 | 6, 7 |
| S1.2 | `raw_title`, `raw_text`, UNRECOGNIZED | `CaptureService`, editor | 6.4 step 4, 6.6 | 7, 9 |
| S1.3 | `received_at`, `merchant_key`, index | `CaptureService` | 6.5 | 7 |
| S1.4 | – | NotificationListenerService | 6.4 | 7 |
| S2.1/S2.2 | `transactions` | `TransactionRepository` | 4.5, 6.6 | 5, 9 |
| S2.3 | `merchant_rule`, `category` | `CategoryMatcher`, `RuleRepository` | 6.4 step 6 | 5, 12 |
| S2.4 | indexes | `observe(TxFilter)` | – | 5, 9 |
| S2.5 | snapshots, `rate_*`, `exchange_rate` | `RateResolver`, NBU | 6.1, 6.2 | 4, 5, 9 (1.3 retrofit), 10 (1.2 retrofit) |
| S3.1–S3.3 | `card` | `CardRepository` | 6.7 | 5, 10 |
| Balance correction (design 1.4, D17–D19, F10) | `transactions` (`type = ADJUSTMENT`, signed `amount_minor`), `TxType` | `CardRepository.correctBalance`, `CorrectionResult`, `CardBalance.lastCorrectionAt`, `CardFlows.adjustmentMinor`/`provisionalRows`, `AmountInput.parseSigned` | 4.5, 6.7, 6.8, 6.9 | 15 (extends 2, 3, 5, 8, 9, 10; test in 4) |
| S4.1–S4.4 | – | `ReportRepository` | 6.8 | 8, 11 |
| S5.1 | – | system intents | 5.5 | 12 |
| S5.2 | DataStore | `SettingsRepository` | 6.2 | 4, 12 |
| S5.3 | `category`, `merchant_rule` | Category/Rule repos | 4.3 | 5, 12 |
| AC §8 | `created_at`, `raw_*`, `rate_date` | `Clock`, `RateSource`, debug allow-list | 10 | 1–8 |
