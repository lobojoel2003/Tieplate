package tieplate.core.demo

import tieplate.core.lrs.CalibrationPoint
import tieplate.core.lrs.GeoPoint
import tieplate.core.lrs.LineGeometry
import tieplate.core.part213.DefectCatalog
import tieplate.core.part213.TrackClass
import tieplate.core.part213.TrackType
import tieplate.core.record.Person
import tieplate.core.record.Railroad
import tieplate.core.record.ReferenceData
import tieplate.core.record.TrackSegment
import tieplate.core.units.Milepost

/**
 * The Prairie Bluff & Western, a fictional short line used for demos, tests
 * and screenshots. Its names, people and track are invented; any resemblance
 * to a real railroad is accidental.
 */
public object DemoRailroad {
    public const val RAILROAD_ID: String = "6f1d2c8e-5b7a-4c1e-9d3f-2a8b7c6d5e40"
    public const val BLUFF_LINE_ID: String = "bluff-sub"
    public const val SPUR_LINE_ID: String = "merriwell-spur"

    public val inspector: Person = Person("2b9a4f1e-7c3d-4e8a-b1f6-0d5c9e2a7b31", "Sam Ortega", "213.7(b) track inspector")
    public val roadmaster: Person = Person("8c3e5a7b-1d2f-4b6c-9e0a-4f7d2b8c1e92", "Lee Brandt", "213.7(a) roadmaster")

    public val railroad: Railroad =
        Railroad(
            id = RAILROAD_ID,
            name = "Prairie Bluff & Western Railroad",
            reportingMark = "PBW",
            timezone = "America/Chicago",
            recordsLocation = "PBW general office, 210 Depot Street, Tamsin",
        )

    private fun p(
        lat: Double,
        lon: Double,
    ) = GeoPoint(lat, lon)

    private fun c(
        distance: Double,
        mp: Long,
    ) = CalibrationPoint(distance, Milepost(mp))

    private val blufMain: List<GeoPoint> =
        listOf(
            p(41.903000, -101.874000),
            p(41.907946, -101.854693),
            p(41.912892, -101.835384),
            p(41.912986, -101.835038),
            p(41.913088, -101.834696),
            p(41.913200, -101.834360),
            p(41.913320, -101.834029),
            p(41.913449, -101.833703),
            p(41.913586, -101.833384),
            p(41.913731, -101.833072),
            p(41.920430, -101.819206),
            p(41.927130, -101.805338),
            p(41.933829, -101.791469),
            p(41.940529, -101.777598),
            p(41.940722, -101.777182),
            p(41.940905, -101.776756),
            p(41.941077, -101.776322),
            p(41.941237, -101.775881),
            p(41.941386, -101.775432),
            p(41.941523, -101.774976),
            p(41.941648, -101.774515),
            p(41.941760, -101.774047),
            p(41.941861, -101.773575),
            p(41.945107, -101.757285),
            p(41.948352, -101.740995),
            p(41.951597, -101.724704),
            p(41.951648, -101.724467),
            p(41.951704, -101.724234),
            p(41.951766, -101.724003),
            p(41.951835, -101.723775),
            p(41.951909, -101.723550),
            p(41.951989, -101.723330),
            p(41.952075, -101.723113),
            p(41.952167, -101.722900),
            p(41.952263, -101.722691),
            p(41.952366, -101.722488),
            p(41.952473, -101.722289),
            p(41.960747, -101.707522),
            p(41.969020, -101.692753),
            p(41.969149, -101.692514),
            p(41.969272, -101.692270),
            p(41.969388, -101.692020),
            p(41.969498, -101.691764),
            p(41.969601, -101.691504),
            p(41.969697, -101.691239),
            p(41.969786, -101.690969),
            p(41.969868, -101.690696),
            p(41.974017, -101.676156),
            p(41.978165, -101.661615),
            p(41.982314, -101.647074),
            p(41.986462, -101.632531),
            p(41.986672, -101.631751),
            p(41.986858, -101.630960),
            p(41.987022, -101.630160),
            p(41.987162, -101.629352),
            p(41.989869, -101.612210),
            p(41.992576, -101.595067),
            p(41.995283, -101.577923),
            p(41.995351, -101.577528),
            p(41.995431, -101.577137),
            p(41.995521, -101.576750),
            p(41.995623, -101.576368),
            p(41.995736, -101.575991),
            p(42.000400, -101.561201),
            p(42.005065, -101.546410),
            p(42.009729, -101.531618),
            p(42.014394, -101.516824),
        )

