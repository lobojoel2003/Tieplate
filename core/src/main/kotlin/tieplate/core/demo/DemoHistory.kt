package tieplate.core.demo

import tieplate.core.ledger.DeviceChain
import tieplate.core.ledger.Records
import tieplate.core.ledger.SignedRecord
import tieplate.core.ledger.SigningKey
import tieplate.core.lrs.LinearReferencer
import tieplate.core.part213.AdviceRequest
import tieplate.core.part213.DefectCatalog
import tieplate.core.part213.RemedialAdvisor
import tieplate.core.part213.RemedialType
import tieplate.core.part213.TrackClass
import tieplate.core.record.AmendmentChange
import tieplate.core.record.AmendmentPayload
import tieplate.core.record.Deviation
import tieplate.core.record.DeviationFactory
import tieplate.core.record.InspectionMethod
import tieplate.core.record.InspectionPayload
import tieplate.core.record.InspectionType
import tieplate.core.record.Person
import tieplate.core.record.RailSide
import tieplate.core.record.RecordKind
import tieplate.core.record.RemediationPayload
import tieplate.core.record.TrackSegment
import tieplate.core.units.Sixteenths
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.util.UUID

/**
 * Five weeks of plausible, fully signed records for the demo railroad, dated
 * relative to [today] so the map always has something due, overdue and open.
 */
