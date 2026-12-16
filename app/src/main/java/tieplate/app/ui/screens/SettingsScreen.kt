package tieplate.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import tieplate.app.data.Session
import tieplate.app.ui.SyncUi
import tieplate.app.ui.components.InfoCard
import tieplate.app.ui.components.KeyValue
import tieplate.app.ui.components.SectionTitle

@Composable
fun SettingsScreen(
    session: Session,
    keyId: String,
    deviceId: String,
    version: String,
    sync: SyncUi,
    simulate: Boolean,
    onSimulate: (Boolean) -> Unit,
    onSync: () -> Unit,
    onSignOut: () -> Unit,
    contentPadding: PaddingValues = PaddingValues(),
) {
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = contentPadding.calculateTopPadding(), bottom = contentPadding.calculateBottomPadding() + 24.dp),
    ) {
        SectionTitle("Signed in")
        InfoCard {
            KeyValue("Name", session.displayName)
            KeyValue("Username", session.username)
            KeyValue("Role", session.role.lowercase().replaceFirstChar { it.uppercase() })
            session.qualification?.let { KeyValue("Qualification", it) }
            KeyValue("Railroad", session.railroadName)
            KeyValue("Server", if (session.mode == Session.Mode.DEMO) "Demo (offline)" else session.serverUrl)
        }
        SectionTitle("This device")
        InfoCard {
            KeyValue("Signing key", keyId)
            KeyValue("Device", deviceId)
            KeyValue("Key storage", "Ed25519, wrapped by the Android Keystore")
            KeyValue("Waiting", "${sync.pending} record(s)")
            sync.error?.let { KeyValue("Last upload", it) }
        }
        if (session.mode == Session.Mode.SERVER) {
            Spacer(Modifier.height(10.dp))
            Button(onClick = onSync, modifier = Modifier.fillMaxWidth()) { Text("Upload now") }
        }
        SectionTitle("Location")
        InfoCard {
            androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Simulated hi-rail run", style = MaterialTheme.typography.titleMedium)
                    Text("Ride the first line at 22 mph instead of using GPS. For training and demos.", style = MaterialTheme.typography.bodySmall)
                }
                Switch(simulate, onSimulate)
            }
        }
        SectionTitle("About")
        InfoCard {
            KeyValue("Version", version)
            KeyValue("License", "GNU AGPL-3.0")
            KeyValue("Rules", "49 CFR Part 213, eCFR as of 2026-12-14")
            Text(
                "Tieplate helps keep records under 49 CFR 213.241. It does not replace the judgment of a person designated under § 213.7.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        OutlinedButton(onClick = onSignOut, modifier = Modifier.fillMaxWidth()) { Text("Sign out") }
    }
}
