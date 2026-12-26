# Required fields for a complete Uber offer

## Two lists, one rule

Two places decide whether an offer can be used:

1. **Capture completeness** (`UberCardFields.isComplete`, Android capture). It is true only when the card gives one unambiguous value for each of these five offer fields: fare, pickup distance, trip distance, pickup time, trip duration.
2. **Profit analyzer** (`TripOfferAnalyzer`, unchanged). It requires the offer-level fields `fare`, `pickupDistance`, `tripDistance`, `pickupTime` and `duration`. It also requires provider and user configuration: `currency` (EGP), `fareMode`, `commission` (gross fares only), `returnDistance` and `extraExpenses`. A zero trip distance or trip duration counts as missing.

Before this change, capture required only fare, trip distance and trip duration. The analyzer requires the five offer fields above. Capture now uses the same five, so an offer that is complete at capture also has every offer-level field the analyzer needs. The configuration fields are still checked only by the analyzer.

## Manual review

Any missing or ambiguous field sends the offer to manual review. The analyzer returns an insufficient result with a `missingFields` list, and capture reports the same codes:

| Code | Meaning |
|---|---|
| `fare`, `fare_ambiguous` | No single fare |
| `pickupDistance`, `pickupDistance_ambiguous` | Pickup distance missing or two values |
| `tripDistance`, `tripDistance_ambiguous` | Trip distance missing or two values |
| `pickupTime`, `pickupTime_ambiguous` | Pickup time missing or two values |
| `duration`, `duration_ambiguous` | Trip duration missing or two values |
| `hours_not_converted` | The card showed an hour unit, which is not converted |

No field is ever filled with zero or inferred from an unlabelled number.

## Not verified

- The analyzer's manual-review behaviour in the app's interface is read from its code only. It has not been checked on a device.
- Which labels Uber uses on a real card for each of the four distance and time fields: see `docs/uber-card-label-evidence.md`.
