# Required fields for a complete Uber offer

## Two lists, one rule

Two places decide whether an offer can be used:

1. **Capture completeness** (`UberCardFields.isComplete`, Android capture). It is true only when the card gives one unambiguous value for each of these five offer fields: fare, pickup distance, trip distance, pickup time, trip duration.
2. **Profit analyzer** (`TripOfferAnalyzer`, unchanged). It requires the offer-level fields `fare`, `pickupDistance`, `tripDistance`, `pickupTime` and `duration`. It also requires configuration: `currency` (EGP), `fareMode`, `commission` (gross fares only), `returnDistance` and `extraExpenses`. A zero trip distance or trip duration counts as missing.

Capture requires the same five offer fields as the analyzer. The configuration fields are checked only by the analyzer.

## Display-only fields (never used in profit)

| Field | Source | Note |
|---|---|---|
| `displayedReturnPerKm` | `N ج.م./ كم تقريباً` on the card | Uber's own per-km figure. Shown separately. It is **not** our profit per km, and the profit engine does not read it. |
| `paymentCash` | `الدفع النقدي` | Shown for information. |
| `serviceFeeLabelSeen` | `صافي رسوم الخدمة` | The card gives no fee amount on that line, so no fee is computed from it. |
| `pickupKmDisplayedZero` | `0 كلم` on the pickup line | Uber rounds the value. Zero is kept as the displayed value and is not proof of no distance. |

## Manual review

Any missing or ambiguous field sends the offer to manual review. The analyzer returns an insufficient result with a `missingFields` list, and capture reports the same codes:

| Code | Meaning |
|---|---|
| `fare`, `fare_ambiguous` | No single fare |
| `pickupDistance`, `pickupDistance_ambiguous` | Pickup distance missing or two values |
| `tripDistance`, `tripDistance_ambiguous` | Trip distance missing or two values |
| `pickupTime`, `pickupTime_ambiguous` | Pickup time missing or two values |
| `pickupTime_below_one_minute` | The card says the pickup is under one minute. It has no number, so it is never turned into 0. The offer goes to manual review. |
| `duration`, `duration_ambiguous` | Trip duration missing or two values |
| `hours_not_converted` | The card showed an hour unit, which is not converted |

No field is ever filled with zero or inferred from an unlabelled number.

## Sample results (verified by unit tests on the screenshot text only)

- Sample 1 (250.36 EGP, pickup 3 min / 0.2 km, trip 58 min / 40.6 km): complete. All five values reach the shared parser.
- Sample 2 (80.39 EGP, pickup under one minute / 0 km, trip 23 min / 14.3 km): incomplete. Only `pickupTime_below_one_minute` is missing. The parser gets no pickup time.

## Not verified

- The analyzer's manual-review behaviour in the app's interface is read from its code only. It has not been checked on a device.
- Whether Accessibility delivers the same text as the screenshots. See `docs/uber-card-label-evidence.md`.
