package tieplate.server.service

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import tieplate.core.ledger.Records
import tieplate.core.ledger.SignedRecord
import tieplate.core.part213.DueState
import tieplate.core.record.RecordKind
import tieplate.core.record.ReferenceData
import tieplate.core.state.OpenDefect
import tieplate.core.state.SegmentStatus
import tieplate.core.state.TrackState
import tieplate.core.units.Milepost
import tieplate.server.db.Db
import tieplate.server.db.Reference
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

@Serializable
data class Summary(
    val overdue: Int,
    val dueSoon: Int,
    val due: Int,
    val beforeUse: Int,
    val ok: Int,
    val openDefects: Int,
    val slowOrders: Int,
    val inspectionsLast7Days: Int,
    val records: Int,
)

@Serializable
data class RailroadState(
    val today: String,
    val railroad: String,
    val segments: List<SegmentStatus>,
    val openDefects: List<OpenDefect>,
    val summary: Summary,
)

@Serializable
data class InspectionSummary(
    val recordId: String,
    val seq: Long,
    val date: String,
    val lineName: String,
    val trackName: String,
    val trackClass: String,
    val type: String,
    val fromMp: Long,
    val toMp: Long,
    val inspector: String,
    val deviations: Int,
    val amendments: Int,
    val signedAt: String,
    val receivedAt: String,
    val notes: List<String>,
)

