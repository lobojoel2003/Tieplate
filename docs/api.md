# Server API

All endpoints are under `/api/v1` and speak JSON. Except where noted they need
`Authorization: Bearer <token>` from `POST /auth/login`. The request and
response types are defined once, in
[`core/.../api/ApiModels.kt`](../core/src/main/kotlin/tieplate/core/api/ApiModels.kt),
and shared by the server and the Android app.

| Method | Path | Who | What |
| --- | --- | --- | --- |
| GET | `/healthz` | anyone | `ok` when the database answers |
| GET | `/api/v1/version` | anyone | Version, build number, commit, Part 213 catalog version |
| GET | `/api/v1/web-config` | anyone | Map tile settings for the dashboard |
| POST | `/api/v1/auth/login` | anyone | `{username, password}` → `{token, expiresAt, user}`. Ten failures in 15 minutes lock a username and address out for the rest of the window. |
| POST | `/api/v1/auth/logout` | user | Revokes the token |
| GET | `/api/v1/me` | user | The signed-in user |
| POST | `/api/v1/keys` | user | `{deviceId, publicKey}` (base64 Ed25519) registers this device's signing key |
| GET | `/api/v1/reference` | user | Railroad, lines with calibration, segments |
| GET | `/api/v1/catalog` | user | The Part 213 defect list |
| POST | `/api/v1/records` | user | `{records: [SignedRecord]}` in device order. `200` with receipts, or `409` with the receipts so far and the reason the next record was refused. Re-sending a stored record returns its original receipt. |
| GET | `/api/v1/records?after=SEQ&limit=N` | user | Ledger entries after a sequence number, each with the record exactly as signed |
| GET | `/api/v1/records/{id}` | user | One record, its verification result, amendments, repairs and 213.241 notes |
| GET | `/api/v1/state` | user | Segment schedule status, open defects and slow orders, summary counts |
| GET | `/api/v1/map` | user | GeoJSON: lines, segments coloured by status, open defects, slow order limits, milepost ticks |
| GET | `/api/v1/inspections?from=&to=` | user | Inspection summaries |
| GET | `/api/v1/ledger/verify` | user | Recomputes the chain, every record hash and signature, and every device chain |
| PUT | `/api/v1/photos/{sha256}` | user | Upload a photo; the body must hash to the id |
| GET | `/api/v1/photos/{sha256}` | user | Download a photo |
| GET | `/api/v1/exports/audit.pdf?from=&to=` | user | Audit packet: verification, frequency check, open defects, every record with its amendments |
| GET | `/api/v1/exports/records/{id}.pdf` | user | One inspection record |
| GET | `/api/v1/exports/inspections.csv?from=&to=` | user | One row per inspection |
| GET | `/api/v1/exports/defects.csv?from=&to=` | user | One row per deviation, with open/closed status |
| GET | `/api/v1/admin/users` | roadmaster, admin | Users of the railroad |
| POST | `/api/v1/admin/users` | admin | Create a user (passwords: 10 to 256 characters) |
| POST | `/api/v1/admin/users/{id}/deactivate` | admin | Deactivate a user and revoke their tokens |
| POST | `/api/v1/admin/keys/{keyId}/revoke` | admin | Revoke a lost device's key; records it signed before revocation stay valid |
| PUT | `/api/v1/admin/reference` | admin | Replace lines and segments |

## Signed record

```json
{
  "schema": 1,
  "recordId": "1f0c…",
  "kind": "INSPECTION",
  "railroadId": "6f1d…",
  "authorId": "2b9a…",
  "authorName": "Sam Ortega",
  "keyId": "d81c98fb1d9dc4ed",
  "deviceId": "android-5c2e…",
  "deviceSeq": 7,
  "prevDeviceHash": "33bb…",
  "signedAt": "2026-12-01T20:08:00Z",
  "payload": { "id": "1f0c…", "date": "2026-12-01", "deviations": [ … ] },
  "payloadHash": "b3f1…",
  "recordHash": "7873…",
  "signature": "base64…"
}
```

`kind` is `INSPECTION`, `AMENDMENT` or `REMEDIATION`; the payload classes are
in [`Records.kt`](../core/src/main/kotlin/tieplate/core/record/Records.kt).
