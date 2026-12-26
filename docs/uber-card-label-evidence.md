# Uber card label evidence

Status: evidence review for the Uber Accessibility card reader. Nothing in this file is verified on a real device.

## Sources

| Source | Identity | Used for |
|---|---|---|
| Pilot 1.0.61 APK | `com.evyx.pilot`, SHA-256 `fdbd71b75df92c693a5889acb81ecf8c919e566e5a0ab1c3212a41fb6b7c14ac` (checked against the uploaded file) | Uber parsing classes and string constants |
| Uber card screenshots | `1000699214.jpg` to `1000699217.jpg` in the upload folder | **Not Uber cards.** They show the Whatauto app home screen, its supported-apps list, and its AI settings page (one of them shows a partly masked API key, which is not recorded here). No Uber card is in the upload. |
| Device report | Card text read on a phone: `250.36 جنيه`, `40.6 كم`, `58 دقيقة`, on a floating card | Numbers only. The card showed no visible role labels, and no screenshot of it exists in this session. |

Method for the Pilot evidence: the APK's `classes*.dex` string tables were parsed directly, and each `const-string` reference was mapped to its class and method. The Hermes bundle `assets/index.android.bundle` holds UI text only. No decompiler was available, so the **role** of each string (what field it fills) is not proven by this method.

## Pilot Uber reader: what the strings show

Class `expo/modules/pilotengine/platforms/uber/UberReader` (static initializer and methods `readCard`, `distanceOf`, `minutesOf`, `serviceIdOf`):

- Fare: `(ج\.?\s?م\.?|جنيه|EGP|E£|£)`
- Minutes: `(\d+)\s*(?:دقيقه|دقائق|دق|د|mins?|minutes?|m)(?![\p{L}])`
- Hours: `(\d+)\s*(?:ساعات|ساعه|ساع|س|hrs?|hours?|h)(?![\p{L}])`, and `(ساعات|ساعه|س)\s*و\s*(?=\d)` in `minutesOf`
- Service name: `^(uber|اوبر)\s*`
- Words in the same static list: `away`, `trip`, `رحله`, `مشوار`, `includes`, `service fee`, `رسوم الخدمه`, `لمسافه`, plus product names (`uber-x`, `comfort`, `black`, `green`, ...)

Shared distance pattern in the Pilot strings (not inside the Uber class): `(\d+(?:\s*[.,،]\s*\d+)?)\s*(km|m|كلم|كم|متر|م)(?!\p{L})`

Pilot's `UberReader$Offer` has the fields `pickupKm`, `tripKm`, `tripMinutes`, `arrivalMinutes`, `riderRating`, `priceEgp`. Its `readCard` also contains `مطابقه` and `يرجي المتابعه`, which are card-state strings and not field labels.

## Classification

| Item | Kind | Verified by Pilot? | Status in our code |
|---|---|---|---|
| `EGP`, `E£`, `جنيه`, `ج.م` | Fare unit | Yes, in the Uber reader's fare pattern | **Used** to read the fare |
| `km`, `كم`, `كلم` | Distance unit | Yes, in the shared distance pattern | Read as a value, **not assigned** to any field |
| `دقيقة`, `دقيقه`, `دقائق`, `دق`, `min`, `mins`, `minute(s)` | Minute unit | Yes, in the Uber reader's minute pattern | Read as a value, **not assigned** to any field |
| `ساعة`, `ساعات`, `ساعه`, `hr`, `hrs`, `hour(s)` | Hour unit | Yes, in the Uber reader's hour pattern | Recorded in `rawHours`. A line with an hour unit is **never** read for minutes. Hours are not converted. |
| `away` | Candidate pickup marker | Appears in the Uber reader's list. Its role is not proven. | **Not used** |
| `trip`, `رحله`, `مشوار` | Candidate trip marker | Appears beside service-name and fee words. Its role is not proven. | **Not used** |
| `لمسافه` | Candidate distance phrase | Appears in the list. Its role is not proven. | **Not used** |

Consequence: the Pilot evidence verifies the units (fare, distance, minutes, hours) but **no field-role label** for Uber trip distance, trip duration, pickup distance, or pickup time. Until a real Uber card or a verified layout confirms a role label, every Uber offer except the fare stays in manual review.

## Words removed from the code

Earlier versions of the extractor assigned values with pickup words (`pickup`, `to rider`, `الوصول`, `الاستلام`, `للراكب`, `للعميل`) and trip words (`trip`, `الرحلة`, `رحلة`, `مشوار`). Those lists were our own choice and were not taken from Pilot's Uber reader. They are removed. The shared notification parser (`TripOfferParser`) keeps its own labels for notifications, which this change does not touch.

## Labels still needed from a phone session

1. The exact text Uber shows for the pickup distance and pickup time (the card may use a word such as `away`, or a separate line; the evidence does not decide this).
2. The exact text Uber shows for the trip distance and trip duration.
3. Whether the card shows an hour unit for long trips, and how it is written.
4. A screenshot or a text dump of at least one real card with its labels visible, to be stored as a fixture.
