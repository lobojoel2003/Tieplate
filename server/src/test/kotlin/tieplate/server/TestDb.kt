package tieplate.server

import tieplate.server.db.Db
import java.sql.DriverManager
import java.util.UUID

/**
 * A throwaway database per test class on the PostgreSQL + PostGIS server named by
 * TIEPLATE_TEST_DB_URL. The ledger tables refuse DELETE and TRUNCATE by design,
 * so each test class gets a fresh database instead of cleaning one.
 */
object TestDb {
    private val baseUrl = System.getenv("TIEPLATE_TEST_DB_URL") ?: "jdbc:postgresql://localhost:5432/tieplate"
    private val user = System.getenv("TIEPLATE_TEST_DB_USER") ?: "tieplate"
    private val password = System.getenv("TIEPLATE_TEST_DB_PASSWORD") ?: "tieplate"

    fun config(dbName: String) = ServerConfig(dbUrl = baseUrl.substringBeforeLast('/') + "/" + dbName, dbUser = user, dbPassword = password, dbPoolSize = 4)

    fun create(): Pair<Db, String> {
        val name =
            "tieplate_test_" +
                UUID
                    .randomUUID()
                    .toString()
                    .replace("-", "")
                    .take(12)
        DriverManager.getConnection(baseUrl, user, password).use { it.createStatement().execute("CREATE DATABASE $name") }
        val db = Db.connect(config(name))
        db.migrate()
        return db to name
    }

    fun drop(
        db: Db,
        name: String,
    ) {
        db.close()
        DriverManager.getConnection(baseUrl, user, password).use { it.createStatement().execute("DROP DATABASE IF EXISTS $name WITH (FORCE)") }
    }
}
