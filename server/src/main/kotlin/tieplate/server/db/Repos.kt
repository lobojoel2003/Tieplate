package tieplate.server.db

import tieplate.core.api.Role
import tieplate.core.ledger.Ed25519
import tieplate.core.ledger.Hashing
import tieplate.core.lrs.CalibrationPoint
import tieplate.core.lrs.GeoPoint
import tieplate.core.lrs.LineGeometry
import tieplate.core.part213.DefectCatalog
import tieplate.core.part213.TrackClass
import tieplate.core.part213.TrackType
import tieplate.core.record.Railroad
import tieplate.core.record.ReferenceData
import tieplate.core.record.TrackSegment
import tieplate.core.units.Milepost
import tieplate.server.auth.Passwords
import java.security.SecureRandom
import java.sql.ResultSet
import java.time.Instant
import java.util.Base64
import java.util.UUID

data class User(
    val id: UUID,
    val railroadId: UUID,
    val username: String,
    val displayName: String,
    val role: Role,
    val qualification: String?,
    val active: Boolean,
)

data class AuthorKey(
    val keyId: String,
    val userId: UUID,
    val deviceId: String,
    val publicKey: ByteArray,
    val registeredAt: Instant,
    val revokedAt: Instant?,
)

class ConflictException(
    message: String,
) : RuntimeException(message)

class NotFoundException(
    message: String,
) : RuntimeException(message)

class ForbiddenException(
    message: String,
) : RuntimeException(message)

class BadRequestException(
    message: String,
) : RuntimeException(message)

object Railroads {
    fun insert(
        tx: Tx,
        r: Railroad,
    ) {
        tx.update(
            "INSERT INTO railroad (id, name, reporting_mark, timezone, records_location) VALUES (?, ?, ?, ?, ?)",
            UUID.fromString(r.id),
            r.name,
            r.reportingMark,
            r.timezone,
            r.recordsLocation,
        )
    }

    fun get(
        tx: Tx,
        id: UUID,
    ): Railroad? = tx.one("SELECT * FROM railroad WHERE id = ?", id, map = ::map)

    fun all(tx: Tx): List<Railroad> = tx.query("SELECT * FROM railroad ORDER BY created_at", map = ::map)

    private fun map(rs: ResultSet) =
        Railroad(
            rs.getString("id"),
            rs.getString("name"),
            rs.getString("reporting_mark"),
            rs.getString("timezone"),
            rs.getString("records_location"),
        )
}

object Users {
    fun create(
        tx: Tx,
        railroadId: UUID,
        username: String,
        displayName: String,
        role: Role,
        password: String,
        qualification: String? = null,
        id: UUID = UUID.randomUUID(),
    ): User {
        Passwords.problem(password)?.let { throw BadRequestException(it) }
        require(Regex("[a-z0-9._-]{3,64}").matches(username)) { "Usernames are 3–64 characters: a–z, 0–9, dot, dash, underscore" }
        if (tx.one("SELECT 1 FROM app_user WHERE username = ?", username) { 1 } != null) {
            throw ConflictException("Username $username is taken")
        }
        tx.update(
            "INSERT INTO app_user (id, railroad_id, username, display_name, role, qualification, password_hash) VALUES (?, ?, ?, ?, ?, ?, ?)",
            id,
            railroadId,
            username,
            displayName,
            role.name,
            qualification,
            Passwords.hash(password),
        )
        return User(id, railroadId, username, displayName, role, qualification, true)
    }

    fun byId(
        tx: Tx,
        id: UUID,
    ): User? = tx.one("SELECT * FROM app_user WHERE id = ?", id, map = ::map)

    fun byRailroad(
        tx: Tx,
        railroadId: UUID,
    ): List<User> = tx.query("SELECT * FROM app_user WHERE railroad_id = ? ORDER BY display_name", railroadId, map = ::map)

    /** Returns the user when the password matches an active account. */
    fun authenticate(
        tx: Tx,
        username: String,
        password: String,
    ): User? {
        val row = tx.one("SELECT * FROM app_user WHERE username = ?", username.trim().lowercase()) { map(it) to it.getString("password_hash") }
        if (row == null) {
            // Spend the same time as a real check so usernames cannot be probed by timing.
            Passwords.verify(password, DUMMY_HASH)
            return null
        }
        val (user, hash) = row
        return if (user.active && Passwords.verify(password, hash)) user else null
    }

