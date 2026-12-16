# Regulatory basis

Tieplate's rules come from the FRA Track Safety Standards, 49 CFR Part 213, as
published in the [eCFR](https://www.ecfr.gov/current/title-49/subtitle-B/chapter-II/part-213)
current to **2026-12-14** (Title 49 up to date as of that date). This page
reproduces every table the app uses, so a track supervisor or an FRA inspector
can check the code against the source line by line. The code lives in
[`core/src/main/kotlin/tieplate/core/part213`](../core/src/main/kotlin/tieplate/core/part213).

> [!IMPORTANT]
> Tieplate helps a railroad keep its records. It does not replace the judgment
> of a person designated under § 213.7, and it is not legal advice. When the
> regulation changes, update `Limits.kt`, bump `DefectCatalog.VERSION`, and
> say so in the changelog. Every signed record states the catalog version it
> was made with.

## Classes of track, § 213.9(a)

| Track | Freight, mph | Passenger, mph |
| --- | ---: | ---: |
| Excepted | 10 | N/A |
| Class 1 | 10 | 15 |
| Class 2 | 25 | 30 |
| Class 3 | 40 | 60 |
| Class 4 | 60 | 80 |
| Class 5 | 80 | 90 |

§ 213.9(b): track that does not meet its class is reclassified to the next
lowest class it does meet. Track that does not meet Class 1 may run at Class 1
speeds for up to 30 days under the authority of a § 213.7(a) person. Tieplate
offers exactly these choices when a measurement fails.

## Excepted track, §§ 213.4 and 213.5(b)

Excepted track need not comply with Subparts B to E unless a section says so
(§ 213.5(b)). It is limited to 10 mph, no occupied passenger trains, at most
five placarded hazmat cars per train, and gage no wider than **4′ 10¼″**
(§ 213.4(e)). It is inspected at the Class 1 frequency (§ 213.4(c)).

## Gage, § 213.53(b)

| Class | At least | Not more than |
| --- | --- | --- |
| Excepted | N/A | 4′ 10¼″ |
| 1 | 4′ 8″ | 4′ 10″ |
| 2 and 3 | 4′ 8″ | 4′ 9¾″ |
| 4 and 5 | 4′ 8″ | 4′ 9½″ |

## Alinement, § 213.55(a), inches

| Class | Tangent, 62 ft line | Curve, 31 ft chord | Curve, 62 ft chord |
| --- | ---: | ---: | ---: |
| 1 | 5 | N/A | 5 |
| 2 | 3 | N/A | 3 |
| 3 | 1¾ | 1¼ | 1¾ |
| 4 | 1½ | 1 | 1½ |
| 5 | ¾ | ½ | ⅝ |

Tieplate does not implement the § 213.55(b) table for operations at more than
5 inches of qualified cant deficiency; short lines rarely run them.

## Track surface, § 213.63(a), inches

| | 1 | 2 | 3 | 4 | 5 |
| --- | ---: | ---: | ---: | ---: | ---: |
| Profile, either rail, mid-ordinate of a 62 ft chord | 3 | 2¾ | 2¼ | 2 | 1¼ |
| Deviation from zero crosslevel (tangent) or reverse elevation (curves) | 3 | 2 | 1¾ | 1¼ | 1 |
| Difference in crosslevel between points less than 62 ft apart (warp) | 3 | 2¼ | 2 | 1¾ | 1½ |
| Spirals, per 31 ft, where a pre-1998 engineering decision applies | 2 | 1¾ | 1¼ | 1 | ¾ |

The table was last amended at 91 FR 22735 (April 28, 2026). Footnotes 1 (curves
with 6 inches or more of elevation) and 2 (harmonics on jointed track) are
shown to the inspector as guidance but are not computed.

## Crossties, § 213.109(b)(4)

Minimum non-defective crossties per 39-foot segment:

| Class | Tangent and curves ≤ 2° | Turnouts and curves > 2° |
| --- | ---: | ---: |
| 1 | 5 | 6 |
| 2 | 8 | 9 |
| 3 | 8 | 10 |
| 4 and 5 | 12 | 14 |

The app asks whether the location is in a turnout or a curve over 2° and uses
the matching column. § 213.109(e), a tie at each joint, is a separate entry.

## Rail end mismatch, § 213.115, inches

| Class | Tread | Gage side |
| --- | ---: | ---: |
| 1 | ¼ | ¼ |
| 2 | ¼ | 3/16 |
| 3 | 3/16 | 3/16 |
| 4 and 5 | ⅛ | ⅛ |

## Joints and torch cuts, §§ 213.121 and 213.122

* Cracked or broken joint bar on Classes 3 to 5: replace (§ 213.121(b)); the
  app offers Class 2 until then.
* Joint bar cracked between the middle two bolt holes: replace, any class
  (§ 213.121(c)).
* Bolts per rail at each joint: two on Classes 2 to 5, one on Class 1
  (§ 213.121(d)).
* Torch-cut bolt hole: not allowed on Classes 2 to 5 (§ 213.121(g)).
* Torch-cut rail end in Classes 3 to 5: Class 2 speed until removed (§ 213.122).

## Tie plates and fastenings, §§ 213.123 and 213.127

Classes 3 to 5 with timber ties need tie plates on at least 8 of any 10
consecutive ties. Fastenings must effectively hold gage.

## Turnouts, frogs and guard rails, §§ 213.133 to 213.143

| Requirement | Limit |
| --- | --- |
| Flangeway width at turnouts and crossings (§ 213.133(c)) | at least 1½″, every class |
| Frog flangeway depth (§ 213.137(a)) | at least 1⅜″ on Class 1, 1½″ on Classes 2 to 5 |
| Frog point chipped, broken or worn > ⅝″ down and 6″ back (§ 213.137(b)) | 10 mph |
| Frog tread worn > ⅜″ below original contour (§ 213.137(c)) | 10 mph |

Guard check and guard face gage, § 213.143(a):

| Class | Guard check gage, not less than | Guard face gage, not more than |
| --- | --- | --- |
| 1 | 4′ 6⅛″ | 4′ 5¼″ |
| 2 | 4′ 6¼″ | 4′ 5⅛″ |
| 3 and 4 | 4′ 6⅜″ | 4′ 5⅛″ |
| 5 | 4′ 6½″ | 4′ 5″ |

## Defective rails, § 213.113

The eCFR publishes the § 213.113(c) remedial action table only as an image
(`er29ja14.000.gif` to `.002.gif`), which could not be retrieved while this
version was built. **The size thresholds in `RailDefects.kt` were entered by
hand and are marked for review** (`RailDefectTable.NEEDS_REVIEW`):

* the app labels every rail-table suggestion as one for the § 213.7 designated
  person to confirm against § 213.113(c);
* each record stores both the suggested note letters and the letters actually
  chosen, so a later correction to the table never hides what was decided.

The remedial action notes (A, A2, B, C, D, E, F, G, H, I), the defect
definitions in § 213.113(d), and the verification deadlines in § 213.113(b)
come from the published text.

| Defect | Size | Suggested note |
| --- | --- | --- |
| Transverse or compound fissure | 5 to < 70 % of head area | B |
| | 70 to < 100 % | A2 |
| | 100 % | A |
| Detail fracture, engine burn fracture, defective weld | 5 to < 25 % | C |
| | 25 to < 80 % | D |
| | 80 to < 100 % | A2, or E and H |
| | 100 % | A, or E and H |
| Horizontal or vertical split head, split web, piped rail, head and web separation | up to 2″ | H and F |
| | over 2″ to 4″ | I and G |
| | over 4″ | B |
| | break out in rail head | A |
| Bolt hole crack | up to 1″ | H and F |
| | over 1″ to 1½″ | H and G |
| | over 1½″ | B |
| | break out in rail head | A |
| Broken base | up to 6″ | D |
| | over 6″ | A, or E and I |
| Ordinary break | | A or E |
| Damaged rail | | D |
| Flattened rail, crushed head | | H |

## Inspection frequency, §§ 213.233 and 213.235

| Track | Required |
| --- | --- |
| Excepted and Classes 1 to 3, main track and sidings | Weekly, at least 3 calendar days apart; before use if used less than weekly; twice weekly, at least 1 calendar day apart, with passenger trains or more than 10 million gross tons last year |
| Excepted and Classes 1 to 3, other track | Monthly, at least 20 calendar days apart |
| Classes 4 and 5 | Twice weekly, at least 1 calendar day apart |
| Switches, turnouts, track crossings, lift rail assemblies (§ 213.235) | Monthly, on foot |

An inspection week runs Sunday to Saturday (§ 213.233(c) note 1). Tieplate
reads "at least N calendar days interval" as N full calendar days between the
two inspection dates, the stricter reading: after a Monday inspection, a weekly
segment's next inspection counts on Friday. The rule is one constant in
`InspectionSchedule.kt` if your railroad reads it differently.

The tourist-railroad exception in note 2 of the table is not computed; mark such
segments as not carrying passenger trains for weeks without service.

## Inspection records, § 213.241

What the regulation asks for, and where Tieplate does it:

| Requirement | How Tieplate meets it |
| --- | --- |
| (b) Prepared on the day of the inspection and signed by the inspector | The record is written during the run and signed on the device. A record signed on a later day than the inspection is flagged in exports and receipts. |
| (b) Author, type of track, date and location, location and nature of each deviation, and the remedial action taken | Required fields of `InspectionPayload` and `Deviation`; the app will not sign a record that is missing them. |
| (b) Original kept at least one year at a designated location; copies viewable within 100 miles | The server keeps every record indefinitely; the railroad's designated location is stored with the railroad and printed on every audit packet. |
| (h), (i) Available to inspectors and to FRA on request | Roadmaster dashboard, per-record PDF, audit packet PDF and CSV exports. |
| (j)(1) Electronic system holds all required information | As above. |
| (j)(2) Owner monitors the database for accuracy | `tieplate-server verify` and the dashboard's ledger check recompute every hash, signature and chain. |
| (j)(3) Author uniquely identified; no two people share an identity | One account and one registered Ed25519 key per person per device. A key can never move to another user. |
| (j)(4) A completed record cannot be modified or replaced | Signed records are immutable on the device (SQLite triggers) and on the server (PostgreSQL triggers), and each is linked into a SHA-256 hash chain, so even an edit below the triggers is detected. |
| (j)(5) Electronic storage initiated by the inspector within 72 hours | Storage begins on the device at the moment of signing, with or without signal. The server also flags records signed more than 72 hours after completion. |
| (j)(6) Amendments stored apart and attributed | Amendments are separate signed records that name their author and the exact record hash they amend. |
