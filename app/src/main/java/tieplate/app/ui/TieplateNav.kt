package tieplate.app.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Train
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import tieplate.app.ui.screens.AmendScreen
import tieplate.app.ui.screens.DefectPickerScreen
import tieplate.app.ui.screens.DefectScreen
import tieplate.app.ui.screens.InspectionScreen
import tieplate.app.ui.screens.Logo
import tieplate.app.ui.screens.RecordDetailScreen
import tieplate.app.ui.screens.RecordsScreen
import tieplate.app.ui.screens.RepairScreen
import tieplate.app.ui.screens.ReviewScreen
import tieplate.app.ui.screens.RunScreen
import tieplate.app.ui.screens.SettingsScreen
import tieplate.app.ui.screens.SetupScreen
import tieplate.app.ui.screens.SignedScreen
import tieplate.app.ui.theme.TieplateColors
import tieplate.core.ledger.Records
import java.io.File
import java.util.UUID

private val tabs =
    listOf(
        Triple("run", "Run", Icons.Filled.Train),
        Triple("records", "Records", Icons.AutoMirrored.Filled.List),
        Triple("settings", "Settings", Icons.Filled.Settings),
    )

@Composable
fun TieplateNav(vm: MainViewModel) {
    val session by vm.session.collectAsState()
    if (session == null) {
        SetupScreen(vm.versionLabel, onLogin = { s, u, p, done -> vm.login(s, u, p, done) }, onDemo = { vm.startDemo() })
        return
    }
    val nav = rememberNavController()
    val ref by vm.reference.collectAsState()
    val draft by vm.draft.collectAsState()
    val context = LocalContext.current
    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
            vm.locationPermission.value = r.values.any { it }
        }
    LaunchedEffect(session?.mode) {
        permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }
    val refNow = ref ?: return

    NavHost(nav, startDestination = "tabs") {
        composable("tabs") { MainTabs(vm, nav) }
        composable("inspection") {
            // The draft is saved before this screen opens; it is gone only after discard or signing.
            val d =
                draft ?: run {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    return@composable
                }
            val here by vm.here.collectAsState()
            InspectionScreen(
                d,
                refNow,
                here.location
                    ?.takeIf { it.lineId == d.lineId }
                    ?.milepost
                    ?.thousandths,
                onChange = { vm.updateDraft(it) },
                onExtendToHere = { vm.extendToHere() },
                onAddDefect = { nav.navigate("picker") },
                onOpenDeviation = { nav.navigate("defect/$it") },
                onReview = { nav.navigate("review") },
                onDiscard = {
                    vm.discardDraft()
                    nav.popBackStack("tabs", false)
                },
                onBack = { nav.popBackStack() },
            )
        }
        composable("picker") {
            DefectPickerScreen(onPick = { d -> nav.navigate("defect/new:${d.code}") { popUpTo("inspection") } }, onBack = { nav.popBackStack() })
        }
        composable("defect/{id}") { entry ->
            val id = entry.arguments?.getString("id") ?: return@composable
            val d = draft ?: return@composable
            var dev by remember(id) {
                mutableStateOf<tieplate.app.domain.DraftDeviation?>(
                    if (id.startsWith("new:")) vm.newDeviation(id.removePrefix("new:")) else d.deviations.firstOrNull { it.id == id },
                )
            }
            val current = dev ?: return@composable
            var pending by remember { mutableStateOf<File?>(null) }
            val camera =
                rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
                    val f = pending
                    if (ok && f != null) vm.addPhoto(f) { ref -> dev = dev?.let { it.copy(photos = it.photos + ref) } }
                }
            DefectScreen(
                current,
                d.classAt(refNow, current.milepost),
                vm::photoFile,
                onChange = { dev = it },
                onTakePhoto = {
                    val dir = File(context.filesDir, "photos").apply { mkdirs() }
                    val f = File(dir, "capture-${UUID.randomUUID()}.jpg")
                    pending = f
                    camera.launch(FileProvider.getUriForFile(context, context.packageName + ".photos", f))
                },
                onSave = {
                    vm.saveDeviation(current)
                    nav.popBackStack("inspection", false)
                },
                onDelete = {
                    vm.removeDeviation(current.id)
                    nav.popBackStack("inspection", false)
                },
                onBack = { nav.popBackStack() },
            )
        }
        composable("review") {
            val d = draft ?: return@composable
            val s = session ?: return@composable
            ReviewScreen(d, refNow, s.displayName, s.qualification, onSign = {
                vm.signDraft { rec -> nav.navigate("signed/${rec.recordId}") { popUpTo("tabs") } }
            }, onBack = { nav.popBackStack() })
        }
        composable("signed/{id}") { entry ->
            val records by vm.records.collectAsState()
            val receipts by vm.receipts.collectAsState()
            val rec = records.firstOrNull { it.recordId == entry.arguments?.getString("id") } ?: return@composable
            SignedScreen(rec, receipts.containsKey(rec.recordId), onDone = { nav.popBackStack("tabs", false) })
        }
        composable("record/{id}") { entry ->
            val records by vm.records.collectAsState()
            val receipts by vm.receipts.collectAsState()
            val rec = records.firstOrNull { it.recordId == entry.arguments?.getString("id") } ?: return@composable
            RecordDetailScreen(
                rec,
                records,
                receipts[rec.recordId],
                onAmend = { nav.navigate("amend/${rec.recordId}") },
                onRepair = { d -> nav.navigate("repair/${rec.recordId}/${d.id}") },
                onBack = { nav.popBackStack() },
            )
        }
        composable("amend/{id}") { entry ->
            val rec = vm.record(entry.arguments?.getString("id") ?: "") ?: return@composable
            AmendScreen(rec, onSign = { reason, changes -> vm.signAmendment(rec, reason, changes) { nav.popBackStack() } }, onBack = { nav.popBackStack() })
        }
        composable("repair/{id}/{dev}") { entry ->
            val rec = vm.record(entry.arguments?.getString("id") ?: "") ?: return@composable
            val p = Records.inspectionOf(rec)
            val dev = p.deviations.firstOrNull { it.id == entry.arguments?.getString("dev") } ?: return@composable
            RepairScreen(dev, p.trackClass, onSign = {
                action,
                restores,
                ->
                vm.signRemediation(rec, dev.id, action, restores) { nav.popBackStack() }
            }, onBack = { nav.popBackStack() })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainTabs(
    vm: MainViewModel,
    nav: NavHostController,
) {
    val inner = rememberNavController()
    val back by inner.currentBackStackEntryAsState()
    val current = back?.destination?.route ?: "run"
    val session by vm.session.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val message by vm.message.collectAsState()
    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            vm.message.value = null
        }
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Logo(30)
                        Spacer(Modifier.width(10.dp))
                        Text("Tieplate")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = TieplateColors.Navy, titleContentColor = Color.White),
            )
        },
        bottomBar = {
            NavigationBar {
                tabs.forEach { (route, label, icon) ->
                    NavigationBarItem(
                        selected = current == route,
                        onClick = {
                            inner.navigate(route) {
                                popUpTo("run")
                                launchSingleTop = true
                            }
                        },
                        icon = { Icon(icon, null) },
                        label = { Text(label) },
                    )
                }
            }
        },
    ) { pad ->
        NavHost(inner, startDestination = "run") {
            composable("run") {
                val here by vm.here.collectAsState()
                val statuses by vm.statuses.collectAsState()
                val defects by vm.openDefects.collectAsState()
                val sync by vm.sync.collectAsState()
                val draft by vm.draft.collectAsState()
                val sim by vm.simulate.collectAsState()
                RunScreen(
                    session?.railroadName ?: "",
                    here,
                    sim,
                    statuses,
                    defects,
                    sync,
                    draft != null,
                    draft?.deviations?.size ?: 0,
                    onStart = { vm.startInspection { nav.navigate("inspection") } },
                    onSync = { vm.syncNow() },
                    onDefect = { d -> nav.navigate("record/${d.recordId}") },
                    contentPadding = pad,
                )
            }
            composable("records") {
                val records by vm.records.collectAsState()
                val receipts by vm.receipts.collectAsState()
                RecordsScreen(records, receipts, onOpen = { nav.navigate("record/$it") }, contentPadding = pad)
            }
            composable("settings") {
                val sync by vm.sync.collectAsState()
                val sim by vm.simulate.collectAsState()
                val s = session ?: return@composable
                SettingsScreen(
                    s,
                    vm.keyId,
                    vm.deviceId,
                    vm.versionLabel,
                    sync,
                    sim,
                    onSimulate = { vm.simulate.value = it },
                    onSync = { vm.syncNow() },
                    onSignOut = { vm.signOut() },
                    contentPadding = pad,
                )
            }
        }
    }
}
