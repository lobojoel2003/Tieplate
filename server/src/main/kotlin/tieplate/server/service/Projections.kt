package tieplate.server.service

import tieplate.core.ledger.Records
import tieplate.core.ledger.SignedRecord
import tieplate.core.record.RecordKind
import tieplate.server.db.Tx
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/** Writes the queryable read model for a record in the same transaction as its ledger entry. */
object Projections {
    fun write(
        tx: Tx,
        r: SignedRecord,
        receivedAt: Instant,
    ) {
        when (r.kind) {
            RecordKind.INSPECTION -> {
                inspection(tx, r, receivedAt)
            }

            RecordKind.AMENDMENT -> {
                val a = Records.amendmentOf(r)
                tx.update(
                    "INSERT INTO amendment (record_id, amends_record_id, author_id, reason, amended_at) VALUES (?, ?, ?, ?, ?)",
                    UUID.fromString(r.recordId),
                    UUID.fromString(a.amendsRecordId),
                    UUID.fromString(r.authorId),
                    a.reason,
                    Instant.parse(a.amendedAt),
                )
            }

            RecordKind.REMEDIATION -> {
                val m = Records.remediationOf(r)
                tx.update(
                    "INSERT INTO remediation (record_id, deviation_id, inspection_record_id, repaired_on, author_id) VALUES (?, ?, ?, ?, ?)",
                    UUID.fromString(r.recordId),
                    UUID.fromString(m.deviationId),
                    UUID.fromString(m.inspectionRecordId),
                    LocalDate.parse(m.repairedOn),
                    UUID.fromString(r.authorId),
                )
            }
        }
    }

    private fun inspection(
        tx: Tx,
        r: SignedRecord,
        receivedAt: Instant,
    ) {
        val p = Records.inspectionOf(r)
        val id = UUID.fromString(r.recordId)
        tx.update(
            """INSERT INTO inspection (record_id, railroad_id, line_id, track_name, track_type, track_class, inspection_type, method,
                   inspection_date, from_mp, to_mp, segment_ids, inspector_id, inspector_name, completed_at, signed_at, received_at, deviation_count)
               VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
            id,
            UUID.fromString(p.railroadId),
            p.lineId,
            p.trackName,
            p.trackType.name,
            p.trackClass.name,
            p.type.name,
            p.method.name,
            LocalDate.parse(p.date),
            p.fromMp,
            p.toMp,
            p.segmentIds,
            UUID.fromString(p.inspector.userId),
            p.inspector.name,
            Instant.parse(p.completedAt),
            Instant.parse(r.signedAt),
            receivedAt,
            p.deviations.size,
        )
        for (d in p.deviations) {
            tx.update(
                """INSERT INTO deviation (id, record_id, code, title, cfr, line_id, milepost, geom, remedial_type, remedy,
                       freight_mph, passenger_mph, limits_from_mp, limits_to_mp, leaves_open)
                   VALUES (?, ?, ?, ?, ?, ?, ?, tp_point_at(?, ?), ?, ?, ?, ?, ?, ?, ?)""",
                UUID.fromString(d.id),
                id,
                d.code,
                d.title,
                d.cfr,
                p.lineId,
                d.milepost,
                p.lineId,
                d.milepost,
                d.remedy.type.name,
                d.remedy.description,
                d.remedy.freightMph,
                d.remedy.passengerMph,
                d.remedy.limitsFromMp,
                d.remedy.limitsToMp,
                d.remedy.type.leavesDefectOpen,
            )
        }
    }
}
