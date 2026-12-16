# Changelog

All notable changes to Tieplate are listed here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and Tieplate uses
[Semantic Versioning](https://semver.org/spec/v2.0.0.html). The release
workflow publishes the section for each version as its release notes.

## [Unreleased]

## [1.0.0] - 2026-12-16

The first release: an Android app for the inspector, a server for the
railroad's records, and the Part 213 rules they share.

### Android app

- Milepost from GPS along each line's calibrated centerline, with segment, class and maximum speeds; works without a network and without Google services.
- Part 213 defect list with live advice: the limit for the track's class, the class the measurement still meets, and the remedial actions and speeds that class allows, including § 213.9(b) reclassification and § 213.113 remedial action notes.
- Inspection drafts with segments covered, inspection type and method, tracks traversed (§ 213.233(b)(4)), deviations, photos and remarks.
- Sign and lock: records sealed with an Ed25519 key wrapped by the Android Keystore and stored at once in append-only SQLite, chained per device.
- Amendments and repairs as separate signed records, shown beside the original.
- Background upload in device order with receipts; pulls other inspectors' records.
- Offline demo railroad (the fictional Prairie Bluff & Western) with a simulated hi-rail run.

### Server

- Ktor server on PostgreSQL with PostGIS; append-only ledger and read models enforced by triggers; SHA-256 hash chain per railroad.
- Upload checks: author, registered device key, payload and record hashes, signature, device chain continuity and references.
- Linear referencing in SQL (`tp_locate`, `tp_point_at`, `tp_slice`) that agrees with the app.
- Roadmaster dashboard: map of segments by inspection status, open defects and slow orders, records with amendments, ledger verification.
- Exports: audit packet PDF, per-record PDF, inspections CSV and defects CSV.
- `tieplate-server verify`, `import-reference` and `create-user` commands; Argon2id passwords; sign-in rate limiting.
- Container image and Docker Compose file.

### Rules

- Part 213 limits for gage, alinement, surface, crossties, rail end mismatch, joints, tie plates, turnouts, frogs and guard rails, from the eCFR current to 2026-12-14.
- Inspection schedule per §§ 213.233 and 213.235.
- The § 213.113(c) rail defect thresholds are marked for review (see `docs/regulatory-basis.md`).

[Unreleased]: https://github.com/lobojoel2003/Tieplate/compare/v1.0.0...HEAD
[1.0.0]: https://github.com/lobojoel2003/Tieplate/releases/tag/v1.0.0
