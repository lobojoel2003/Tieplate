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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import tieplate.app.data.ReceiptEntity
import tieplate.app.ui.components.InfoCard
import tieplate.app.ui.components.KeyValue
import tieplate.app.ui.components.Pill
import tieplate.app.ui.components.SectionTitle
import tieplate.app.ui.components.StatusRow
import tieplate.app.ui.theme.Mono
import tieplate.app.ui.theme.TieplateColors
import tieplate.core.ledger.Records
import tieplate.core.ledger.SignedRecord
import tieplate.core.part213.TrackClass
import tieplate.core.record.AmendmentChange
import tieplate.core.record.Deviation
import tieplate.core.record.RecordKind
import tieplate.core.state.TrackState
import tieplate.core.units.Milepost
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val stamp = DateTimeFormatter.ofPattern("MMM d, yyyy HH:mm").withZone(ZoneId.systemDefault())

fun fmtStamp(iso: String): String = stamp.format(Instant.parse(iso))

@Composable
fun RecordsScreen(
    records: List<SignedRecord>,
    receipts: Map<String, ReceiptEntity>,
    onOpen: (String) -> Unit,
    contentPadding: PaddingValues = PaddingValues(),
) {
    val amendments = TrackState.amendmentsByRecord(records)
    val inspections = TrackState.inspections(records).sortedByDescending { it.first.signedAt }
    LazyColumn(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentPadding =
            PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = contentPadding.calculateTopPadding() + 4.dp,
                bottom =
                    contentPadding.calculateBottomPadding() + 24.dp,
            ),
    ) {
        item { SectionTitle("Signed inspection records (${inspections.size})") }
        items(inspections, key = { it.first.recordId }) { (r, p) ->
            val uploaded = receipts.containsKey(r.recordId)
            StatusRow(
                if (p.deviations.isEmpty()) TieplateColors.Ok else TieplateColors.Soon,
                "${fmtDay(p.date)} · ${p.lineName}, ${p.trackName}",
                subtitle = "${p.type.label} · MP ${Milepost(p.fromMp).format(2)}–${Milepost(p.toMp).format(2)}",
                detail =
                    "${p.inspector.name} · " +
                        if (p.deviations.isEmpty()) "no exceptions" else "${p.deviations.size} deviation${if (p.deviations.size > 1) "s" else ""}",
                modifier = Modifier.clickable { onOpen(r.recordId) },
            ) {
                Column(horizontalAlignment = Alignment.End) {
                    Icon(
                        if (uploaded) Icons.Filled.CloudDone else Icons.Filled.CloudUpload,
                        if (uploaded) "Uploaded" else "Waiting to upload",
                        tint = if (uploaded) TieplateColors.Ok else TieplateColors.Soon,
                        modifier = Modifier.size(20.dp),
                    )
                    amendments[r.recordId]?.let { Pill("${it.size} amended", TieplateColors.AmberDark, Modifier.padding(top = 4.dp)) }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

/** A locked record with its amendments and repairs beside it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecordDetailScreen(
    record: SignedRecord,
    all: List<SignedRecord>,
    receipt: ReceiptEntity?,
    onAmend: () -> Unit,
    onRepair: (Deviation) -> Unit,
    onBack: () -> Unit,
) {
    val p = Records.inspectionOf(record)
    val amendments = all.filter { it.kind == RecordKind.AMENDMENT && Records.amendmentOf(it).amendsRecordId == record.recordId }
    val repairs =
        all
            .filter { it.kind == RecordKind.REMEDIATION }
            .map { Records.remediationOf(it) }
            .filter { it.inspectionRecordId == record.recordId }
            .associateBy { it.deviationId }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("${fmtDay(p.date)} · ${p.trackName}")
                        Text(p.lineName, style = MaterialTheme.typography.bodyMedium)
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
    ) { pad ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(pad)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            InfoCard(accent = TieplateColors.Ok) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Lock, null, tint = TieplateColors.Ok, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Signed and locked ${fmtStamp(record.signedAt)}", color = TieplateColors.Ok, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(8.dp))
                KeyValue("Inspector", p.inspector.name + (p.inspector.qualification?.let { ", $it" } ?: ""))
                KeyValue("Inspection", "${p.type.label} · ${p.method.label}")
                KeyValue("Track", "${p.trackName} · ${p.trackClass.label} · MP ${Milepost(p.fromMp).format(2)}–${Milepost(p.toMp).format(2)}")
                KeyValue("Traversed", p.tracksTraversed.joinToString())
                KeyValue("Completed", fmtStamp(p.completedAt))
                KeyValue("Uploaded", receipt?.let { "${fmtStamp(it.receivedAt)} · ledger #${it.serverSeq}" } ?: "Not uploaded yet")
            }
            SectionTitle("Deviations (${p.deviations.size})")
            if (p.deviations.isEmpty()) Text(p.remarks ?: "No exceptions taken.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            p.deviations.forEach { d ->
                val closed = repairs[d.id]
                val open = d.remedy.type.leavesDefectOpen && closed == null
                StatusRow(
                    if (open) (if (d.remedy.freightMph != null) TieplateColors.Soon else TieplateColors.Over) else TieplateColors.Ok,
                    "MP ${Milepost(d.milepost).format(2)} · ${d.title}",
                    subtitle = d.remedy.description + (d.measurement?.let { " · measured ${it.display}" } ?: ""),
                    detail =
                        d.cfr +
                            when {
                                closed != null -> " · closed ${fmtDay(closed.repairedOn)} by ${closed.author.name}"
                                !d.remedy.type.leavesDefectOpen -> " · repaired at inspection"
                                else -> " · open"
                            },
                ) {
                    if (open) {
                        OutlinedButton(onClick = { onRepair(d) }) {
                            Icon(Icons.Filled.Build, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Repaired")
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            SectionTitle("Amendments (${amendments.size})")
            if (amendments.isEmpty()) {
                Text("None. Corrections are separate signed records; this record never changes.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            amendments.forEach { a ->
                val ap = Records.amendmentOf(a)
                InfoCard(accent = TieplateColors.Amber, modifier = Modifier.padding(vertical = 4.dp)) {
                    Text("${ap.author.name} · ${fmtStamp(ap.amendedAt)}", fontWeight = FontWeight.Bold)
                    Text(ap.reason, modifier = Modifier.padding(top = 2.dp))
                    ap.changes.forEach { c ->
                        Text("${fieldLabel(c.field, p.deviations)}: ${c.from ?: "—"} → ${c.to}", style = Mono, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            OutlinedButton(onClick = onAmend, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.Edit, null)
                Spacer(Modifier.width(6.dp))
                Text("Add an amendment")
            }
            SectionTitle("Integrity")
            Text("Record ${record.recordHash}", style = Mono)
            Text("Key ${record.keyId} · device ${record.deviceId} #${record.deviceSeq}", style = Mono)
            receipt?.let { Text("Ledger entry ${it.entryHash}", style = Mono) }
        }
    }
}

fun fieldLabel(
    field: String,
    devs: List<Deviation>,
): String {
    val m = Regex("""^deviations\[([^\]]+)]\.(.+)$""").find(field) ?: return field
    val d = devs.firstOrNull { it.id == m.groupValues[1] } ?: m.groupValues[1].toIntOrNull()?.let { devs.getOrNull(it) }
    return d?.let { "${it.title} · ${m.groupValues[2]}" } ?: field
}

/** Writes an amendment: a reason and field-by-field corrections, signed apart from the record. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AmendScreen(
    record: SignedRecord,
    onSign: (String, List<AmendmentChange>) -> Unit,
    onBack: () -> Unit,
) {
    val p = Records.inspectionOf(record)
    val fields =
        buildList {
            add(Triple("remarks", "Remarks", p.remarks ?: ""))
            p.deviations.forEach { d ->
                add(Triple("deviations[${d.id}].milepost", "${d.title} · milepost", Milepost(d.milepost).format(3)))
                d.measurement?.let { add(Triple("deviations[${d.id}].measurement", "${d.title} · measurement", it.display)) }
                add(Triple("deviations[${d.id}].note", "${d.title} · note", d.note ?: ""))
            }
        }
    var reason by remember { mutableStateOf("") }
    var field by remember { mutableStateOf(fields.first()) }
    var value by remember { mutableStateOf("") }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Amend record") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
    ) { pad ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(pad)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                "The original record stays exactly as signed. Your amendment is stored apart from it, " +
                    "signed with your key, and shown beside it (213.241(j)(6)).",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SectionTitle("What to correct")
            fields.forEach { f ->
                FilterChip(field == f, onClick = {
                    field = f
                    value = f.third
                }, label = { Text(f.second) })
            }
            OutlinedTextField(field.third, {}, readOnly = true, label = { Text("As recorded") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value, { value = it }, label = { Text("Corrected value") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(reason, { reason = it }, label = { Text("Reason for the amendment") }, modifier = Modifier.fillMaxWidth(), minLines = 3)
            Button(
                onClick = { onSign(reason, listOf(AmendmentChange(field.first, field.third.ifBlank { null }, value))) },
                enabled = reason.isNotBlank() && value.isNotBlank() && value != field.third,
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text("Sign amendment") }
        }
    }
}

/** Records the repair of an open deviation, closing it and its slow order. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RepairScreen(
    deviation: Deviation,
    trackClass: TrackClass,
    onSign: (String, TrackClass?) -> Unit,
    onBack: () -> Unit,
) {
    var action by remember { mutableStateOf("") }
    var restore by remember { mutableStateOf(true) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Record repair")
                        Text("MP ${Milepost(deviation.milepost).format(2)} · ${deviation.title}", style = MaterialTheme.typography.bodyMedium)
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            InfoCard(accent = TieplateColors.Soon) {
                Text(deviation.remedy.description, fontWeight = FontWeight.Bold)
                Text("${deviation.cfr}" + (deviation.measurement?.let { " · measured ${it.display}" } ?: ""))
            }
            OutlinedTextField(action, {
                action = it
            }, label = {
                Text(
                    "Repair made",
                )
            }, placeholder = { Text("Replaced 3 ties and regaged to 4′ 8½″") }, modifier = Modifier.fillMaxWidth(), minLines = 3)
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilterChip(restore, onClick = { restore = !restore }, label = { Text("Restores ${trackClass.label} and lifts the slow order") })
            }
            Button(
                onClick = { onSign(action, if (restore) trackClass else null) },
                enabled = action.isNotBlank(),
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) {
                Text("Sign repair")
            }
        }
    }
}
