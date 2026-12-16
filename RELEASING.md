# Releasing Tieplate

## Version numbers

* **Version**: `tieplate.version` in `gradle.properties`, [SemVer](https://semver.org).
  Bump MAJOR when a record, API or database change is incompatible, MINOR for
  new features, PATCH for fixes.
* **Build number**: the GitHub Actions run number (`TIEPLATE_BUILD_NUMBER`);
  local builds are build 0.
* **Android versionCode**: `MAJOR × 10000 + MINOR × 100 + PATCH`.
* **Commit**: the short SHA. Version, build number and commit appear in the
  app's Settings screen, at `/api/v1/version`, in the server jar manifest and
  in every PDF footer.

`./gradlew printVersion` prints all four.

## Cutting a release

1. Update `tieplate.version` in `gradle.properties`.
2. Move the `[Unreleased]` notes in `CHANGELOG.md` under a new
   `## [X.Y.Z] - YYYY-MM-DD` heading and update the links at the bottom.
3. If the Part 213 rules changed, bump `DefectCatalog.VERSION`.
4. Merge to `main`.

That is all. On every push to `main` the [release workflow](.github/workflows/release.yml)
reads the version; when no tag `vX.Y.Z` exists for it yet, it runs the tests,
builds and signs the APK and app bundle, packages the server, pushes the
container image to `ghcr.io/<owner>/tieplate-server` (tags `X.Y.Z`, `X.Y` and
`latest`), and only then creates the tag and the GitHub release with
`SHA256SUMS`. A push to `main` without a version bump releases nothing.

You can also release by pushing the tag yourself:

```bash
git tag -a vX.Y.Z -m "Tieplate X.Y.Z"
git push origin vX.Y.Z
```

The workflow refuses a tag that does not match `gradle.properties`, and a
version with no section in `CHANGELOG.md`. To rebuild an existing release, run
the workflow by hand (Actions → Release → Run workflow) with its tag.

## Android signing

Android only installs an update signed with the same key as the installed app,
so releases should use one permanent key. Create it once and keep a backup
somewhere safe:

```bash
keytool -genkeypair -v -keystore tieplate-release.jks -alias tieplate \
  -keyalg RSA -keysize 4096 -validity 10000
base64 -w0 tieplate-release.jks > tieplate-release.jks.b64
```

Then add these repository secrets (Settings → Secrets and variables → Actions):

| Secret | Value |
| --- | --- |
| `TIEPLATE_KEYSTORE_BASE64` | contents of `tieplate-release.jks.b64` |
| `TIEPLATE_KEYSTORE_PASSWORD` | keystore password |
| `TIEPLATE_KEY_ALIAS` | `tieplate` |
| `TIEPLATE_KEY_PASSWORD` | key password (if different from the keystore password) |

Until these secrets exist, the workflow signs each release with a key made for
that build only and says so in the release notes. Such an APK installs, but the
next release signed with a different key needs an uninstall first.

For local release builds, put the same values in an untracked
`keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`)
or in the `TIEPLATE_KEYSTORE_*` environment variables.
