package tieplate.server.db

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import org.flywaydb.core.Flyway
import tieplate.server.ServerConfig
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.Timestamp
import java.sql.Types
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import javax.sql.DataSource

/** A thin JDBC layer: explicit SQL, one transaction per call. */
class Db(
    val dataSource: DataSource,
) : AutoCloseable {
    fun <T> tx(block: Tx.() -> T): T =
        dataSource.connection.use { c ->
            c.autoCommit = false
            try {
                val result = Tx(c).block()
                c.commit()
                result
            } catch (t: Throwable) {
                c.rollback()
                throw t
            }
        }

    fun migrate() {
        Flyway
            .configure()
            .dataSource(dataSource)
            .locations("classpath:db/migration")
            .load()
            .migrate()
    }

    override fun close() {
        (dataSource as? AutoCloseable)?.close()
    }

    companion object {
        fun connect(cfg: ServerConfig): Db {
            val hc =
                HikariConfig().apply {
                    jdbcUrl = cfg.dbUrl
                    username = cfg.dbUser
                    password = cfg.dbPassword
                    maximumPoolSize = cfg.dbPoolSize
                    poolName = "tieplate"
                    isAutoCommit = true
                }
            return Db(HikariDataSource(hc))
        }
    }
}

/** A JSON value bound as jsonb. */
@JvmInline
value class Jsonb(
    val text: String,
)

class Tx(
    val connection: Connection,
) {
    fun update(
        sql: String,
        vararg args: Any?,
    ): Int = prepare(sql, args).use { it.executeUpdate() }

    fun <T> query(
        sql: String,
        vararg args: Any?,
        map: (ResultSet) -> T,
    ): List<T> =
        prepare(sql, args).use { ps ->
            ps.executeQuery().use { rs ->
                val out = ArrayList<T>()
                while (rs.next()) out += map(rs)
                out
            }
        }

    fun <T> one(
        sql: String,
        vararg args: Any?,
        map: (ResultSet) -> T,
    ): T? = query(sql, *args, map = map).firstOrNull()

    private fun prepare(
        sql: String,
        args: Array<out Any?>,
    ): PreparedStatement {
        val ps = connection.prepareStatement(sql)
        args.forEachIndexed { i, a -> bind(ps, i + 1, a) }
        return ps
    }

    private fun bind(
        ps: PreparedStatement,
        i: Int,
        a: Any?,
    ) {
        when (a) {
            null -> {
                ps.setNull(i, Types.NULL)
            }

            is String -> {
                ps.setString(i, a)
            }

            is Int -> {
                ps.setInt(i, a)
            }

            is Long -> {
                ps.setLong(i, a)
            }

            is Double -> {
                ps.setDouble(i, a)
            }

            is Boolean -> {
                ps.setBoolean(i, a)
            }

            is UUID -> {
                ps.setObject(i, a)
            }

            is Instant -> {
                ps.setTimestamp(i, Timestamp.from(a))
            }

            is LocalDate -> {
                ps.setObject(i, a)
            }

            is ByteArray -> {
                ps.setBytes(i, a)
            }

            is Jsonb -> {
                ps.setObject(
                    i,
                    org.postgresql.util.PGobject().apply {
                        type = "jsonb"
                        value = a.text
                    },
                )
            }

            is List<*> -> {
                ps.setArray(i, connection.createArrayOf("text", a.map { it?.toString() }.toTypedArray()))
            }

            else -> {
                error("Cannot bind ${a::class}")
            }
        }
    }
}

fun ResultSet.uuid(col: String): UUID = getObject(col, UUID::class.java)

fun ResultSet.instant(col: String): Instant = getTimestamp(col).toInstant()

fun ResultSet.instantOrNull(col: String): Instant? = getTimestamp(col)?.toInstant()

fun ResultSet.date(col: String): LocalDate = getObject(col, LocalDate::class.java)

fun ResultSet.longOrNull(col: String): Long? = getLong(col).let { if (wasNull()) null else it }

fun ResultSet.intOrNull(col: String): Int? = getInt(col).let { if (wasNull()) null else it }

fun ResultSet.strings(col: String): List<String> = (getArray(col)?.array as? Array<*>)?.map { it.toString() } ?: emptyList()
