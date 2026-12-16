package tieplate.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import tieplate.app.domain.InspectionDraft
import tieplate.app.ui.components.InfoCard
import tieplate.app.ui.components.Pill
import tieplate.app.ui.components.SectionTitle
import tieplate.app.ui.components.StatusRow
import tieplate.app.ui.theme.TieplateColors
import tieplate.core.part213.DefectCatalog
import tieplate.core.part213.DefectGroup
import tieplate.core.part213.DefectType
import tieplate.core.record.InspectionMethod
import tieplate.core.record.InspectionType
import tieplate.core.record.ReferenceData
import tieplate.core.units.Milepost

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun InspectionScreen(
    draft: InspectionDraft,
    ref: ReferenceData,
    hereMp: Long?,
    onChange: ((InspectionDraft) -> InspectionDraft) -> Unit,
    onExtendToHere: () -> Unit,
    onAddDefect: () -> Unit,
    onOpenDeviation: (String) -> Unit,
    onReview: () -> Unit,
    onDiscard: () -> Unit,
    onBack: () -> Unit,
) {
    var confirmDiscard by remember { mutableStateOf(false) }
    val line = ref.lines.first { it.id == draft.lineId }
    val tracks =
        ref.segments
            .filter { it.lineId == draft.lineId }
            .map { it.trackName }
            .distinct()
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Inspection")
                        Text(line.name, style = MaterialTheme.typography.bodyMedium)
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = { IconButton(onClick = { confirmDiscard = true }) { Icon(Icons.Filled.Delete, "Discard draft") } },
            )
        },
        bottomBar = {
            Surface(shadowElevation = 8.dp) {
                Button(
                    onClick = onReview,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                            .height(56.dp),
                ) { Text("Review and sign") }
            }
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = onAddDefect, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Defect") })
        },
    ) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 120.dp)) {
            item {
                InfoCard {
                    Text("Limits", style = MaterialTheme.typography.titleMedium)
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                        MpField("From MP", draft.fromMp, Modifier.weight(1f)) { v -> onChange { it.copy(fromMp = v) } }
                        Spacer(Modifier.width(10.dp))
                        MpField("To MP", draft.toMp, Modifier.weight(1f)) { v -> onChange { it.copy(toMp = v) } }
                        IconButton(onClick = onExtendToHere, enabled = hereMp != null) { Icon(Icons.Filled.MyLocation, "Set To MP from GPS") }
                    }
                    hereMp?.let {
                        Text(
                            "Now at MP ${Milepost(it).format(2)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    SectionTitle("Segments covered")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ref.segments.filter { it.lineId == draft.lineId }.forEach { seg ->
                            FilterChip(
                                selected = seg.id in draft.segmentIds,
                                onClick = {
                                    onChange { d -> d.copy(segmentIds = if (seg.id in d.segmentIds) d.segmentIds - seg.id else d.segmentIds + seg.id) }
                                },
                                label = { Text("${seg.name} · ${seg.trackClass.label}") },
                            )
                        }
                    }
                }
            }
            item {
                Spacer(Modifier.height(12.dp))
                InfoCard {
                    Text("Inspection", style = MaterialTheme.typography.titleMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                        InspectionType.entries.forEach { t ->
                            FilterChip(draft.type == t, onClick = { onChange { it.copy(type = t) } }, label = { Text("${t.label} (${t.cfr})") })
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        InspectionMethod.entries.forEach { m ->
                            FilterChip(draft.method == m, onClick = { onChange { it.copy(method = m) } }, label = { Text(m.label) })
                        }
                    }
                    SectionTitle("Tracks traversed · 213.233(b)(4)")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        tracks.forEach { t ->
                            FilterChip(
                                selected = t in draft.tracksTraversed,
                                onClick = {
                                    onChange { d ->
                                        d.copy(
                                            tracksTraversed =
                                                if (t in
                                                    d.tracksTraversed
                                                ) {
                                                    d.tracksTraversed - t
                                                } else {
                                                    d.tracksTraversed + t
                                                },
                                        )
                                    }
                                },
                                label = { Text(t) },
                            )
                        }
                    }
                }
            }
            item { SectionTitle("Deviations (${draft.deviations.size})") }
            if (draft.deviations.isEmpty()) {
                item {
                    Text(
                        "No deviations yet. Tap Defect when you find one; the app shows what the track class allows.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(draft.deviations, key = { it.id }) { d ->
                val c = draft.classAt(ref, d.milepost)
                val advice = d.advice(c)
                val option = d.chosenOption(c)
                StatusRow(
                    TieplateColors.of(advice.severity),
                    "MP ${Milepost(d.milepost).format(2)} · ${d.defect.title}",
                    subtitle =
                        listOfNotNull(
                            d.value?.let {
                                tieplate.core.part213.RemedialAdvisor
                                    .fmt(it, d.defect.measure!!.unit)
                            },
                            option?.label ?: "Choose a remedial action",
                        ).joinToString(" · "),
                    detail =
                        "${d.defect.cfr} · ${c.label}" + if (d.photos.isNotEmpty()) " · ${d.photos.size} photo${if (d.photos.size > 1) "s" else ""}" else "",
                    modifier = Modifier.clickable { onOpenDeviation(d.id) },
                ) { option?.freightMph?.let { Pill("$it mph", TieplateColors.Soon) } }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            item {
                SectionTitle("Remarks")
                OutlinedTextField(
                    draft.remarks,
                    { v -> onChange { it.copy(remarks = v) } },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    placeholder = { Text(if (draft.deviations.isEmpty()) "No exceptions taken." else "Optional") },
                )
            }
        }
    }
    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Discard this draft?") },
            text = { Text("The draft is not signed, so nothing has been recorded yet. Discarding removes it from this device.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDiscard = false
                    onDiscard()
                }) { Text("Discard") }
            },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Keep") } },
        )
    }
}

@Composable
private fun MpField(
    label: String,
    value: Long,
    modifier: Modifier,
    onValue: (Long) -> Unit,
) {
    var text by remember(value) { mutableStateOf(Milepost(value).format(3)) }
    OutlinedTextField(
        text,
        { t ->
            text = t
            Milepost.parse(t)?.let { onValue(it.thousandths) }
        },
        label = { Text(label) },
        singleLine = true,
        modifier = modifier,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )
}

/** Part 213 defects, searchable and grouped. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DefectPickerScreen(
    onPick: (DefectType) -> Unit,
    onBack: () -> Unit,
) {
    var q by remember { mutableStateOf("") }
    val results = DefectCatalog.search(q).groupBy { it.group }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("What did you find?") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            OutlinedTextField(
                q,
                { q = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                placeholder = { Text("Search defects or CFR section") },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                singleLine = true,
            )
            LazyColumn(contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 32.dp)) {
                DefectGroup.entries.forEach { g ->
                    val list = results[g].orEmpty()
                    if (list.isNotEmpty()) {
                        item(key = g.name) { SectionTitle(g.label) }
                        items(list, key = { it.code }) { d ->
                            Row(
                                Modifier.fillMaxWidth().clickable { onPick(d) }.padding(vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(d.title, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        d.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(d.cfr, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        }
    }
}