/** Current railroad state derived from the ledger with the shared core rules. */
class StateService(
    private val db: Db,
    private val ledger: LedgerService,
    private val clock: Clock,
) {
    fun reference(railroadId: UUID): ReferenceData = db.tx { Reference.load(this, railroadId) }

    fun today(ref: ReferenceData): LocalDate = LocalDate.now(clock.withZone(ZoneId.of(ref.railroad.timezone)))

    fun state(railroadId: UUID): RailroadState {
        val ref = reference(railroadId)
        val records = ledger.all(railroadId).map { it.record }
        return state(ref, records)
    }

    fun state(
        ref: ReferenceData,
        records: List<SignedRecord>,
    ): RailroadState {
        val today = today(ref)
        val statuses = TrackState.segmentStatuses(ref, records, today)
        val open = TrackState.openDefects(records)
        val week = today.minusDays(6)
        val summary =
            Summary(
                overdue = statuses.count { it.worst == DueState.OVERDUE || it.worst == DueState.NEVER },
                dueSoon = statuses.count { it.worst == DueState.DUE_SOON },
                due = statuses.count { it.worst == DueState.DUE },
                beforeUse = statuses.count { it.worst == DueState.BEFORE_USE },
                ok = statuses.count { it.worst == DueState.OK },
                openDefects = open.size,
                slowOrders = open.count { it.isSlowOrder },
                inspectionsLast7Days = TrackState.inspections(records).count { !LocalDate.parse(it.second.date).isBefore(week) },
                records = records.size,
            )
        return RailroadState(today.toString(), ref.railroad.name, statuses, open, summary)
    }

    fun inspections(
        railroadId: UUID,
        from: LocalDate?,
        to: LocalDate?,
    ): List<InspectionSummary> {
        val stored = ledger.all(railroadId)
        val amendments = TrackState.amendmentsByRecord(stored.map { it.record })
        return stored
            .filter { it.record.kind == RecordKind.INSPECTION }
            .mapNotNull { s ->
                val p = Records.inspectionOf(s.record)
                val d = LocalDate.parse(p.date)
                if ((from != null && d.isBefore(from)) || (to != null && d.isAfter(to))) return@mapNotNull null
                InspectionSummary(
                    s.record.recordId,
                    s.seq,
                    p.date,
                    p.lineName,
                    p.trackName,
                    p.trackClass.label,
                    p.type.label,
                    p.fromMp,
                    p.toMp,
                    p.inspector.name,
                    p.deviations.size,
                    amendments[s.record.recordId]?.size ?: 0,
                    s.record.signedAt,
                    s.receivedAt,
                    Compliance.notes(s.record, p),
                )
            }.sortedWith(compareByDescending<InspectionSummary> { it.date }.thenByDescending { it.seq })
    }

    /** GeoJSON for the roadmaster map. Geometry comes from the PostGIS linear-referencing functions. */
    fun map(railroadId: UUID): JsonObject {
        val st = state(railroadId)
        val byId = st.segments.associateBy { it.segment.id }
        val features = ArrayList<JsonObject>()
        db.tx {
            query("SELECT id, name, ST_AsGeoJSON(geom, 6) FROM line WHERE railroad_id = ?", railroadId) {
                feature(it.getString(3)) {
                    put("kind", "line")
                    put("id", it.getString(1))
                    put("name", it.getString(2))
                }
            }.let(features::addAll)
            query(
                // Sidings and yard tracks share the main line's centerline; draw them offset to its left so both show.
                """SELECT id, ST_AsGeoJSON(CASE WHEN track_type = 'MAIN' THEN tp_slice(line_id, from_mp, to_mp)
                       ELSE ST_Transform(ST_OffsetCurve(ST_Transform(tp_slice(line_id, from_mp, to_mp), 3857), 70), 4326) END, 6)
                   FROM track_segment WHERE railroad_id = ? ORDER BY sort_order""",
                railroadId,
            ) { rs ->
                val s = byId[rs.getString(1)] ?: return@query null
                feature(rs.getString(2)) {
                    put("kind", "segment")
                    put("id", s.segment.id)
                    put("name", s.segment.name)
                    put("track", s.segment.trackName)
                    put("trackType", s.segment.trackType.label)
                    put("trackClass", s.segment.trackClass.label)
                    put("fromMp", Milepost(s.segment.fromMp).format(2))
                    put("toMp", Milepost(s.segment.toMp).format(2))
                    put("state", s.worst.name)
                    put("stateLabel", s.worst.label)
                    put("frequency", s.track.frequency.label)
                    put("dueBy", s.track.dueBy)
                    put("lastInspected", s.track.lastInspected)
                    put("note", s.track.note)
                }
            }.filterNotNull().let(features::addAll)
            val openIds = st.openDefects.associateBy { it.deviation.id }
            query(
                """SELECT d.id, ST_AsGeoJSON(d.geom, 6),
                          CASE WHEN d.limits_from_mp IS NOT NULL AND d.freight_mph IS NOT NULL
                               THEN ST_AsGeoJSON(tp_slice(d.line_id, d.limits_from_mp, d.limits_to_mp), 6) END
                   FROM open_deviation d JOIN inspection i ON i.record_id = d.record_id
                   WHERE i.railroad_id = ?""",
                railroadId,
            ) { rs ->
                val o = openIds[rs.getString(1)] ?: return@query emptyList()
                val props: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit = {
                    put("id", o.deviation.id)
                    put("recordId", o.recordId)
                    put("title", o.deviation.title)
                    put("cfr", o.deviation.cfr)
                    put("milepost", Milepost(o.deviation.milepost).format(2))
                    put("remedy", o.deviation.remedy.description)
                    put("mph", o.deviation.remedy.freightMph)
                    put("found", o.inspectionDate)
                    put("inspector", o.inspector)
                }
                listOfNotNull(
                    rs.getString(2)?.let { g ->
                        feature(g) {
                            put("kind", "defect")
                            props()
                        }
                    },
                    rs.getString(3)?.let { g ->
                        feature(g) {
                            put("kind", "slow_order")
                            props()
                        }
                    },
                )
            }.flatten().let(features::addAll)
            query(
                """SELECT l.id, m, ST_AsGeoJSON(tp_point_at(l.id, m * 1000), 6),
                          CASE WHEN l.id = (SELECT id FROM line WHERE railroad_id = l.railroad_id ORDER BY ST_Length(geom::geography) DESC LIMIT 1)
                               THEN 'MP ' || m
                               ELSE regexp_replace(l.name, '([A-Za-z])[A-Za-z]*\s*', '\1', 'g') || ' ' || m END AS label
                   FROM line l
                   CROSS JOIN LATERAL generate_series(
                       ceil(tp_mp_at(l.id, 0) / 1000.0)::int,
                       floor(tp_mp_at(l.id, ST_Length(l.geom::geography, false)) / 1000.0)::int) AS m
                   WHERE l.railroad_id = ?
                     AND (m > 0 OR l.id = (SELECT id FROM line WHERE railroad_id = l.railroad_id ORDER BY ST_Length(geom::geography) DESC LIMIT 1))""",
                railroadId,
            ) { rs ->
                feature(rs.getString(3)) {
                    put("kind", "milepost")
                    put("line", rs.getString(1))
                    put("label", rs.getString(4))
                }
            }.let(features::addAll)
        }
        return buildJsonObject {
            put("type", "FeatureCollection")
            put("features", JsonArray(features))
            putJsonObject("summary") {
                put("today", st.today)
                put("railroad", st.railroad)
            }
        }
    }

    private fun feature(
        geometry: String,
        props: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit,
    ): JsonObject =
        buildJsonObject {
            put("type", "Feature")
            put("geometry", Records.json.parseToJsonElement(geometry))
            put("properties", buildJsonObject(props))
        }
}
