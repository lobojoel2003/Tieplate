package tieplate.core

import tieplate.core.demo.DemoHistory
import tieplate.core.demo.DemoRailroad
import tieplate.core.export.CsvWriter
import tieplate.core.ledger.Records
import tieplate.core.ledger.SigningKey
import tieplate.core.part213.DueState
import tieplate.core.record.RecordKind
import tieplate.core.state.TrackState
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DemoAndStateTest {
    private val inspectorKey = SigningKey.generate()
    private val roadmasterKey = SigningKey.generate()

    private fun history(today: LocalDate) = DemoHistory(today, inspectorKey, roadmasterKey).generate()

    @Test
    fun `demo history is fully signed and chained for any weekday`() {
        val keys = mapOf(inspectorKey.keyId to inspectorKey.publicKey, roadmasterKey.keyId to roadmasterKey.publicKey)
        for (offset in 0L..13L) {
            val today = LocalDate.parse("2026-12-13").plusDays(offset)
            val records = history(today)
            records.forEach { r -> assertTrue(Records.verify(r, keys[r.keyId]).ok, "${r.recordId} on $today") }
            records.groupBy { it.deviceId }.values.forEach { assertEquals(emptyList(), Records.verifyDeviceChain(it)) }
            assertEquals(records.sortedBy { it.signedAt }, records)
            records.groupBy { it.deviceId }.values.forEach { dev ->
                assertEquals(dev.sortedBy { it.deviceSeq }, dev.sortedBy { it.signedAt }, "device order on $today")
            }
        }
    }

    @Test
    fun `demo state has something due, overdue and open`() {
        val today = LocalDate.parse("2026-12-16")
        val records = history(today)
        val statuses = TrackState.segmentStatuses(DemoRailroad.reference, records, today).associateBy { it.segment.id }
        assertEquals(DueState.OK, statuses.getValue("bluff-01").track.state)
        assertEquals(DueState.DUE, statuses.getValue("bluff-03").track.state)
        assertEquals(DueState.OVERDUE, statuses.getValue("bluff-sdg").track.state)
        assertEquals(DueState.BEFORE_USE, statuses.getValue("spur-01").track.state)
        assertEquals(DueState.OK, statuses.getValue("tamsin-yd").track.state)

        val open = TrackState.openDefects(records)
        assertEquals(setOf("PROFILE", "RAIL_DETAIL_FRACTURE", "FROG_POINT_WORN"), open.map { it.deviation.code }.toSet())
        assertEquals(2, open.count { it.isSlowOrder })
        assertEquals(1, records.count { it.kind == RecordKind.AMENDMENT })
        assertEquals(1, records.count { it.kind == RecordKind.REMEDIATION })
        assertEquals(1, TrackState.amendmentsByRecord(records).size)
    }

    @Test
    fun `segments covered by a run`() {
        val covered = TrackState.segmentsCovered(DemoRailroad.segments, DemoRailroad.BLUFF_LINE_ID, "Main", 0, 11_600)
        assertEquals(listOf("bluff-01", "bluff-02"), covered.map { it.id })
    }

    @Test
    fun `csv escapes and defuses formulas`() {
        val csv = CsvWriter.write(listOf("a", "b", "c"), listOf(listOf("=SUM(A1)", "x,\"y\"", -3), listOf(null, " pad", "@cmd")))
        assertEquals("a,b,c\r\n'=SUM(A1),\"x,\"\"y\"\"\",-3\r\n,\" pad\",'@cmd\r\n", csv)
    }
}
