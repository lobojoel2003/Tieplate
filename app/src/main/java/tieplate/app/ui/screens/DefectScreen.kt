package tieplate.app.ui.screens

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import tieplate.app.domain.DraftDeviation
import tieplate.app.ui.components.InfoCard
import tieplate.app.ui.components.SectionTitle
import tieplate.app.ui.theme.TieplateColors
import tieplate.core.part213.MeasureUnit
import tieplate.core.part213.RemedialAdvisor
import tieplate.core.part213.RemedialType
import tieplate.core.part213.TrackClass
import tieplate.core.record.RailSide
import tieplate.core.units.Milepost
import java.io.File

private val fractions = listOf("⅛" to " 1/8", "¼" to " 1/4", "⅜" to " 3/8", "½" to " 1/2", "⅝" to " 5/8", "¾" to " 3/4", "⅞" to " 7/8")

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DefectScreen(
    dev: DraftDeviation,
    trackClass: TrackClass,
    photoFile: (String) -> File,
    onChange: (DraftDeviation) -> Unit,
    onTakePhoto: () -> Unit,
    onSave: () -> Unit,
    onDelete: () -> Unit,
    onBack: () -> Unit,
) {
    val d = dev.defect
    val advice = dev.advice(trackClass)
    val color = TieplateColors.of(advice.severity)
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(d.title)
                        Text("49 CFR ${d.cfr} · ${trackClass.label}", style = MaterialTheme.typography.bodyMedium)
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = { IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, "Remove deviation") } },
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                var mpText by androidx.compose.runtime.remember(dev.id) { androidx.compose.runtime.mutableStateOf(Milepost(dev.milepost).format(3)) }
                OutlinedTextField(
                    mpText,
                    { t ->
                        mpText = t
                        Milepost.parse(t)?.let { onChange(dev.copy(milepost = it.thousandths)) }
                    },
                    label = { Text("Milepost") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                d.measure?.let { m ->
                    Spacer(Modifier.width(10.dp))
                    OutlinedTextField(
                        dev.valueText,
                        { onChange(dev.copy(valueText = it)) },
                        label = { Text(m.prompt) },
                        placeholder = { Text(m.example) },
                        singleLine = true,
                        modifier = Modifier.weight(1.3f),
                        suffix = {
                            Text(
                                if (m.unit == MeasureUnit.SIXTEENTHS_INCH) {
                                    "in"
                                } else if (m.unit == MeasureUnit.PERCENT_HEAD_AREA) {
                                    "%"
                                } else {
                                    ""
                                },
                            )
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = if (m.unit == MeasureUnit.SIXTEENTHS_INCH) KeyboardType.Text else KeyboardType.Number),
                    )
                }
            }
            if (d.measure?.unit == MeasureUnit.SIXTEENTHS_INCH) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
                    fractions.forEach { (glyph, text) ->
                        FilterChip(
                            false,
                            onClick = { onChange(dev.copy(valueText = dev.valueText.substringBefore(' ').trim() + text)) },
                            label = { Text(glyph) },
                        )
                    }
                }
            }
            if (d.asksSharpCurveOrTurnout) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                    Switch(dev.sharpCurveOrTurnout, { onChange(dev.copy(sharpCurveOrTurnout = it)) })
                    Spacer(Modifier.width(10.dp))
                    Text("In a turnout or a curve over 2°")
                }
            }
            if (d.rule is tieplate.core.part213.DefectRule.Rail && (d.rule as tieplate.core.part213.DefectRule.Rail).kind.allowsBreakOut) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                    Switch(dev.breakOut, { onChange(dev.copy(breakOut = it)) })
                    Spacer(Modifier.width(10.dp))
                    Text("Break out in the rail head")
                }
            }
            SectionTitle("Rail")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RailSide.entries.forEach { r ->
                    FilterChip(dev.rail == r, onClick = { onChange(dev.copy(rail = r)) }, label = {
                        Text(
                            if (r ==
                                RailSide.NOT_APPLICABLE
                            ) {
                                "Not rail-specific"
                            } else {
                                r.label
                            },
                        )
                    })
                }
            }

            Spacer(Modifier.height(16.dp))
            InfoCard(accent = color) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!advice.compliant) Icon(Icons.Filled.Warning, null, tint = color, modifier = Modifier.size(22.dp))
                    if (!advice.compliant) Spacer(Modifier.width(8.dp))
                    Text(advice.headline, style = MaterialTheme.typography.titleMedium, color = color, fontWeight = FontWeight.Bold)
                }
                advice.maxFreightMph?.takeIf { !advice.compliant }?.let {
                    Text(
                        "$it mph",
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Black,
                        color = color,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Text(
                        "maximum freight speed" + (
                            advice.maxPassengerMph
                                ?.takeIf { p ->
                                    p != it
                                }?.let { p -> ", $p mph passenger" } ?: ""
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(advice.detail, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
                if (advice.needsReview) {
                    Text(
                        "Rail table entries are suggestions for the § 213.7 designated person to confirm against 213.113(c).",
                        style = MaterialTheme.typography.bodySmall,
                        color = TieplateColors.AmberDark,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }

            if (advice.options.isNotEmpty()) {
                SectionTitle("Remedial action")
                advice.options.forEachIndexed { i, o ->
                    val selected = dev.optionIndex == i
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        border =
                            BorderStroke(
                                if (selected) 2.dp else 1.dp,
                                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            ),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable { onChange(dev.copy(optionIndex = i, mphOverride = null)) },
                    ) {
                        Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected, onClick = { onChange(dev.copy(optionIndex = i, mphOverride = null)) })
                            Column(Modifier.weight(1f)) {
                                Text(o.label, style = MaterialTheme.typography.titleMedium)
                                Text(o.type.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            o.freightMph?.let { Text("$it mph", fontWeight = FontWeight.Black, color = TieplateColors.Soon) }
                        }
                    }
                }
                val chosen = dev.optionIndex?.let { advice.options.getOrNull(it) }
                if (chosen?.type == RemedialType.SLOW_ORDER || chosen?.type == RemedialType.OTHER) {
                    OutlinedTextField(
                        dev.mphOverride?.toString() ?: chosen.freightMph?.toString() ?: "",
                        { t -> onChange(dev.copy(mphOverride = t.toIntOrNull())) },
                        label = { Text("Speed limit, mph") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    )
                }
                if (chosen?.type == RemedialType.RAIL_REMEDIAL_ACTION || chosen?.type == RemedialType.CLASS_1_30_DAY) {
                    OutlinedTextField(
                        dev.authorizedBy ?: "",
                        { onChange(dev.copy(authorizedBy = it)) },
                        label = { Text("Authorized by (§ 213.7(a) designated person)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    )
                }
                OutlinedTextField(
                    dev.description,
                    { onChange(dev.copy(description = it)) },
                    label = { Text("What you did") },
                    placeholder = { Text(chosen?.label ?: "") },
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                )
            }

            SectionTitle("Photos and notes")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                dev.photos.forEach { p -> Thumbnail(photoFile(p.sha256)) }
                OutlinedButton(onClick = onTakePhoto) {
                    Icon(Icons.Filled.PhotoCamera, null)
                    Spacer(Modifier.width(6.dp))
                    Text("Photo")
                }
            }
            OutlinedTextField(
                dev.note,
                { onChange(dev.copy(note = it)) },
                label = { Text("Note") },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                minLines = 2,
            )
            Spacer(Modifier.height(18.dp))
            val problem = dev.problem(trackClass)
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(bottom = 8.dp)) }
            Button(onClick = onSave, enabled = problem == null, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text("Save deviation") }
            Text(
                "Measured ${RemedialAdvisor
                    .fmt(
                        dev.value,
                        d.measure?.unit ?: MeasureUnit.COUNT,
                    ).takeIf { dev.value != null } ?: "—"} at MP ${Milepost(dev.milepost).format(3)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun Thumbnail(file: File) {
    val bmp =
        androidx.compose.runtime.remember(file) {
            runCatching { BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = 8 })?.asImageBitmap() }.getOrNull()
        }
    if (bmp != null) {
        Image(bmp, null, contentScale = ContentScale.Crop, modifier = Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)))
    }
}