    fun setActive(
        tx: Tx,
        id: UUID,
        active: Boolean,
    ) {
        tx.update("UPDATE app_user SET active = ? WHERE id = ?", active, id)
        if (!active) tx.update("UPDATE api_token SET revoked_at = now() WHERE user_id = ? AND revoked_at IS NULL", id)
    }

    fun count(tx: Tx): Long = tx.one("SELECT count(*) FROM app_user") { it.getLong(1) } ?: 0

    private val DUMMY_HASH: String by lazy { Passwords.hash("tieplate-dummy-password") }

    private fun map(rs: ResultSet) =
        User(
            rs.uuid("id"),
            rs.uuid("railroad_id"),
            rs.getString("username"),
            rs.getString("display_name"),
            Role.valueOf(rs.getString("role")),
            rs.getString("qualification"),
            rs.getBoolean("active"),
        )
}

object Tokens {
    private val random = SecureRandom()

    /** Issues a bearer token. Only its SHA-256 is stored. */
    fun issue(
        tx: Tx,
        userId: UUID,
        ttlHours: Long,
        now: Instant,
    ): Pair<String, Instant> {
        val raw = ByteArray(32).also(random::nextBytes)
        val token = "tp_" + Base64.getUrlEncoder().withoutPadding().encodeToString(raw)
        val expires = now.plusSeconds(ttlHours * 3600)
        tx.update("INSERT INTO api_token (token_hash, user_id, created_at, expires_at) VALUES (?, ?, ?, ?)", Hashing.sha256Hex(token), userId, now, expires)
        return token to expires
    }

    fun authenticate(
        tx: Tx,
        token: String,
        now: Instant,
    ): User? {
        val userId =
            tx.one(
                "SELECT user_id FROM api_token WHERE token_hash = ? AND revoked_at IS NULL AND expires_at > ?",
                Hashing.sha256Hex(token),
                now,
            ) { it.uuid("user_id") } ?: return null
        return Users.byId(tx, userId)?.takeIf { it.active }
    }

    fun revoke(
        tx: Tx,
        token: String,
    ) {
        tx.update("UPDATE api_token SET revoked_at = now() WHERE token_hash = ? AND revoked_at IS NULL", Hashing.sha256Hex(token))
    }
}

object Keys {
    /** Registers [publicKey] for [userId]. Registering the same key again for the same user is a no-op. */
    fun register(
        tx: Tx,
        userId: UUID,
        deviceId: String,
        publicKey: ByteArray,
    ): AuthorKey {
        if (publicKey.size != 32) throw BadRequestException("Ed25519 public keys are 32 bytes")
        val keyId = Ed25519.keyId(publicKey)
        find(tx, keyId)?.let {
            if (it.userId != userId) throw ConflictException("This key belongs to another user")
            return it
        }
        tx.update("INSERT INTO author_key (key_id, user_id, device_id, public_key) VALUES (?, ?, ?, ?)", keyId, userId, deviceId, publicKey)
        return find(tx, keyId)!!
    }

    fun find(
        tx: Tx,
        keyId: String,
    ): AuthorKey? = tx.one("SELECT * FROM author_key WHERE key_id = ?", keyId, map = ::map)

    fun forUser(
        tx: Tx,
        userId: UUID,
    ): List<AuthorKey> = tx.query("SELECT * FROM author_key WHERE user_id = ? ORDER BY registered_at", userId, map = ::map)

    fun all(tx: Tx): Map<String, ByteArray> = tx.query("SELECT key_id, public_key FROM author_key") { it.getString(1) to it.getBytes(2) }.toMap()

    fun revoke(
        tx: Tx,
        keyId: String,
    ) {
        tx.update("UPDATE author_key SET revoked_at = now() WHERE key_id = ? AND revoked_at IS NULL", keyId)
    }

    private fun map(rs: ResultSet) =
        AuthorKey(
            rs.getString("key_id"),
            rs.uuid("user_id"),
            rs.getString("device_id"),
            rs.getBytes("public_key"),
            rs.instant("registered_at"),
            rs.instantOrNull("revoked_at"),
        )
}

