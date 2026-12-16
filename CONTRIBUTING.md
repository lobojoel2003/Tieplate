# Contributing to Tieplate

Thank you for helping. Tieplate is used to keep records that federal
regulations require, so correctness matters more than speed.

## Ways to help

* **Check the rules.** If you work in track, compare
  [docs/regulatory-basis.md](docs/regulatory-basis.md) and `core/.../part213`
  with the regulation and your railroad's practice. The § 213.113(c) rail defect
  table especially needs a second pair of eyes.
* **Report problems** with the issue templates. For security problems, see
  [SECURITY.md](SECURITY.md) instead.
* **Send code.** Small, focused pull requests are easiest to review.

## Development

```bash
./gradlew :core:test
./gradlew :server:test -Ptieplate.skipAndroid=true   # needs PostgreSQL + PostGIS on localhost:5432
./gradlew :app:testDebugUnitTest :app:lintDebug
./gradlew detekt
```

CI also runs [ktlint](https://pinterest.github.io/ktlint/) 1.8.0 with the
settings in `.editorconfig`; run `ktlint -F` before you push.

## Rules for changes

* **Records are forever.** Never change how an existing record is hashed or
  signed. A new record format gets a new `schema` number, and old records must
  still verify.
* **Never reuse a defect code.** Codes are stored in signed records.
* **Cite the regulation.** Any change to a limit, a schedule or a remedial
  action names the section and is reflected in `docs/regulatory-basis.md`.
  Bump `DefectCatalog.VERSION` and add a changelog entry.
* **Append-only stays append-only.** Do not add UPDATE or DELETE paths for
  records, amendments, repairs, photos or the ledger.
* **Tests.** Add a test for every rule and every bug fix. UI changes should
  re-record the Roborazzi screenshots (`./gradlew :app:recordRoborazziDebug`).

By contributing you agree that your contribution is licensed under the
AGPL-3.0, like the rest of the project.
