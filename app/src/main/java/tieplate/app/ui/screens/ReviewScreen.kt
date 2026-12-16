package tieplate.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import tieplate.app.domain.InspectionDraft
import tieplate.app.ui.components.InfoCard
import tieplate.app.ui.components.KeyValue
import tieplate.app.ui.components.Pill
import tieplate.app.ui.components.SectionTitle
import tieplate.app.ui.components.StatusRow
import tieplate.app.ui.theme.Mono
import tieplate.app.ui.theme.TieplateColors
import tieplate.core.ledger.SignedRecord
import tieplate.core.record.ReferenceData
import tieplate.core.units.Milepost

/** What 213.241(b) requires of the record, shown back before it is signed. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewScreen(
    draft: InspectionDraft,
    ref: ReferenceData,
    inspector: String,
    qualification: String?,
    onSign: () -> Unit,
    onBack: () -> Unit,
) {
    var confirm by remember { mutableStateOf(false) }
    val problems = draft.problems(ref)
    val line = ref.lines.first { it.id == draft.lineId }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Review and sign") },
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
            InfoCard {
                Text("Track inspection record", style = MaterialTheme.typography.titleLarge)
                Text("49 CFR 213.241(b)", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(10.dp))
                KeyValue("Author", inspector + (qualification?.let { ", $it" } ?: ""))
                KeyValue("Track", "${draft.trackName} · ${draft.trackClass(ref).label}")
                KeyValue(
                    "Location",
                    "${line.name}, MP ${Milepost(minOf(draft.fromMp, draft.toMp)).format(2)}–${Milepost(maxOf(draft.fromMp, draft.toMp)).format(2)}",
                )
                KeyValue("Segments", draft.segments(ref).joinToString { it.name }.ifBlank { "None selected" })
                KeyValue("Inspection", "${draft.type.label} · ${draft.method.label}")
                KeyValue("Tracks traversed", draft.tracksTraversed.joinToString().ifBlank { "—" })
            }
            SectionTitle("Deviations and remedial action")
            if (draft.deviations.isEmpty()) {
                StatusRow(TieplateColors.Ok, "No exceptions taken", subtitle = draft.remarks.ifBlank { "No deviations found on the segments covered." })
            }
            draft.deviations.forEach { d ->
                val c = draft.classAt(ref, d.milepost)
                val o = d.chosenOption(c)
                StatusRow(
                    TieplateColors.of(d.advice(c).severity),
                    "MP ${Milepost(d.milepost).format(2)} · ${d.defect.title}",
                    subtitle = o?.let { d.description.ifBlank { it.label } } ?: "No remedial action chosen",
                    detail =
                        "${d.defect.cfr}" + (d.value?.let { " · measured ${tieplate.core.part213.RemedialAdvisor.fmt(it, d.defect.measure!!.unit)}" } ?: ""),
                ) { o?.freightMph?.let { Pill("$it mph", TieplateColors.Soon) } }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            if (problems.isNotEmpty()) {
                SectionTitle("Before you sign")
                problems.forEach { Text("• $it", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 2.dp)) }
            }
            Spacer(Modifier.height(20.dp))
            Button(onClick = { confirm = true }, enabled = problems.isEmpty(), modifier = Modifier.fillMaxWidth().height(60.dp)) {
                Icon(Icons.Filled.Lock, null)
                Spacer(Modifier.width(8.dp))
                Text("Sign and lock", fontWeight = FontWeight.Bold)
            }
            Text(
                "Signing seals this record with your key and stores it on this device right away. It can never be edited; " +
                    "corrections are made as separate amendments that show your name.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            icon = { Icon(Icons.Filled.Lock, null) },
            title = { Text("Sign as $inspector?") },
            text = { Text("You certify that you made this inspection and that the record is accurate. The signed record cannot be changed.") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    onSign()
                }) { Text("Sign") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SignedScreen(
    record: SignedRecord,
    uploaded: Boolean,
    onDone: () -> Unit,
) {
    Scaffold { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(Icons.Filled.CheckCircle, null, tint = TieplateColors.Ok, modifier = Modifier.size(84.dp))
            Text("Signed and locked", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 12.dp))
            Text(
                if (uploaded) "Stored on this device and received by the server." else "Stored on this device. It uploads as soon as there is signal.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
            Spacer(Modifier.height(20.dp))
            InfoCard {
                KeyValue("Signed", record.signedAt.replace('T', ' ').removeSuffix("Z") + " UTC")
                KeyValue("Key", record.keyId)
                KeyValue("Device record", "#${record.deviceSeq}")
                Text(
                    "Record hash",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
                Text(record.recordHash, style = Mono)
            }
            Spacer(Modifier.height(24.dp))
            Row { Button(onClick = onDone, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text("Done") } }
        }
    }
}
