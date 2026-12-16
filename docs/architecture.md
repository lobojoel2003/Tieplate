# Architecture

Tieplate is three Gradle modules in one repository:

| Module | What it is | Runs on |
| --- | --- | --- |
| [`core`](../core) | Part 213 rules, linear referencing, the signed-record format, the hash chain, track state, CSV | Both the phone and the server (plain Kotlin/JVM, Java 17 bytecode) |
| [`app`](../app) | Offline-first Android app: Jetpack Compose, Room on SQLite, WorkManager | Android 8.0 (API 26) and later |
| [`server`](../server) | Ktor server, PostgreSQL with PostGIS, the roadmaster dashboard and exports | Any JVM 17+, or the container image |

Because `core` is compiled into both ends, the app and the server can never
disagree about a limit, a due date, a milepost or a hash.

![Architecture](images/architecture.svg)

## A record's life

1. **Draft.** On the truck the inspector starts an inspection. The draft is an
   ordinary editable row in SQLite. GPS fixes are projected onto the line to
   give the milepost; segments covered are picked from the milepost range.
2. **Deviation.** The inspector taps a defect from the Part 213 list and enters
   a measurement. `RemedialAdvisor` compares it with the limits for the
   segment's class and offers the remedial actions the regulation allows:
   reclassify, slow order, repair, remove from service, the 213.9(b) thirty-day
   option, or the § 213.113 notes for rail. Photos are stored under their
   SHA-256, and the record commits to those hashes.
3. **Sign.** The draft becomes an `InspectionPayload`, serialized once to JSON.
   `Records.seal` adds a header (author, key id, device id, device sequence
   number, the previous record's hash from this device, the time) and signs it:

   ```
   payloadHash = SHA-256(canonical(payload))
   recordHash  = SHA-256(canonical(header + payloadHash))
   signature   = Ed25519(author key, "tieplate:record:v1:" + recordHash)
   ```

   The sealed record is inserted into SQLite in the same transaction that
   advances the device's chain. That insert is the start of electronic storage
   under § 213.241(j)(5): it happens at once, with or without signal.
4. **Upload.** `SyncWorker` uploads records in device-sequence order whenever
   there is a network. The server checks, in one transaction:
   * the record's author is the signed-in user, on the user's railroad;
   * the key is registered to that user and that device, and was not revoked
     before the record was signed;
   * the payload hash, record hash and signature all verify;
   * the device chain continues without a gap (sequence and previous hash);
   * references exist: segments and line for inspections, the exact amended
     record hash for amendments, an open deviation for repairs.

   It then takes the railroad's ledger lock and appends the record:

   ```
   entryHash = SHA-256(canonical({seq, recordId, recordHash, prevEntryHash, receivedAt}))
   ```

   and writes the read models (`inspection`, `deviation`, `amendment`,
   `remediation`) in the same transaction. The device stores the receipt.
5. **Pull.** Devices pull everyone's records after the last sequence number they
   hold, so a truck knows about slow orders and inspections made by others.

## Integrity, layer by layer

| Threat | What stops it or shows it |
| --- | --- |
| Someone edits a signed record in the app's database | SQLite triggers refuse UPDATE and DELETE on `records`. Any change also breaks the record's signature. |
| A record is deleted from a device before upload | The next record's `prevDeviceHash` and sequence number no longer match; the server refuses the gap. |
| Someone uploads a record as another person | The author must be the signed-in user, and the key must be registered to that user. |
| A record is replaced on the server | PostgreSQL triggers refuse UPDATE, DELETE and TRUNCATE on the ledger and read models. Keys can only be revoked, never reassigned or removed. |
| A database superuser disables the triggers and edits a row | `tieplate-server verify` (and every audit PDF) recomputes every payload hash, record hash, signature, device chain and ledger link. The edit shows. |
| A whole record is removed from the ledger | Every later ledger entry links to the one before it; the gap shows. |
| The audit trail is rewritten end to end with new hashes | Signatures cannot be forged without each author's private key, which never leaves the Android Keystore-protected storage on their device. Publishing the ledger head hash (it is printed on every audit packet) pins the history. |

Canonical JSON (`CanonicalJson.kt`) is a strict subset of RFC 8785: keys
sorted by UTF-16 code unit, no whitespace, minimal string escaping, integers
only. Signed payloads never contain floating point: mileposts are thousandths
of a mile, coordinates are microdegrees, lengths are sixteenths of an inch.

## Linear referencing

Railroad mileposts are labels, not distances: a "mile" may be 5,250 or 5,310
feet. Each line has a centerline and a calibration table of
`(meters along the line, milepost)` pairs; positions between calibration points
are interpolated, and ends are extrapolated from the nearest pair.

* On the phone, `LinearReferencer` projects a GPS fix onto each segment of the
  centerline in a local plane (longitude scaled by cos latitude), sums lengths
  on the sphere, and maps the distance to a milepost.
* On the server, the same mapping is PL/pgSQL over PostGIS: `tp_mp_at`,
  `tp_distance_at`, `tp_point_at`, `tp_slice` and `tp_locate`. Integration
  tests check that PostGIS and the app agree to within one thousandth of a mile
  and one meter.

Two PostGIS 3.5 geography functions (`ST_LineLocatePoint` with
`use_spheroid = false`, and `ST_LineSubstring` on geography) return skewed
results for long lines, so the SQL functions avoid them; the migration says why.

## Inspection schedule

`InspectionSchedule` turns a segment's class, track type and traffic into a
frequency (§ 213.233(c), § 213.235), counts the inspections that satisfy the
minimum interval, and reports the current period's state: inspected, due, due
soon, overdue (impossible to complete this period, or the previous period was
missed), inspect before use, or never inspected. Missed periods are kept for
the audit packet. See [regulatory-basis.md](regulatory-basis.md#inspection-frequency--213233-and-213235)
for the interval reading.

## Versioning

* `tieplate.version` in `gradle.properties` is the single source of the
  semantic version.
* CI passes its run number as `TIEPLATE_BUILD_NUMBER`; local builds use 0.
* The Android `versionCode` is `MAJOR × 10000 + MINOR × 100 + PATCH`, so
  upgrades always move forward with the version.
* The app's About screen, the server's `/api/v1/version`, the jar manifest and
  every PDF footer show version, build number and commit.

See [RELEASING.md](../RELEASING.md) for tagging a release.
