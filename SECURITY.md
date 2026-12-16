# Security policy

Tieplate holds records a railroad must be able to defend to a federal
regulator, so integrity problems are security problems: a way to change, hide,
backdate or forge a record, to sign as someone else, or to make the ledger
check pass when it should fail.

## Reporting

Please report vulnerabilities privately through
[GitHub security advisories](https://github.com/lobojoel2003/Tieplate/security/advisories/new),
not in a public issue. Include what you found, how to reproduce it, and the
version (`/api/v1/version`, or Settings in the app).

You can expect an acknowledgement within a week. Fixes are released as patch
versions and noted in the changelog.

## Supported versions

The latest minor release receives security fixes.

## Operating a server safely

* Serve it over HTTPS only; the Android app refuses plain HTTP to anything but
  the emulator host and localhost.
* Use a strong database password and keep PostgreSQL off the public internet.
* Run `tieplate-server verify` on a schedule and alert on failure.
* Revoke the key of a lost or stolen device (`POST /api/v1/admin/keys/{keyId}/revoke`)
  and deactivate users who leave.
