# PaySpy – manual acceptance checks (on a phone)

These checks cannot be automated. Run them on a real phone with the app installed (see `README.md`). Checks that use adb need the **debug** build (`sk.payspy.debug`); M-01 and M-03 need a real Google Wallet payment (or, on the debug build, an adb simulation as noted) and also apply to the release build.

Common preparation: notification access is granted to PaySpy (Nastavenia shows "Povolený ✓"), battery optimisation is off for PaySpy, the base currency in Nastavenia is EUR, and the Karty tab has a card named "Tatra" in EUR (initial balance e.g. 100,00) that is the **only** EUR card. A captured payment is assigned to a card only when exactly one card has the payment's currency; with two EUR cards every EUR payment is marked "vyber kartu".

Each check posts its own merchant and amount, so the checks can run one after another. Do not repeat the same check within 120 seconds: a second notification with the same amount and merchant within 120 s is a duplicate by design (S1.3) and is not saved.

Record for each check: date, build (debug/release), phone model and Android version, result PASS/FAIL.

## M-01 – Capture with the app closed and the screen locked (F1-01)

Steps:
1. Note the number of rows in the Transakcie tab for the current month.
2. Close PaySpy (swipe it out of recent apps) and lock the screen.
3. Make a real Google Wallet payment in EUR (release or debug build). On the debug build you may instead run `adb shell cmd notification post -S bigtext -t 'Tesco' t1 '12,40 € · Visa •••• 0000'`.
4. Wait up to 5 seconds, unlock the phone and open PaySpy.

Pass: exactly one new row appeared; type expense, source notification; amount, currency and merchant match the notification; it has a category (may be "Nezaradené"); the card is "Tatra" (the only EUR card).

## M-03 – Capture after a reboot without opening the app (F1-03)

Steps:
1. Notification access is granted. Reboot the phone.
2. After the reboot, unlock the phone but do not open PaySpy.
3. Make a real Google Wallet payment, or on the debug build run `adb shell cmd notification post -S bigtext -t 'Billa' t2 '5,00 € · Visa •••• 0000'`.
4. Open PaySpy.

Pass: one new row with the correct amount, currency and merchant.

## M-05 – Unrecognised notification (F1-05, debug build)

Steps:
1. Run `adb shell cmd notification post -S bigtext -t 'Google Wallet' t1 'Platba bola spracovaná'`.
2. Open the Transakcie tab.
3. Run a valid one: `adb shell cmd notification post -S bigtext -t 'Lidl' t2 '7,80 € · Visa •••• 0000'`.

Pass: after step 1 there is exactly one new row marked "Nerozpoznané"; opening it shows the original text "Platba bola spracovaná" exactly, with diacritics; the app did not crash. After step 3 the valid payment is saved as a normal row (Lidl, 7,80 €). Optionally complete the unrecognised row (7,80, EUR, merchant "Lidl", card Tatra) and save: it is no longer marked "Nerozpoznané" and is listed as a normal Lidl 7,80 € expense.

## M-08 – Duplicate protection survives killing the process (F9-08, debug build)

Steps:
1. Run `adb shell cmd notification post -S bigtext -t 'Kaufland' t1 '23,10 € · Visa •••• 0000'`. Check that one row appeared.
2. Run `adb shell am force-stop sk.payspy.debug`.
3. Within 120 seconds of the first notification (about 30 seconds later), post the same notification again with a new tag: `adb shell cmd notification post -S bigtext -t 'Kaufland' t2 '23,10 € · Visa •••• 0000'`.
4. Open PaySpy (this starts the process again) and look at the Transakcie tab.

Pass: there is still exactly one Kaufland 23,10 € row (the second notification, arriving after the process was killed, was recognised as a duplicate from the database). If the listener does not reconnect after the force-stop and the second notification is not processed at all until PaySpy is opened, note it as a finding (risk R3); the check then passes only if the count is still one after the second notification has been processed.

## M-09 – NBU rates against the NBU website (F3-09)

Needs internet. The base currency in Nastavenia is EUR.

Steps:
1. In the Karty tab have a UAH card. Add three UAH expenses by hand, each on a different day **in the past**: a weekday, a Saturday and a Sunday (for example 1 000,00 UAH each). Do not use today or a future date: a future-dated payment stays "bez kurzu" until its day comes, by design (D6).
2. In Nastavenia tap "Stiahnuť kurzy" and wait for "Kurzy sú aktuálne." (Rows without a rate are filled by the background sync.)
3. Open each expense and note the rate and its date shown in the editor ("Kurz NBU … zo dňa …").
4. For each day open in a browser `https://bank.gov.ua/NBUStatService/v1/statdirectory/exchange?valcode=EUR&date=YYYYMMDD&json` (YYYYMMDD = the payment day) and read `rate`.

