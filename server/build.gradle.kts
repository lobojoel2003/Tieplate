import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    application
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        freeCompilerArgs.add("-Xjdk-release=17")
    }
}

application {
    applicationName = "tieplate-server"
    mainClass.set("tieplate.server.MainKt")
    applicationDefaultJvmArgs = listOf("-XX:+UseG1GC", "-XX:MaxRAMPercentage=75")
}

val buildNumber = rootProject.extra["tieplateBuildNumber"] as Int
val commit = rootProject.extra["tieplateCommit"] as String

// Version information baked into the server so /api/v1/version and every PDF can state it.
val writeBuildInfo by tasks.registering(WriteProperties::class) {
    destinationFile.set(layout.buildDirectory.file("generated/buildinfo/tieplate/build-info.properties"))
    property("version", project.version.toString())
    property("buildNumber", buildNumber.toString())
    property("commit", commit)
}
sourceSets.main {
    resources.srcDir(
        writeBuildInfo.map {
            it.destinationFile
                .get()
                .asFile.parentFile.parentFile
        },
    )
}

dependencies {
    implementation(project(":core"))
    implementation(libs.bouncycastle)
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.netty)
    implementation(libs.ktor.server.content.negotiation)
    implementation(libs.ktor.server.status.pages)
    implementation(libs.ktor.server.auth)
    implementation(libs.ktor.server.call.logging)
    implementation(libs.ktor.server.default.headers)
    implementation(libs.ktor.server.compression)
    implementation(libs.ktor.serialization.json)
    implementation(libs.flyway.core)
    implementation(libs.flyway.postgresql)
    implementation(libs.postgresql)
    implementation(libs.hikari)
    implementation(libs.logback)
    implementation(libs.pdfbox)

    testImplementation(kotlin("test"))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.ktor.server.test.host)
    testImplementation(libs.ktor.client.content.negotiation)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
    // Integration tests need PostgreSQL with PostGIS; CI provides one as a service container.
    environment("TIEPLATE_TEST_DB_URL", System.getenv("TIEPLATE_TEST_DB_URL") ?: "jdbc:postgresql://localhost:5432/tieplate")
    environment("TIEPLATE_TEST_DB_USER", System.getenv("TIEPLATE_TEST_DB_USER") ?: "tieplate")
    environment("TIEPLATE_TEST_DB_PASSWORD", System.getenv("TIEPLATE_TEST_DB_PASSWORD") ?: "tieplate")
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

tasks.named<Jar>("jar") {
    manifest {
        attributes(
            "Implementation-Title" to "Tieplate server",
            "Implementation-Version" to project.version,
            "Build-Number" to buildNumber,
            "Build-Commit" to commit,
        )
    }
}
