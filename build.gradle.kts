plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.roborazzi) apply false
    alias(libs.plugins.detekt)
}

// ---------------------------------------------------------------------------
// Versioning
//
//   version      SemVer from gradle.properties (tieplate.version)
//   build number CI run number (TIEPLATE_BUILD_NUMBER), 0 for local builds
//   commit       short git SHA, from GITHUB_SHA in CI or git locally
//   versionCode  MAJOR * 10000 + MINOR * 100 + PATCH, so Android upgrades
//                always move forward with the semantic version
// ---------------------------------------------------------------------------
val tieplateVersion: String = providers.gradleProperty("tieplate.version").get()
require(Regex("""\d+\.\d+\.\d+(-[0-9A-Za-z.]+)?""").matches(tieplateVersion)) {
    "tieplate.version must be MAJOR.MINOR.PATCH[-prerelease], was '$tieplateVersion'"
}
val buildNumber: Int = providers.environmentVariable("TIEPLATE_BUILD_NUMBER").orNull?.toIntOrNull() ?: 0
val gitCommit: String =
    providers.environmentVariable("GITHUB_SHA").orNull?.take(7)
        ?: runCatching {
            providers
                .exec {
                    commandLine("git", "rev-parse", "--short=7", "HEAD")
                    isIgnoreExitValue = true
                }.standardOutput.asText
                .get()
                .trim()
        }.getOrDefault("").ifBlank { "unknown" }

val (major, minor, patch) = tieplateVersion.substringBefore('-').split('.').map { it.toInt() }
val versionCode = major * 10_000 + minor * 100 + patch

allprojects {
    group = "io.github.lobojoel2003.tieplate"
    version = tieplateVersion
}

extra["tieplateVersion"] = tieplateVersion
extra["tieplateBuildNumber"] = buildNumber
extra["tieplateCommit"] = gitCommit
extra["tieplateVersionCode"] = versionCode

tasks.register("printVersion") {
    description = "Prints the version, build number, commit and Android versionCode."
    group = "help"
    val text = "version=$tieplateVersion\nbuildNumber=$buildNumber\ncommit=$gitCommit\nversionCode=$versionCode"
    doLast { println(text) }
}

detekt {
    buildUponDefaultConfig = true
    config.setFrom(files("config/detekt/detekt.yml"))
    source.setFrom(
        files(
            "core/src/main/kotlin",
            "server/src/main/kotlin",
            "app/src/main/java",
        ),
    )
    basePath = rootDir.absolutePath
}