object Reference {
    fun load(
        tx: Tx,
        railroadId: UUID,
    ): ReferenceData {
        val railroad = Railroads.get(tx, railroadId) ?: throw NotFoundException("Railroad $railroadId")
        val calibration =
            tx
                .query(
                    """SELECT c.line_id, c.distance_m, c.milepost
                       FROM line_calibration c JOIN line l ON l.id = c.line_id
                       WHERE l.railroad_id = ? ORDER BY c.distance_m""",
                    railroadId,
                ) { it.getString(1) to CalibrationPoint(it.getDouble(2), Milepost(it.getLong(3))) }
                .groupBy({ it.first }, { it.second })
        val lines =
            tx.query(
                "SELECT id, name, ST_AsText(geom) AS wkt FROM line WHERE railroad_id = ? ORDER BY name",
                railroadId,
            ) { LineGeometry(it.getString("id"), it.getString("name"), parseWkt(it.getString("wkt")), calibration[it.getString("id")].orEmpty()) }
        val segments =
            tx.query("SELECT * FROM track_segment WHERE railroad_id = ? ORDER BY sort_order, line_id, track_name, from_mp", railroadId) {
                TrackSegment(
                    it.getString("id"),
                    it.getString("line_id"),
                    it.getString("name"),
                    it.getString("track_name"),
                    TrackType.valueOf(it.getString("track_type")),
                    TrackClass.valueOf(it.getString("track_class")),
                    it.getLong("from_mp"),
                    it.getLong("to_mp"),
                    it.getBoolean("passenger_or_heavy"),
                    it.getBoolean("used_less_than_weekly"),
                    it.getInt("turnouts"),
                )
            }
        return ReferenceData(railroad, lines, segments, DefectCatalog.VERSION)
    }

    /** Inserts or replaces lines and segments. Existing inspection records keep the ids they reference. */
    fun save(
        tx: Tx,
        railroadId: UUID,
        lines: List<LineGeometry>,
        segments: List<TrackSegment>,
    ) {
        for (l in lines) {
            val wkt = "LINESTRING(" + l.points.joinToString(",") { "${it.lon} ${it.lat}" } + ")"
            tx.update(
                """INSERT INTO line (id, railroad_id, name, geom) VALUES (?, ?, ?, ST_GeomFromText(?, 4326))
                   ON CONFLICT (id) DO UPDATE SET name = excluded.name, geom = excluded.geom""",
                l.id,
                railroadId,
                l.name,
                wkt,
            )
            tx.update("DELETE FROM line_calibration WHERE line_id = ?", l.id)
            l.calibration.forEach { c ->
                tx.update("INSERT INTO line_calibration (line_id, distance_m, milepost) VALUES (?, ?, ?)", l.id, c.distanceMeters, c.milepost.thousandths)
            }
        }
        segments.forEachIndexed { i, s ->
            tx.update(
                """INSERT INTO track_segment (id, railroad_id, line_id, name, track_name, track_type, track_class, from_mp, to_mp,
                       passenger_or_heavy, used_less_than_weekly, turnouts, sort_order)
                   VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                   ON CONFLICT (id) DO UPDATE SET line_id = excluded.line_id, name = excluded.name, track_name = excluded.track_name,
                       track_type = excluded.track_type, track_class = excluded.track_class, from_mp = excluded.from_mp, to_mp = excluded.to_mp,
                       passenger_or_heavy = excluded.passenger_or_heavy, used_less_than_weekly = excluded.used_less_than_weekly,
                       turnouts = excluded.turnouts, sort_order = excluded.sort_order""",
                s.id,
                railroadId,
                s.lineId,
                s.name,
                s.trackName,
                s.trackType.name,
                s.trackClass.name,
                s.fromMp,
                s.toMp,
                s.passengerOrHeavyTonnage,
                s.usedLessThanWeekly,
                s.turnouts,
                i,
            )
        }
    }

    private fun parseWkt(wkt: String): List<GeoPoint> =
        wkt.substringAfter('(').substringBeforeLast(')').split(',').map { pair ->
            val (lon, lat) = pair.trim().split(' ').map { it.toDouble() }
            GeoPoint(lat, lon)
        }
}