    private val blufCalibration: List<CalibrationPoint> =
        listOf(
            c(0.0, 0),
            c(1605.9, 1000),
            c(3208.5, 2000),
            c(4820.8, 3000),
            c(6421.9, 4000),
            c(8031.9, 5000),
            c(9638.7, 6000),
            c(11239.5, 7000),
            c(12849.0, 8000),
            c(14449.4, 9000),
            c(16057.4, 10000),
            c(17658.5, 11000),
            c(19259.9, 12000),
            c(20867.8, 13000),
            c(22483.5, 14000),
            c(24085.5, 15000),
            c(25689.5, 16000),
            c(27301.3, 17000),
            c(28919.3, 18000),
            c(30530.2, 19000),
            c(32137.5, 20000),
            c(32339.1, 20125),
        )

    private val merriwellSpur: List<GeoPoint> =
        listOf(
            p(41.974792, -101.673437),
            p(41.974735, -101.673342),
            p(41.974675, -101.673249),
            p(41.974613, -101.673159),
            p(41.974548, -101.673072),
            p(41.974481, -101.672989),
            p(41.974412, -101.672908),
            p(41.964433, -101.661647),
            p(41.954454, -101.650389),
            p(41.954307, -101.650216),
            p(41.954164, -101.650035),
            p(41.954026, -101.649848),
            p(41.953894, -101.649654),
            p(41.953767, -101.649453),
            p(41.953646, -101.649247),
            p(41.953531, -101.649034),
            p(41.944398, -101.631500),
            p(41.935265, -101.613969),
            p(41.935104, -101.613671),
            p(41.934935, -101.613381),
            p(41.934759, -101.613099),
            p(41.934576, -101.612825),
            p(41.934385, -101.612560),
            p(41.925686, -101.600868),
            p(41.916986, -101.589177),
        )

    private val merriwellCalibration: List<CalibrationPoint> =
        listOf(
            c(0.0, 0),
            c(4769.5, 2968),
            c(9539.0, 5933),
        )

    public val bluffSubdivision: LineGeometry = LineGeometry(BLUFF_LINE_ID, "Bluff Subdivision", blufMain, blufCalibration)
    public val merriwellSpurLine: LineGeometry = LineGeometry(SPUR_LINE_ID, "Merriwell Spur", merriwellSpur, merriwellCalibration)

    public val segments: List<TrackSegment> =
        listOf(
            TrackSegment("bluff-01", BLUFF_LINE_ID, "Tamsin – Kettle Creek", "Main", TrackType.MAIN, TrackClass.CLASS_3, 0, 6_500, turnouts = 3),
            TrackSegment("bluff-02", BLUFF_LINE_ID, "Kettle Creek – Halvorsen", "Main", TrackType.MAIN, TrackClass.CLASS_3, 6_500, 11_600),
            TrackSegment("bluff-03", BLUFF_LINE_ID, "Halvorsen – Siskin", "Main", TrackType.MAIN, TrackClass.CLASS_2, 11_600, 16_000, turnouts = 3),
            TrackSegment("bluff-04", BLUFF_LINE_ID, "Siskin – Pell Junction", "Main", TrackType.MAIN, TrackClass.CLASS_2, 16_000, 20_125, turnouts = 1),
            TrackSegment(
                "bluff-sdg",
                BLUFF_LINE_ID,
                "Halvorsen siding",
                "Halvorsen Siding",
                TrackType.SIDING,
                TrackClass.CLASS_1,
                11_300,
                12_050,
                turnouts = 2,
            ),
            TrackSegment("tamsin-yd", BLUFF_LINE_ID, "Tamsin yard 1–4", "Tamsin Yard", TrackType.YARD, TrackClass.CLASS_1, 0, 600, turnouts = 6),
            TrackSegment(
                "spur-01",
                SPUR_LINE_ID,
                "Merriwell Spur",
                "Main",
                TrackType.MAIN,
                TrackClass.CLASS_1,
                0,
                4_200,
                usedLessThanWeekly = true,
            ),
            TrackSegment(
                "spur-02",
                SPUR_LINE_ID,
                "Merriwell elevator lead",
                "Main",
                TrackType.MAIN,
                TrackClass.EXCEPTED,
                4_200,
                5_933,
                usedLessThanWeekly = true,
            ),
        )

    public val reference: ReferenceData =
        ReferenceData(
            railroad = railroad,
            lines = listOf(bluffSubdivision, merriwellSpurLine),
            segments = segments,
            catalogVersion = DefectCatalog.VERSION,
        )

    /** Places along the line, for labels on the map. */
    public val stations: List<Pair<String, Pair<String, Long>>> =
        listOf(
            "Tamsin" to (BLUFF_LINE_ID to 0L),
            "Kettle Creek" to (BLUFF_LINE_ID to 6_500L),
            "Halvorsen" to (BLUFF_LINE_ID to 11_600L),
            "Siskin" to (BLUFF_LINE_ID to 16_000L),
            "Pell Junction" to (BLUFF_LINE_ID to 20_125L),
            "Merriwell" to (SPUR_LINE_ID to 5_933L),
        )
}
