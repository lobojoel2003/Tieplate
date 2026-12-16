package tieplate.server

import java.util.Properties

/** Server settings, read from environment variables (see README, "Configuration"). */
data class ServerConfig(
    val port: Int = 8080,
    val host: String = "0.0.0.0",
    val dbUrl: String = "jdbc:postgresql://localhost:5432/tieplate",
    val dbUser: String = "tieplate",
    val dbPassword: String = "tieplate",
    val dbPoolSize: Int = 10,
    /** Seed the fictional demo railroad and demo users on an empty database. */
    val demo: Boolean = false,
    /** Optional first administrator, created on an empty database. */
    val bootstrapAdminUser: String? = null,
    val bootstrapAdminPassword: String? = null,
    val tokenTtlHours: Long = 24L * 30,
    /** Base map tiles for the roadmaster map; blank for the schematic view with no base map. */
    val tileUrl: String = "https://tile.openstreetmap.org/{z}/{x}/{y}.png",
    val tileAttribution: String = "© OpenStreetMap contributors",
    val maxPhotoBytes: Int = 15 * 1024 * 1024,
) {
    companion object {
        fun fromEnv(env: Map<String, String> = System.getenv()): ServerConfig {
            fun s(k: String) = env[k]?.takeIf { it.isNotBlank() }
            val d = ServerConfig()
            return ServerConfig(
                port = s("PORT")?.toInt() ?: s("TIEPLATE_PORT")?.toInt() ?: d.port,
                host = s("TIEPLATE_HOST") ?: d.host,
                dbUrl = s("TIEPLATE_DB_URL") ?: d.dbUrl,
                dbUser = s("TIEPLATE_DB_USER") ?: d.dbUser,
                dbPassword = s("TIEPLATE_DB_PASSWORD") ?: d.dbPassword,
                dbPoolSize = s("TIEPLATE_DB_POOL_SIZE")?.toInt() ?: d.dbPoolSize,
                demo = s("TIEPLATE_DEMO")?.toBooleanStrictOrNull() ?: d.demo,
                bootstrapAdminUser = s("TIEPLATE_ADMIN_USER"),
                bootstrapAdminPassword = s("TIEPLATE_ADMIN_PASSWORD"),
                tokenTtlHours = s("TIEPLATE_TOKEN_TTL_HOURS")?.toLong() ?: d.tokenTtlHours,
                tileUrl = env["TIEPLATE_TILE_URL"] ?: d.tileUrl,
                tileAttribution = env["TIEPLATE_TILE_ATTRIBUTION"] ?: d.tileAttribution,
                maxPhotoBytes = s("TIEPLATE_MAX_PHOTO_BYTES")?.toInt() ?: d.maxPhotoBytes,
            )
        }
    }
}

/** Version, CI build number and commit, written into the jar at build time. */
object BuildInfo {
    private val props =
        Properties().also { p ->
            BuildInfo::class.java.getResourceAsStream("/tieplate/build-info.properties")?.use { p.load(it) }
        }
    val version: String = props.getProperty("version", "dev")
    val buildNumber: String = props.getProperty("buildNumber", "0")
    val commit: String = props.getProperty("commit", "unknown")
    val display: String get() = "$version (build $buildNumber, $commit)"
}