Pass: for each of the three days the stored rate equals the `rate` from the browser rounded to 4 decimals, or, if NBU returns an empty list for that day, the editor shows the date of the earlier day whose rate was used and that rate equals the browser value for that earlier date. The amount in the base currency equals the UAH amount divided by the rate (rounded to cents) and is shown with "~".

## M-10 – Balance correction on the phone (F10-12)

Base currency EUR, card Tatra (EUR) with initial balance 100,00 and no other rows (use a fresh card if needed), so the calculated balance is 100,00 €.

Steps:
1. Open Karty and find Tatra. It shows 100,00 € and no "Posledná korekcia" line.
2. Tap "Opraviť zostatok" on Tatra. The dialog shows "Vypočítaný zostatok: 100,00 €".
3. Type 90,00 in "Skutočný zostatok z banky". Check the preview.
4. Tap Uložiť.
5. Open Transakcie for the current month: the row "Korekcia zostatku: Tatra" with the badge "Korekcia zostatku" and the amount "−10,00 €" is listed. Open it: it is read-only and offers only Vymazať. Do not delete it yet.
6. Back in Karty, tap "Opraviť zostatok" again and type 90,00: a snackbar "Zostatok sedí" appears and no new row is created.
7. Clean up: in Transakcie open the correction row, tap Vymazať and confirm. Karty shows 100,00 € again and no "Posledná korekcia" line.

Pass: in step 3 the preview reads "Rozdiel: −10,00 €". After step 4 a snackbar "Zostatok opravený o −10,00 €" appears, Tatra shows 90,00 € and "Posledná korekcia:" shows today's date (for example 23. 11. 2026). Prehľad for the month is unchanged (no income or expense from the correction). After step 7 the balance is 100,00 € again.

## M-11 – Balance colours in Prehľad (F6-01…F6-03)

Uses a past month with no rows, so the numbers are exact. Base currency EUR, card Tatra (EUR).

Steps:
1. In Prehľad switch back to a past month that has no rows (for example 12 months ago).
2. Add an income by hand (Transakcie › "+", type Príjem): 100,00 EUR, card Tatra, a date in that month. Open Prehľad on that month.
3. Add an expense by hand (type Výdavok): 100,00 EUR, card Tatra, a date in that month. Open Prehľad on that month again.
4. Add another expense: 50,00 EUR, card Tatra, same month. Open Prehľad on that month again.
5. Clean up: delete the three rows (open each, Vymazať, confirm).

Pass: after step 2 Bilancia shows "+100,00 €" in green (#2E7D32). After step 3 it shows "0,00 €" with no sign, in the normal text colour (neither green nor red). After step 4 it shows "−50,00 €" in red (#C62828). Príjmy and Výdavky show 100,00 € / 100,00 € and then 100,00 € / 150,00 €, without "~" (all rows are in EUR). Check in both light and dark system theme that the green and red stay readable.

## M-12 – Overall screen flow

Steps:
1. Start PaySpy. The start screen is Prehľad, and the bottom bar has Prehľad, Transakcie, Karty, Nastavenia.
2. Tap each tab in turn; each shows its own screen (no placeholder text), and the selected tab is highlighted.
3. Transakcie: tap "+", the editor "Nová transakcia" opens; tap back, nothing is saved. Open an existing row, the editor "Upraviť transakciu" opens with its values.
4. Prehľad: tap a category in the list (or a pie slice). Transakcie opens filtered to that month and category. Tap a different category in the pie and check the filter follows.
5. Karty: tap "+", "Nová karta" opens; tap a card, "Upraviť kartu" opens with the currency not editable.
6. Nastavenia: "Otvoriť nastavenia" opens the system notification-access screen; return with back. The battery button opens the system battery settings; return with back. Open Kategórie and Pravidlá and return with back.
7. Rotate the phone on Transakcie with a filter set and on an editor with typed values.
8. From any screen, press the system back button until the app closes.

Pass: every step opens the expected screen; back always returns to the previous screen; after rotation the filter and the typed values are kept; no step crashes the app or shows English or placeholder text.

