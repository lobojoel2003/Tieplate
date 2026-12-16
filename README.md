<p align="center">
  <img src="docs/images/banner.svg" alt="Tieplate: track inspection records for short line railroads" width="100%">
</p>

<p align="center">
  <a href="https://github.com/lobojoel2003/Tieplate/actions/workflows/ci.yml"><img alt="CI" src="https://github.com/lobojoel2003/Tieplate/actions/workflows/ci.yml/badge.svg"></a>
  <a href="https://github.com/lobojoel2003/Tieplate/releases/latest"><img alt="Latest release" src="https://img.shields.io/github/v/release/lobojoel2003/Tieplate?sort=semver&color=F2A900"></a>
  <a href="LICENSE"><img alt="License: AGPL-3.0" src="https://img.shields.io/badge/license-AGPL--3.0-0F2A3D"></a>
  <img alt="Android 8.0+" src="https://img.shields.io/badge/Android-8.0%2B-2E7D32">
  <img alt="PostgreSQL + PostGIS" src="https://img.shields.io/badge/PostgreSQL-PostGIS-336791">
</p>

**Tieplate** keeps the track inspection records that 49 CFR Part 213 requires, for
railroads too small to buy an enterprise system. An inspector on a hi-rail truck
sees the milepost from GPS along the railroad's own line, taps a defect from
the Part 213 list, and sees the remedial action or speed limit the track class
allows. Signing locks the record. Later amendments sit beside it with their
author. The roadmaster's map shows open defects, slow orders, and every segment
coming due.

<p align="center">
  <img src="docs/images/app-screens.png" alt="The Android app: live milepost and due inspections, a wide gage measurement with the speed Class 1 allows, review before signing, and a locked record with its amendment" width="100%">
</p>

## Why

Railroads must inspect their track on a schedule set by federal rules, record
each inspection on the day it happens, and fix or slow-order every defect. A
missed due date or an unclosed defect is both a safety risk and a federal
violation.

