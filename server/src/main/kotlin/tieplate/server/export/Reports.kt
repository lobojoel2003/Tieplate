package tieplate.server.export

import tieplate.core.api.StoredRecord
import tieplate.core.export.CsvWriter
import tieplate.core.ledger.Records
import tieplate.core.part213.DueState
import tieplate.core.part213.InspectionSchedule
import tieplate.core.record.Deviation
import tieplate.core.record.InspectionPayload
import tieplate.core.record.RecordKind
import tieplate.core.record.ReferenceData
import tieplate.core.state.TrackState
import tieplate.core.units.Milepost
import tieplate.server.BuildInfo
import tieplate.server.service.Compliance
import tieplate.server.service.LedgerReport
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** PDF and CSV exports for FRA audits and the railroad's own files (213.241(b), (i)). */
class Reports(
    private val ref: ReferenceData,
    private val stored: List<StoredRecord>,
    private val generatedBy: String,
    private val now: Instant,
) {
    private val zone = ZoneId.of(ref.railroad.timezone)
    private val records = stored.map { it.record }
    private val byId = stored.associateBy { it.record.recordId }
    private val amendments = TrackState.amendmentsByRecord(records)
    private val remediations = records.filter { it.kind == RecordKind.REMEDIATION }.map { it to Records.remediationOf(it) }
    private val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm z").withZone(zone)

    private fun inspections(
        from: LocalDate?,
        to: LocalDate?,
    ): List<Pair<StoredRecord, InspectionPayload>> =
        stored
            .filter { it.record.kind == RecordKind.INSPECTION }
            .map { it to Records.inspectionOf(it.record) }
            .filter { (_, p) ->
                val d = LocalDate.parse(p.date)
                (from == null || !d.isBefore(from)) && (to == null || !d.isAfter(to))
            }.sortedWith(compareBy({ it.second.date }, { it.first.seq }))

    private fun mp(t: Long) = Milepost(t).format(2)

    private fun local(iso: String) = stamp.format(Instant.parse(iso))

    // ------------------------------------------------------------------------------------- CSV

    fun inspectionsCsv(
        from: LocalDate?,
        to: LocalDate?,
    ): String =
        CsvWriter.write(
            listOf(
                "record_id",
                "ledger_seq",
                "inspection_date",
                "railroad",
                "line",
                "track",
                "track_type",
                "track_class",
                "inspection_type",
                "method",
                "from_mp",
                "to_mp",
                "tracks_traversed",
                "inspector",
                "inspector_id",
                "qualification",
                "completed_at",
                "signed_at",
                "received_at",
                "hours_to_storage",
                "deviations",
                "amendments",
                "notes",
                "record_hash",
                "entry_hash",
            ),
            inspections(from, to).map { (s, p) ->
                listOf(
                    s.record.recordId,
                    s.seq,
                    p.date,
                    ref.railroad.name,
                    p.lineName,
                    p.trackName,
                    p.trackType.label,
                    p.trackClass.label,
                    p.type.label,
                    p.method.label,
                    mp(p.fromMp),
                    mp(p.toMp),
                    p.tracksTraversed.joinToString("; "),
                    p.inspector.name,
                    p.inspector.userId,
                    p.inspector.qualification,
                    p.completedAt,
                    s.record.signedAt,
                    s.receivedAt,
                    Duration.between(Instant.parse(p.completedAt), Instant.parse(s.record.signedAt)).toMinutes() / 60.0,
                    p.deviations.size,
                    amendments[s.record.recordId]?.size ?: 0,
                    Compliance.notes(s.record, p).joinToString(" "),
                    s.record.recordHash,
                    s.entryHash,
                )
            },
        )

    fun defectsCsv(
        from: LocalDate?,
        to: LocalDate?,
    ): String {
        val closed = remediations.associateBy({ it.second.deviationId }, { it })
        return CsvWriter.write(
            listOf(
                "record_id",
                "inspection_date",
                "line",
                "track",
                "track_class",
                "milepost",
                "rail",
                "code",
                "defect",
                "cfr",
                "measured",
                "remedial_action",
                "remedy_detail",
                "freight_mph",
                "passenger_mph",
                "reclassified_to",
                "rail_codes",
                "suggested_rail_codes",
                "limits_from_mp",
                "limits_to_mp",
                "due_date",
                "authorized_by",
                "status",
                "closed_on",
                "closed_by",
                "closing_action",
                "inspector",
            ),
            inspections(from, to).flatMap { (s, p) ->
                p.deviations.map { d ->
                    val c = closed[d.id]
                    val status =
                        when {
                            !d.remedy.type.leavesDefectOpen -> "Repaired at inspection"
                            c != null -> "Closed"
                            else -> "Open"
                        }
                    listOf(
                        s.record.recordId,
                        p.date,
                        p.lineName,
                        p.trackName,
                        p.trackClass.label,
                        mp(d.milepost),
                        d.rail.label,
                        d.code,
                        d.title,
                        d.cfr,
                        d.measurement?.display,
                        d.remedy.type.label,
                        d.remedy.description,
                        d.remedy.freightMph,
                        d.remedy.passengerMph,
                        d.remedy.reclassifiedTo?.label,
                        d.remedy.railCodes.joinToString(" "),
                        d.remedy.suggestedRailCodes.joinToString(" "),
                        d.remedy.limitsFromMp?.let(::mp),
                        d.remedy.limitsToMp?.let(::mp),
                        d.remedy.dueDate,
                        d.remedy.authorizedBy,
                        status,
                        c?.second?.repairedOn,
                        c?.second?.author?.name,
                        c?.second?.action,
                        p.inspector.name,
                    )
                }
            },
        )
    }

    // ------------------------------------------------------------------------------------- PDF

    fun recordPdf(
        recordId: String,
        report: LedgerReport,
    ): ByteArray {
        val s = byId[recordId] ?: error("Record $recordId not found")
        require(s.record.kind == RecordKind.INSPECTION) { "Only inspection records have a printable form" }
        val p = Records.inspectionOf(s.record)
        val pdf = PdfDoc("Track inspection record", "${ref.railroad.name} (${ref.railroad.reportingMark})", footer(report))
        inspectionSection(pdf, s, p)
        return pdf.toBytes()
    }

    fun auditPdf(
        from: LocalDate,
        to: LocalDate,
        report: LedgerReport,
        today: LocalDate,
    ): ByteArray {
        val list = inspections(from, to)
        val pdf = PdfDoc("Inspection records $from to $to", "${ref.railroad.name} (${ref.railroad.reportingMark})", footer(report))

        pdf.heading("Track inspection records", 20f)
        pdf.keyValues(
            listOf(
                "Railroad" to "${ref.railroad.name} (${ref.railroad.reportingMark})",
                "Period" to "$from to $to",
                "Records location" to ref.railroad.recordsLocation,
                "Inspections" to list.size.toString(),
                "Generated" to "${stamp.format(now)} by $generatedBy",
                "Software" to "Tieplate ${BuildInfo.display}",
            ),
        )
        pdf.space(6f)
        if (report.ok) {
            pdf.callout(
                "Ledger verified: ${report.chain.entries} records, hash chain intact",
                "Every record hash, every Ed25519 signature and every device chain was recomputed when this report was made. " +
                    "Head of chain: ${report.chain.headHash}",
                pdf.green,
            )
        } else {
            pdf.callout(
                "Ledger verification found ${report.chain.problems.size + report.signatureProblems.size + report.deviceChainProblems.size} problem(s)",
                (report.chain.problems + report.signatureProblems + report.deviceChainProblems).take(8).joinToString("\n"),
                pdf.red,
            )
        }
        pdf.para(
            "These records are kept under 49 CFR 213.241. Each record was signed by its author with a key registered only to that person, " +
                "cannot be changed once signed, and was linked into an append-only SHA-256 hash chain when received. Amendments are " +
                "separate signed records shown beside the record they amend.",
            8.5f,
            pdf.muted,
        )

        pdf.heading("Inspection frequency, $from to $to")
        val statuses = TrackState.segmentStatuses(ref, records, minOf(to, today)).associateBy { it.segment.id }
        pdf.table(
            listOf("Segment", "Track", "Class", "Required", "Inspected", "Missed periods", "Status"),
            ref.segments.map { seg ->
                val dates = list.filter { seg.id in it.second.segmentIds }.map { LocalDate.parse(it.second.date) }
                val st = statuses[seg.id]
                val missed =
                    st
                        ?.track
                        ?.missedPeriods
                        ?.filter { !LocalDate.parse(it).isBefore(from) }
                        .orEmpty()
                listOf(
                    "${seg.name}\nMP ${mp(seg.fromMp)} - ${mp(seg.toMp)}",
                    seg.trackName,
                    seg.trackClass.label,
                    InspectionSchedule.frequencyFor(seg.schedule).label,
                    dates.distinct().size.toString(),
                    if (missed.isEmpty()) "None" else missed.joinToString(", ") { "from $it" },
                    st?.worst?.label ?: "",
                )
            },
            listOf(0.22f, 0.12f, 0.08f, 0.19f, 0.1f, 0.16f, 0.13f),
            emphasis = { i ->
                val st = statuses[ref.segments[i].id]?.worst
                if (st == DueState.OVERDUE || st == DueState.NEVER) pdf.red else null
            },
        )

        val open = TrackState.openDefects(records)
        pdf.heading("Open defects and slow orders")
        if (open.isEmpty()) {
            pdf.para("No open defects.")
        } else {
            pdf.table(
                listOf("Milepost", "Track", "Defect", "Remedial action", "Speed", "Found"),
                open.map { o ->
                    listOf(
                        mp(o.deviation.milepost),
                        o.trackName,
                        "${o.deviation.title} (${o.deviation.cfr})",
                        o.deviation.remedy.description,
                        o.deviation.remedy.freightMph
                            ?.let { "$it mph" } ?: "-",
                        "${o.inspectionDate}\n${o.inspector}",
                    )
                },
                listOf(0.1f, 0.12f, 0.26f, 0.28f, 0.09f, 0.15f),
            )
        }

        for ((s, p) in list) {
            pdf.newPage()
            inspectionSection(pdf, s, p)
        }
        return pdf.toBytes()
    }

    private fun inspectionSection(
        pdf: PdfDoc,
        s: StoredRecord,
        p: InspectionPayload,
    ) {
        val r = s.record
        pdf.heading("${p.type.label}: ${p.lineName}, ${p.trackName}", 14f)
        pdf.keyValues(
            listOf(
                "Date" to p.date,
                "Track" to "${p.trackName} (${p.trackType.label}), ${p.trackClass.label}",
                "Location" to "${p.lineName}, MP ${mp(p.fromMp)} to MP ${mp(p.toMp)}",
                "Segments" to p.segmentIds.joinToString { id -> ref.segments.firstOrNull { it.id == id }?.name ?: id },
                "Inspection" to "${p.type.label} (49 CFR ${p.type.cfr}), ${p.method.label}",
                "Tracks traversed" to p.tracksTraversed.joinToString().ifBlank { "-" },
                "Inspector" to "${p.inspector.name}" + (p.inspector.qualification?.let { ", $it" } ?: ""),
                "Completed" to local(p.completedAt),
                "Signed" to "${local(r.signedAt)}, key ${r.keyId}, device ${r.deviceId} #${r.deviceSeq}",
                "Received" to "${local(s.receivedAt)}, ledger entry ${s.seq}",
            ),
        )
        Compliance.notes(r, p).forEach { pdf.para("! $it", 8.5f, pdf.red) }
        pdf.space(4f)
        if (p.deviations.isEmpty()) {
            pdf.callout("No deviations found", p.remarks ?: "No exceptions taken.", pdf.green)
        } else {
            pdf.subheading("Deviations and remedial action (${p.deviations.size})")
            pdf.table(
                listOf("MP", "Deviation", "Measured", "Remedial action", "Speed"),
                p.deviations.sortedBy { it.milepost }.map { d -> deviationRow(d, s.record.recordId) },
                listOf(0.08f, 0.3f, 0.12f, 0.4f, 0.1f),
            )
            p.deviations.filter { it.note != null || it.photos.isNotEmpty() }.forEach { d ->
                pdf.para(
                    "MP ${mp(d.milepost)} ${d.title}: " +
                        listOfNotNull(
                            d.note,
                            d.photos.takeIf { it.isNotEmpty() }?.let {
                                "${it.size} photo(s), SHA-256 ${it.joinToString { ph ->
                                    ph.sha256.take(12)
                                }}"
                            },
                        ).joinToString(". "),
                    8f,
                    pdf.muted,
                )
            }
            p.remarks?.let { pdf.para("Remarks: $it", 9f) }
        }

        val amds = amendments[r.recordId].orEmpty()
        if (amds.isNotEmpty()) {
            pdf.subheading("Amendments (${amds.size}), stored apart from the original record")
            for (a in amds) {
                val ap = Records.amendmentOf(a)
                pdf.callout(
                    "Amended ${local(ap.amendedAt)} by ${ap.author.name}",
                    "Reason: ${ap.reason}\n" + ap.changes.joinToString("\n") { "${it.field}: ${it.from ?: "-"} -> ${it.to}" } +
                        "\nAmendment record ${a.recordId}, hash ${a.recordHash.take(16)}..., key ${a.keyId}",
                    pdf.amber,
                )
            }
        }
        pdf.subheading("Integrity")
        pdf.monoPara("Record ${r.recordId}")
        pdf.monoPara("Record hash   ${r.recordHash}")
        pdf.monoPara("Payload hash  ${r.payloadHash}")
        pdf.monoPara("Ledger entry  ${s.entryHash}")
        pdf.monoPara("Previous      ${s.prevEntryHash}")
    }

    private fun deviationRow(
        d: Deviation,
        recordId: String,
    ): List<String> {
        val closed = remediations.firstOrNull { it.second.deviationId == d.id && it.second.inspectionRecordId == recordId }
        val remedy =
            buildString {
                append(d.remedy.type.label)
                if (d.remedy.description != d.remedy.type.label) append(": ").append(d.remedy.description)
                if (d.remedy.railCodes.isNotEmpty()) append(" [213.113 ${d.remedy.railCodes.joinToString(" and ")}]")
                d.remedy.dueDate?.let { append(". Due $it") }
                d.remedy.authorizedBy?.let { append(". Authorized by $it") }
                if (d.remedy.limitsFromMp != null &&
                    d.remedy.freightMph != null
                ) {
                    append(". Limits MP ${mp(d.remedy.limitsFromMp!!)}-${mp(d.remedy.limitsToMp!!)}")
                }
                closed?.let { append(". Closed ${it.second.repairedOn} by ${it.second.author.name}: ${it.second.action}") }
            }
        return listOf(
            mp(d.milepost),
            "${d.title} (${d.cfr})" + (if (d.rail != tieplate.core.record.RailSide.NOT_APPLICABLE) ", ${d.rail.label.lowercase()}" else ""),
            d.measurement?.display ?: "-",
            remedy,
            d.remedy.freightMph?.let { "$it mph" } ?: "-",
        )
    }

    private fun footer(report: LedgerReport): String =
        "Generated ${stamp.format(now)} by $generatedBy. Ledger ${if (report.ok) "verified" else "NOT verified"}: " +
            "${report.chain.entries} entries, head ${report.chain.headHash.take(16)}. Tieplate ${BuildInfo.version}."
}