public class DemoHistory(
    private val today: LocalDate,
    private val inspectorKey: SigningKey,
    private val roadmasterKey: SigningKey,
    private val appVersion: String = "demo",
) {
    private val ref = DemoRailroad.reference
    private val zone = ZoneId.of(ref.railroad.timezone)
    private val bluff = LinearReferencer(DemoRailroad.bluffSubdivision)
    private val spur = LinearReferencer(DemoRailroad.merriwellSpurLine)
    private var inspectorChain = DeviceChain("demo-tablet-ortega")
    private var roadmasterChain = DeviceChain("demo-tablet-brandt")
    private val out = ArrayList<SignedRecord>()
    private var counter = 0

    private fun id(label: String) = UUID.nameUUIDFromBytes("tieplate-demo:$today:$label:${counter++}".toByteArray()).toString()

    private fun seg(id: String): TrackSegment = ref.segments.first { it.id == id }

    public fun generate(): List<SignedRecord> {
        val weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY))
        val events = ArrayList<Pair<LocalDateTime, () -> Unit>>()

        fun at(
            date: LocalDate,
            time: LocalTime,
            action: () -> Unit,
        ) {
            events += date.atTime(time) to action
        }
        // Weekly main line runs on the Tuesday of each of the last five weeks.
        for (w in 5 downTo 1) {
            val tuesday = weekStart.minusWeeks(w.toLong()).plusDays(2)
            at(tuesday, LocalTime.of(7, 10)) {
                val near =
                    when (w) {
                        3 -> listOf(gageDefect())
                        2 -> listOf(profileDefect())
                        else -> emptyList()
                    }
                inspection(tuesday, listOf("bluff-01", "bluff-02"), 0, 11_600, near, LocalTime.of(7, 10))
            }
            at(tuesday, LocalTime.of(11, 40)) {
                // Last week the siding was skipped, so it shows as overdue.
                val far = if (w == 1) listOf("bluff-03", "bluff-04") else listOf("bluff-03", "bluff-04", "bluff-sdg")
                val tracks = if (w == 1) listOf("Main") else listOf("Main", "Halvorsen Siding")
                val devs = if (w == 1) listOf(detailFracture(tuesday), frogPoint()) else emptyList()
                inspection(tuesday, far, 11_600, 20_125, devs, LocalTime.of(11, 40), tracks = tracks)
            }
            if (w == 3) at(tuesday.plusDays(1), LocalTime.of(13, 15)) { remediateGage(tuesday.plusDays(1), LocalTime.of(13, 15)) }
            if (w == 2) at(tuesday.plusDays(1), LocalTime.of(8, 20)) { amendProfileRecord(tuesday.plusDays(1).atTime(8, 20)) }
        }
        // Yard: monthly. Switches on the first segment and the yard: monthly, on foot.
        val monthStart = today.withDayOfMonth(1)
        val yardDay = if (today.dayOfMonth > 3) monthStart.plusDays(2) else monthStart.minusMonths(1).plusDays(2)
        at(yardDay, LocalTime.of(14, 0)) {
            inspection(
                yardDay,
                listOf("tamsin-yd"),
                0,
                600,
                emptyList(),
                LocalTime.of(14, 0),
                method = InspectionMethod.ON_FOOT,
                tracks = listOf("Tamsin Yard"),
            )
        }
        at(yardDay, LocalTime.of(15, 10)) {
            inspection(
                yardDay,
                listOf("bluff-01", "tamsin-yd"),
                0,
                6_500,
                emptyList(),
                LocalTime.of(15, 10),
                type = InspectionType.SWITCHES,
                method = InspectionMethod.ON_FOOT,
                tracks = listOf("Main", "Tamsin Yard"),
            )
        }
        at(yardDay, LocalTime.of(16, 20)) {
            inspection(
                yardDay,
                listOf("bluff-03", "bluff-04", "bluff-sdg"),
                11_300,
                20_125,
                emptyList(),
                LocalTime.of(16, 20),
                type = InspectionType.SWITCHES,
                method = InspectionMethod.ON_FOOT,
                tracks = listOf("Main", "Halvorsen Siding"),
            )
        }
        // The spur is used less than weekly; it was last inspected nine days ago.
        val spurDay = today.minusDays(9)
        at(spurDay, LocalTime.of(9, 30)) {
            inspection(
                spurDay,
                listOf("spur-01", "spur-02"),
                0,
                5_933,
                emptyList(),
                LocalTime.of(9, 30),
                line = spur,
                lineName = "Merriwell Spur",
                trackClass = TrackClass.CLASS_1,
            )
        }
        // This week the first half of the main line is done; the far end is still due.
        val thisRun = maxOf(weekStart, today.minusDays(1))
        at(thisRun, LocalTime.of(7, 5)) {
            inspection(thisRun, listOf("bluff-01", "bluff-02"), 0, 11_600, currentWeekDeviations(), LocalTime.of(7, 5))
        }
        events.sortedBy { it.first }.forEach { it.second() }
        return out.sortedBy { it.signedAt }
    }

    // --- deviations -------------------------------------------------------------------------------

    private var gageDeviation: Deviation? = null
    private var gageRecordId: String? = null
    private var profileRecordId: String? = null
    private var profileHash: String? = null
    private var profileDeviation: Deviation? = null

    private fun pos(mp: Long) = bluff.pointAt(tieplate.core.units.Milepost(mp))

    private fun gageDefect(): Deviation {
        val d = DefectCatalog["GAGE_WIDE"]
        val value = Sixteenths.parse("4' 9 7/8")!!.value.toLong()
        val option = RemedialAdvisor.advise(AdviceRequest(d, TrackClass.CLASS_3, value)).options.first { it.type == RemedialType.SLOW_ORDER }
        return DeviationFactory
            .create(
                d,
                TrackClass.CLASS_3,
                4_380,
                option,
                value,
                "4′ 9⅞″",
                pos(4_380),
                RailSide.BOTH,
                note = "Three consecutive ties with plate cut on the north rail.",
                id = id("dev-gage"),
            ).also { gageDeviation = it }
    }

    private fun profileDefect(): Deviation {
        val d = DefectCatalog["PROFILE"]
        val value = Sixteenths.parse("2 1/2")!!.value.toLong()
        val option = RemedialAdvisor.advise(AdviceRequest(d, TrackClass.CLASS_3, value)).options.first { it.type == RemedialType.SLOW_ORDER }
        return DeviationFactory
            .create(
                d,
                TrackClass.CLASS_3,
                9_140,
                option,
                value,
                "2½″",
                pos(9_140),
                RailSide.LEFT,
                note = "Soft spot at the Kettle Creek culvert after rain.",
                id = id("dev-profile"),
            ).also { profileDeviation = it }
    }

    private fun detailFracture(date: LocalDate): Deviation {
        val d = DefectCatalog["RAIL_DETAIL_FRACTURE"]
        val option = RemedialAdvisor.advise(AdviceRequest(d, TrackClass.CLASS_2, 15)).options.first()
        return DeviationFactory.create(
            d,
            TrackClass.CLASS_2,
            17_465,
            option,
            15,
            "15%",
            pos(17_465),
            RailSide.RIGHT,
            dueDate = date.plusDays(20).toString(),
            authorizedBy = DemoRailroad.roadmaster.name,
            note = "Found by hand test after a visual indication. Rail is 115 RE, 1994.",
            id = id("dev-df"),
        )
    }

    private fun frogPoint(): Deviation {
        val d = DefectCatalog["FROG_POINT_WORN"]
        val value = Sixteenths.parse("3/4")!!.value.toLong()
        val option = RemedialAdvisor.advise(AdviceRequest(d, TrackClass.CLASS_2, value)).options.first { it.type == RemedialType.SLOW_ORDER }
        return DeviationFactory.create(
            d,
            TrackClass.CLASS_2,
            11_320,
            option,
            value,
            "¾″",
            pos(11_320),
            sharpCurveOrTurnout = true,
            note = "Halvorsen west switch, #10 frog.",
            id = id("dev-frog"),
        )
    }

    private fun currentWeekDeviations(): List<Deviation> {
        val veg = DefectCatalog["VEGETATION"]
        val bolts = DefectCatalog["JOINT_BOLTS"]
        val repaired = RemedialAdvisor.advise(AdviceRequest(veg, TrackClass.CLASS_3)).options.first { it.type == RemedialType.REPAIRED }
        return listOf(
            DeviationFactory.create(
                veg,
                TrackClass.CLASS_3,
                2_150,
                repaired,
                position = pos(2_150),
                description = "Brush cut back from the County Road 14 crossing sign",
                id = id("dev-veg"),
            ),
            DeviationFactory.create(
                bolts,
                TrackClass.CLASS_3,
                5_010,
                RemedialAdvisor.advise(AdviceRequest(bolts, TrackClass.CLASS_3, 1)).options.first { it.type == RemedialType.REPAIRED },
                value = 1,
                display = "1",
                position = pos(5_010),
                rail = RailSide.RIGHT,
                description = "Second bolt applied and tightened",
                id = id("dev-bolts"),
            ),
        )
    }

    // --- records ----------------------------------------------------------------------------------

    private fun inspection(
        date: LocalDate,
        segmentIds: List<String>,
        fromMp: Long,
        toMp: Long,
        deviations: List<Deviation>,
        start: LocalTime,
        type: InspectionType = InspectionType.TRACK,
        method: InspectionMethod = InspectionMethod.HI_RAIL,
        tracks: List<String> = listOf("Main"),
        line: LinearReferencer = bluff,
        lineName: String = "Bluff Subdivision",
        trackClass: TrackClass? = null,
    ) {
        val started = date.atTime(start).atZone(zone).toInstant()
        val completed = started.plusSeconds(60L * (25 + (toMp - fromMp) / 400))
        val first = seg(segmentIds.first())
        val recordId = id("insp")
        val payload =
            InspectionPayload(
                id = recordId,
                railroadId = ref.railroad.id,
                lineId = line.line.id,
                lineName = lineName,
                trackName = first.trackName,
                trackType = first.trackType,
                trackClass = trackClass ?: segmentIds.map { seg(it).trackClass }.maxBy { it.rank },
                segmentIds = segmentIds,
                type = type,
                method = method,
                tracksTraversed = tracks,
                date = date.toString(),
                timezone = zone.id,
                startedAt = Records.timestamp(started),
                completedAt = Records.timestamp(completed),
                fromMp = fromMp,
                toMp = toMp,
                inspector = DemoRailroad.inspector,
                deviations = deviations,
                remarks = if (deviations.isEmpty()) "No exceptions taken." else null,
                catalogVersion = DefectCatalog.VERSION,
                appVersion = appVersion,
            )
        val (rec, next) =
            Records.seal(
                RecordKind.INSPECTION,
                recordId,
                ref.railroad.id,
                DemoRailroad.inspector,
                inspectorKey,
                inspectorChain,
                Records.inspection(payload),
                completed.plusSeconds(240),
            )
        inspectorChain = next
        out += rec
        if (deviations.any { it.id == profileDeviation?.id }) {
            profileRecordId = rec.recordId
            profileHash = rec.recordHash
        }
        if (deviations.any { it.id == gageDeviation?.id }) gageRecordId = rec.recordId
    }

    private fun remediateGage(
        date: LocalDate,
        time: LocalTime,
    ) {
        val recordId = gageRecordId ?: return
        val dev = gageDeviation ?: return
        val at = date.atTime(time).atZone(zone).toInstant()
        val payload =
            RemediationPayload(
                id = id("rem"),
                inspectionRecordId = recordId,
                deviationId = dev.id,
                code = dev.code,
                milepost = dev.milepost,
                action = "Replaced three ties and regaged to 4′ 8½″. Slow order removed.",
                repairedOn = date.toString(),
                restoresClass = TrackClass.CLASS_3,
                author = DemoRailroad.roadmaster,
            )
        val (rec, next) =
            Records.seal(
                RecordKind.REMEDIATION,
                payload.id,
                ref.railroad.id,
                DemoRailroad.roadmaster,
                roadmasterKey,
                roadmasterChain,
                Records.remediation(payload),
                at,
            )
        roadmasterChain = next
        out += rec
    }

    private fun amendProfileRecord(time: LocalDateTime) {
        val recordId = profileRecordId ?: return
        val dev = profileDeviation ?: return
        val at = time.atZone(zone).toInstant()
        val payload =
            AmendmentPayload(
                id = id("amd"),
                amendsRecordId = recordId,
                amendsRecordHash = profileHash!!,
                reason = "Re-measured with a 62 ft string line the next morning; the low spot is 26 ft east of the first reading.",
                changes = listOf(AmendmentChange("deviations[${dev.id}].milepost", "9.140", "9.145")),
                amendedAt = Records.timestamp(at),
                author = DemoRailroad.inspector,
            )
        val (rec, next) =
            Records.seal(
                RecordKind.AMENDMENT,
                payload.id,
                ref.railroad.id,
                DemoRailroad.inspector,
                inspectorKey,
                inspectorChain,
                Records.amendment(payload),
                at,
            )
        inspectorChain = next
        out += rec
    }

    /** The people whose keys sign demo records, for registering their public keys. */
    public val signers: List<Pair<Person, SigningKey>> get() = listOf(DemoRailroad.inspector to inspectorKey, DemoRailroad.roadmaster to roadmasterKey)

    public val devices: List<Pair<Person, String>> =
        listOf(
            DemoRailroad.inspector to "demo-tablet-ortega",
            DemoRailroad.roadmaster to "demo-tablet-brandt",
        )
}