* **Short lines are small businesses.** The 603 US short lines operate 47,500
  route miles, 29 percent of US freight rail, with 17,800 employees
  ([ASLRRA](https://aslrra.org/about-us/industry-facts)). Many keep these
  records on paper or in spreadsheets.
* **The record rules are exact.** Under
  [49 CFR 213.241](https://www.ecfr.gov/current/title-49/subtitle-B/chapter-II/part-213/subpart-F/section-213.241),
  each record must be prepared and signed on the inspection day, list location,
  deviations and remedial action, and be kept at least a year. Electronic
  records are allowed only if each author is uniquely identified, completed
  records cannot be changed, storage starts within 72 hours, and amendments are
  kept separately.
* **What exists is closed.** [TrackAsset](https://www.railwayage.com/?p=31046)
  from Railroad Software is a commercial platform for federally required track,
  signal and bridge inspections; its prices are not published. We found no open
  source track inspection tool.

Tieplate is free software under the AGPL, so a short line can run it, read every
rule it applies, and have it audited.

## What it does

**On the truck (Android, offline-first)**

* **Milepost from GPS** on the railroad's own calibrated centerline, with the
  segment, class and maximum speeds. No cell signal needed; no Google services.
* **The Part 213 defect list**: geometry (gage, alinement, profile, crosslevel,
  warp), crossties, rail defects, joints, plates, turnouts, frogs, guard rails,
  roadbed. Each entry cites its section.
* **Live remedial advice.** Type `4' 9 7/8` on Class 3 track and Tieplate says it
  exceeds the 4′ 9¾″ limit by ⅛″, meets Class 1, and offers reclassification to
  10 mph, a slow order, repair, or removal from service. Rail defects get the
  § 213.113 remedial action notes.
* **Photos** stored under their SHA-256, so the record commits to the exact image.
* **Sign and lock.** The record is sealed with the inspector's Ed25519 key, kept
  in Android Keystore-protected storage, and stored on the device at once.
* **Amendments and repairs** are separate signed records. The original never changes.
* **Background upload** in device order whenever there is signal.

<p align="center">
  <img src="docs/images/app-screens-2.png" alt="Writing an inspection with its segments and deviations, a detail fracture with the 213.113 remedial action, and the list of signed records" width="80%">
</p>

**In the office (server and roadmaster dashboard)**

* **Map** of every segment coloured by inspection status, open defects, slow
  order limits and milepost ticks, drawn from PostGIS.
* **Inspection schedule** per § 213.233 and § 213.235: weekly, twice weekly or
  monthly with the minimum interval, "before use" track, and missed weeks.
* **Append-only, hash-chained ledger** in PostgreSQL, checked on every upload
  and re-verifiable end to end with one command.
* **Audit exports**: an audit packet PDF (verification result, frequency check,
  open defects, every record with its amendments beside it), a PDF per record,
  and CSV of inspections and defects.

<p align="center">
  <img src="docs/images/web-dashboard.png" alt="Roadmaster dashboard: map of the line coloured by inspection status with open defects, and a list of segments due" width="100%">
</p>

<table>
  <tr>
    <td width="50%"><img src="docs/images/web-record.png" alt="A signed record on the dashboard, locked, with its amendment beside it and its hashes verified"></td>
    <td width="50%"><img src="docs/images/audit-pdf.png" alt="The audit packet PDF: ledger verification, inspection frequency by segment, open defects, and each record"></td>
  </tr>
  <tr>
    <td align="center"><sub>A locked record with its amendment beside it</sub></td>
    <td align="center"><sub>The audit packet PDF</sub></td>
  </tr>
</table>

## How it meets 49 CFR 213.241

| Requirement | Tieplate |
| --- | --- |
| Prepared and signed on the inspection day | Written during the run and signed on the device; a later signature is flagged |
| Author, track, date, location, deviations, remedial action | Required fields; the app will not sign a record without them |
| (j)(3) Each author uniquely identified | One account and one registered signing key per person per device |
| (j)(4) A completed record cannot be modified or replaced | Immutable on the device and the server (database triggers), Ed25519-signed, linked into a SHA-256 hash chain |
| (j)(5) Storage starts within 72 hours | Storage starts on the device the moment the record is signed |
| (j)(6) Amendments stored apart and attributed | Separate signed records naming their author and the exact record they amend |

The full mapping, and every Part 213 table the app uses, is in
[docs/regulatory-basis.md](docs/regulatory-basis.md).

## Try it

**The app, offline.** Install `tieplate-<version>.apk` from the
[latest release](https://github.com/lobojoel2003/Tieplate/releases/latest) on
Android 8.0 or later and tap **Try the demo railroad**. The Prairie Bluff &
Western is fictional; the app rides a simulated hi-rail run along it so the
milepost moves.

**The server and dashboard, with Docker.**

```bash
git clone https://github.com/lobojoel2003/Tieplate.git && cd Tieplate
TIEPLATE_DEMO=true docker compose up
```

Open <http://localhost:8080> and sign in as `demo.roadmaster` with password
`tieplate-demo`. To run it for real, see [docs/deploying.md](docs/deploying.md).

## How it is built

<p align="center">
  <img src="docs/images/architecture.svg" alt="Architecture: Android app and server share a Kotlin core module; the server stores records in PostgreSQL with PostGIS" width="100%">
</p>

| Path | Contents |
| --- | --- |
| [`core/`](core) | Part 213 limits, remedial advice and inspection schedule; linear referencing; canonical JSON, Ed25519 and the hash chain; track state; CSV. Compiled into both the app and the server. |
| [`app/`](app) | Android app: Kotlin, Jetpack Compose, Room/SQLite, WorkManager, OkHttp |
| [`server/`](server) | Ktor server, Flyway migrations, PostGIS linear referencing in SQL, dashboard (`src/main/resources/web`), PDF (Apache PDFBox) and CSV exports |
| [`docs/`](docs) | [Architecture](docs/architecture.md), [regulatory basis](docs/regulatory-basis.md), [API](docs/api.md), [deploying](docs/deploying.md) |

## Building from source

You need JDK 17 or later. The Android app also needs the Android SDK (API 36);
the server's integration tests need PostgreSQL with PostGIS.

```bash
./gradlew printVersion                       # version, build number, commit, versionCode
./gradlew :core:test                         # rules, linear referencing, ledger
docker run -d -p 5432:5432 -e POSTGRES_USER=tieplate -e POSTGRES_PASSWORD=tieplate postgis/postgis:17-3.5
./gradlew :server:test :server:installDist -Ptieplate.skipAndroid=true
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
./gradlew :app:recordRoborazziDebug          # re-renders the app screenshots
./gradlew detekt                             # static analysis
```

Run the server locally with the demo railroad:

```bash
TIEPLATE_DEMO=true ./gradlew :server:run -Ptieplate.skipAndroid=true
```

## Versions and releases

Tieplate follows [Semantic Versioning](https://semver.org). The version lives in
one place, `tieplate.version` in [`gradle.properties`](gradle.properties); CI
adds its run number as the build number, and every build shows
`version (build N, commit)`. When a new version reaches `main` (or a tag
`vX.Y.Z` is pushed), the [release workflow](.github/workflows/release.yml) tests
everything, publishes the APK, the app bundle, the server distribution and
checksums to [GitHub Releases](https://github.com/lobojoel2003/Tieplate/releases),
pushes the container image to `ghcr.io/lobojoel2003/tieplate-server`, and tags
the commit. See [RELEASING.md](RELEASING.md) and [CHANGELOG.md](CHANGELOG.md).

## Limits and next steps

* The § 213.113(c) rail defect table is published by eCFR only as an image.
  Tieplate's copy was entered by hand and is **marked for review**; the app
  presents it as suggestions for the § 213.7 designated person, and records both
  the suggestion and the decision. See
  [regulatory-basis.md](docs/regulatory-basis.md#defective-rails--213113).
* Not yet covered: internal rail inspection scheduling (§ 213.237), continuous
  rail testing (§ 213.240), CWR plans (§ 213.119), Classes 6 and up, and signal
  (Part 236) or bridge (Part 237) inspections.
* Lines are loaded from a JSON file; importing GeoJSON or shapefiles directly is
  planned.
* Tieplate is a records tool. It does not replace the judgment of the people
  your railroad designates under § 213.7, and it is not legal advice.

## Contributing and security

Issues and pull requests are welcome; see [CONTRIBUTING.md](CONTRIBUTING.md).
Railroaders who can check the rules are as welcome as programmers. Please report
security problems privately, as described in [SECURITY.md](SECURITY.md).

## License

Tieplate is free software: you can redistribute it and modify it under the terms
of the [GNU Affero General Public License, version 3](LICENSE). If you run a
modified version as a network service, you must offer its source to its users.
The dashboard includes [Leaflet](https://leafletjs.com) (BSD-2-Clause).
