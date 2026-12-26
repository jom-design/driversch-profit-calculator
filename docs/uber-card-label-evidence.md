# Uber card label evidence

Status: labels verified from two real Uber card screenshots supplied for this work, plus the Pilot APK strings. **Not verified on a phone.** Accessibility text on a real device may differ from the screenshot text, so every label below still needs a device session.

## Sources

| Source | Identity | Used for |
|---|---|---|
| Two real Uber driver cards (UberX Saver, in the latest request; also the spec's section 5 fixed samples) | Screenshots of the card text | **Verified labels and layouts.** Passenger names and addresses on the cards are not stored or written anywhere in this repository. |
| Pilot 1.0.61 APK | `com.evyx.pilot`, SHA-256 `fdbd71b75df92c693a5889acb81ecf8c919e566e5a0ab1c3212a41fb6b7c14ac` (checked against the file) | Units (fare, distance, minutes, hours). Role labels are not proven by Pilot. |
| Device report | Floating card text read on a phone: `250.36 جنيه`, `40.6 كم`, `58 دقيقة` | Numbers only, from an earlier session. Matches sample 1 below. |
| Uploaded images `1000699214.jpg` to `1000699217.jpg` | **Not Uber.** They show the Whatauto app, which is not Pilot and not Uber evidence. | Not used. |

Method for the Pilot evidence: the APK's `classes*.dex` string tables were parsed directly, and each `const-string` reference was mapped to its class and method. The Hermes bundle holds UI text only. No decompiler was available, so the role of a string in Pilot is not proven by this method.

## Labels verified on the two real cards

Each label is read from the same line as the number it belongs to. A number on a line with no label is not assigned to any field.

| Label (Arabic, as shown) | Meaning | Field it fills | Sample 1 | Sample 2 |
|---|---|---|---|---|
| `250.36 ج.م.` / `80.39 ج.م.` | Fare | Fare | 250.36 EGP | 80.39 EGP |
| `على بُعد` ("at a distance of") | Pickup line | Pickup distance and pickup time, on the same line only | `على بُعد 3 د (0.2 كلم)`: 3 min, 0.2 km | `على بُعد أقل من دقيقة واحدة (0 كلم)`: under one minute, 0 km |
| `أقل من دقيقة واحدة` ("under one minute") | Pickup time below one minute | No number. Recorded as `pickupTimeBelowOneMinute`, never as 0 | — | Yes |
| `مشوار لمدة` ("trip for a duration of") | Trip line | Trip duration and trip distance, on the same line only | `مشوار لمدة 58 د (لمسافة 40.6 كلم)`: 58 min, 40.6 km | `مشوار لمدة 23 د (لمسافة 14.3 كلم)`: 23 min, 14.3 km |
| `لمسافة` ("for a distance of") | Trip distance phrase on the trip line | Accompanies the trip km; not a separate role | Yes | Yes |
| `الدفع النقدي` ("cash payment") | Payment method | Display only (`paymentCash`) | Yes | Yes |
| `صافي رسوم الخدمة` ("net service fee") | Fee label | Display only (`serviceFeeLabelSeen`). The card gives no fee amount on the line. | Yes | Yes |
| `N ج.م./ كم تقريباً` ("about N EGP per km") | **Displayed** return per km, set by Uber | Display only (`displayedReturnPerKm`). **Not our profit per km.** It is never a fare. | 6.14 | 5.62 |
| Unlabelled `4.63` | Not identified. The screenshot shows no label for it. | Not assigned | Yes | Yes |

Sample 2 shows `0 كلم` for the pickup distance. Uber rounds it, so 0 is kept as the displayed value and flagged as `pickupKmDisplayedZero`. It is not treated as proof that there was no pickup distance.

## Labels that are still not used

| Item | Why not used |
|---|---|
| `away` | Appears in Pilot's Uber reader. Its role on the card is not shown in either screenshot. |
| `trip`, `رحلة` (bare) | Appears in Pilot's Uber reader. Not shown as a role label in the screenshots. |
| `مشوار` (bare, without `لمدة`) | Not verified as a role label. A line with bare `مشوار` assigns nothing. |
| `لمسافة` (on its own) | Not verified as a role label on its own. |

## Units

| Item | Verified by | Used |
|---|---|---|
| `EGP`, `E£`, `جنيه`, `ج.م` (fare) | Pilot and both screenshots | Yes, for the fare. A number followed by `/` (per km) is excluded. |
| `km`, `كم`, `كلم` | Pilot and both screenshots | Yes, as a value on a labelled line only |
| `دقيقة`, `دقيقه`, `دقائق`, `دق`, `د`, `min`, `mins`, `minutes` | Pilot and both screenshots | Yes, as a value on a labelled line only |
| `ساعة`, `ساعات`, `hr`, `hours` | Pilot | Recorded in `rawHours`. A line with an hour unit is never read for minutes. Hours are not converted. |

## Words removed from the code

Earlier versions of the extractor assigned values using words that were our own choice and were not taken from Pilot or from the cards (`pickup`, `to rider`, `الوصول`, `الاستلام`, `للراكب`, `للعميل`, `الرحلة`). Those are removed. The shared notification parser (`TripOfferParser`) keeps its own labels for notifications, which this change does not touch.

## Still needed from a phone session

1. Confirm that Accessibility gives the same text as these screenshots (`على بُعد`, `مشوار لمدة`, `لمسافة`, `أقل من دقيقة واحدة`).
2. Check how Uber shows a pickup of 10 minutes or more, and a trip with more than 60 minutes (hours or a different layout).
3. Check whether the card can show two lines of the same role, so the ambiguous path is exercised.
4. Check the cash and service-fee lines on other offers, and whether `N ج.م./ كم` appears on every card.
