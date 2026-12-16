package tieplate.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.GpsOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tieplate.app.ui.Here
import tieplate.app.ui.SyncUi
import tieplate.app.ui.components.Pill
import tieplate.app.ui.components.SectionTitle
import tieplate.app.ui.components.StatePill
import tieplate.app.ui.components.StatusRow
import tieplate.app.ui.theme.TieplateColors
import tieplate.core.part213.DueState
import tieplate.core.state.OpenDefect
import tieplate.core.state.SegmentStatus
import tieplate.core.units.Milepost
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.abs

private val dayFmt = DateTimeFormatter.ofPattern("EEE MMM d")

fun fmtDay(iso: String?): String = iso?.let { LocalDate.parse(it).format(dayFmt) } ?: "never"

@Composable
fun RunScreen(
    railroad: String,
    here: Here,
    simulated: Boolean,
    statuses: List<SegmentStatus>,
    openDefects: List<OpenDefect>,
    sync: SyncUi,
    hasDraft: Boolean,
    draftDeviations: Int,
    onStart: () -> Unit,
    onSync: () -> Unit,
    onDefect: (OpenDefect) -> Unit,
    contentPadding: PaddingValues = PaddingValues(),
) {
    val due = statuses.filter { it.worst != DueState.OK }
    val ahead =
        openDefects.sortedBy { d ->
            here.location?.takeIf { it.lineId == d.lineId }?.let { abs(it.milepost.thousandths - d.deviation.milepost) }
                ?: Long.MAX_VALUE
        }
    LazyColumn(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentPadding =
            PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = contentPadding.calculateTopPadding() + 12.dp,
                bottom =
                    contentPadding.calculateBottomPadding() + 24.dp,
            ),
    ) {
        item { MilepostCard(railroad, here, simulated) }
        item {
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = onStart,
                modifier = Modifier.fillMaxWidth().height(64.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = TieplateColors.Amber, contentColor = Color(0xFF1F1600)),
            ) {
                Icon(Icons.Filled.PlayArrow, null)
                Spacer(Modifier.width(8.dp))
                Text(
                    if (hasDraft) "Continue inspection · $draftDeviations deviation${if (draftDeviations == 1) "" else "s"}" else "Start inspection",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Spacer(Modifier.height(10.dp))
            SyncChip(sync, onSync)
        }
        item { SectionTitle("Inspections due") }
        if (due.isEmpty()) item { Text("Every segment is inspected for this period.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(due, key = { it.segment.id }) { s ->
            StatusRow(
                TieplateColors.of(s.worst),
                s.segment.name,
                subtitle = "${s.segment.trackName} · ${s.segment.trackClass.label} · MP ${Milepost(
                    s.segment.fromMp,
                ).format(2)}–${Milepost(s.segment.toMp).format(2)}",
                detail =
                    when (s.worst) {
                        DueState.BEFORE_USE -> "Inspect before next use · last ${fmtDay(s.track.lastInspected)}"

                        else -> "Due by ${fmtDay(
                            (if (s.switches != null && TieplateStates.worse(s.switches!!.state, s.track.state)) s.switches else s.track)?.dueBy,
                        )} · last ${fmtDay(s.track.lastInspected)}"
                    },
            ) { StatePill(s.worst) }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
        item { SectionTitle("Open defects and slow orders") }
        if (ahead.isEmpty()) item { Text("No open defects.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(ahead, key = { it.deviation.id }) { d ->
            val dist = here.location?.takeIf { it.lineId == d.lineId }?.let { (d.deviation.milepost - it.milepost.thousandths) / 1000.0 }
            StatusRow(
                if (d.isSlowOrder) TieplateColors.Soon else TieplateColors.Over,
                "MP ${Milepost(d.deviation.milepost).format(2)} · ${d.deviation.title}",
                subtitle = d.deviation.remedy.description,
                detail =
                    buildString {
                        append(d.deviation.cfr)
                        if (dist != null) append(" · ").append(if (dist >= 0) "%.2f mi ahead".format(dist) else "%.2f mi behind".format(-dist))
                    },
                modifier = Modifier.clickable { onDefect(d) },
            ) {
                d.deviation.remedy.freightMph
                    ?.takeIf { d.isSlowOrder }
                    ?.let { Pill("$it mph", TieplateColors.Soon) }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

object TieplateStates {
    fun worse(
        a: DueState,
        b: DueState,
    ) = tieplate.core.state.TrackState.urgency
        .indexOf(a) <
        tieplate.core.state.TrackState.urgency
            .indexOf(b)
}

@Composable
private fun MilepostCard(
    railroad: String,
    here: Here,
    simulated: Boolean,
) {
    Surface(color = TieplateColors.Navy, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (here.fix != null) Icons.Filled.GpsFixed else Icons.Filled.GpsOff, null, tint = TieplateColors.Amber, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    when {
                        here.fix == null -> "Waiting for GPS"
                        simulated -> "Simulated hi-rail run"
                        else -> "GPS ±${here.fix.accuracyMeters?.toInt() ?: "?"} m"
                    } + (here.fix?.speedMph?.let { " · ${it.toInt()} mph" } ?: ""),
                    color = Color(0xFFA9BCCB),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    railroad,
                    color = Color(0xFFA9BCCB),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
            val loc = here.location
            if (loc != null) {
                Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(top = 4.dp)) {
                    Text(
                        "MP",
                        color = TieplateColors.Amber,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Black,
                        modifier = Modifier.padding(bottom = 14.dp, end = 8.dp),
                    )
                    Text(loc.milepost.format(2), color = Color.White, fontSize = 84.sp, fontWeight = FontWeight.Black, letterSpacing = (-2).sp)
                }
                Text(
                    listOfNotNull(here.lineName, here.segment?.trackName).joinToString(" · "),
                    color = Color.White,
                    style = MaterialTheme.typography.titleLarge,
                )
                here.segment?.let { seg ->
                    Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill(seg.trackClass.label, TieplateColors.Navy2)
                        Pill("${seg.trackClass.maxFreightMph} mph freight", TieplateColors.Navy2)
                        seg.trackClass.maxPassengerMph?.let { Pill("$it mph passenger", TieplateColors.Navy2) }
                    }
                }
            } else {
                Text(
                    if (here.fix == null) "—" else "Off the railroad",
                    color = Color.White,
                    fontSize = 44.sp,
                    fontWeight = FontWeight.Black,
                    modifier = Modifier.padding(vertical = 10.dp),
                )
                here.nearestLineMeters?.let {
                    Text("Nearest line is ${"%.1f".format(it / 1609.344)} mi away", color = Color(0xFFA9BCCB))
                }
            }
        }
    }
}

@Composable
private fun SyncChip(
    sync: SyncUi,
    onSync: () -> Unit,
) {
    val label =
        when {
            sync.running -> {
                "Uploading…"
            }

            sync.pending == 0 -> {
                "All records uploaded"
            }

            else -> {
                val age = sync.oldestPending?.let { Duration.between(Instant.parse(it), Instant.now()).toHours() }
                "${sync.pending} record${if (sync.pending == 1) "" else "s"} waiting to upload" + (age?.let { " · oldest ${it}h" } ?: "")
            }
        }
    AssistChip(
        onClick = onSync,
        label = { Text(label) },
        leadingIcon = { Icon(if (sync.pending == 0) Icons.Filled.CloudDone else Icons.Filled.CloudUpload, null, Modifier.size(18.dp)) },
        colors =
            AssistChipDefaults.assistChipColors(
                leadingIconContentColor = if (sync.pending == 0) TieplateColors.Ok else TieplateColors.Soon,
            ),
    )
}
