package tieplate.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tieplate.app.AppContainer
import tieplate.app.data.ApiClient
import tieplate.app.data.LocalRecord
import tieplate.app.data.ReceiptEntity
import tieplate.app.data.Session
import tieplate.app.domain.DraftDeviation
import tieplate.app.domain.InspectionDraft
import tieplate.app.location.Fix
import tieplate.app.location.GpsLocationSource
import tieplate.app.location.SimulatedRun
import tieplate.core.api.Role
import tieplate.core.demo.DemoHistory
import tieplate.core.demo.DemoRailroad
import tieplate.core.ledger.Records
import tieplate.core.ledger.SignedRecord
import tieplate.core.ledger.SigningKey
import tieplate.core.lrs.LineNetwork
import tieplate.core.lrs.LinearLocation
import tieplate.core.lrs.LinearReferencer
import tieplate.core.part213.TrackClass
import tieplate.core.record.AmendmentChange
import tieplate.core.record.ReferenceData
import tieplate.core.record.TrackSegment
import tieplate.core.state.OpenDefect
import tieplate.core.state.SegmentStatus
import tieplate.core.state.TrackState
import tieplate.core.units.Milepost
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

/** Where the device is on the railroad. */
data class Here(
    val fix: Fix? = null,
    val location: LinearLocation? = null,
    val lineName: String? = null,
    val segment: TrackSegment? = null,
    val nearestLineMeters: Double? = null,
) {
    val onRailroad: Boolean get() = location != null
}

data class SyncUi(
    val running: Boolean = false,
    val pending: Int = 0,
    val oldestPending: String? = null,
    val lastSyncAt: Long = 0,
    val error: String? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(
    private val c: AppContainer,
) : ViewModel() {
    private val repo = c.repo

    private fun <T> Flow<T>.state(initial: T): StateFlow<T> = stateIn(viewModelScope, SharingStarted.Eagerly, initial)

    val session: StateFlow<Session?> = c.settings.session
    val reference: StateFlow<ReferenceData?> = repo.reference.state(null)
    val localRecords: StateFlow<List<LocalRecord>> = repo.records.state(emptyList())
    val records: StateFlow<List<SignedRecord>> = localRecords.map { l -> l.map { it.record } }.state(emptyList())
    val receipts: StateFlow<Map<String, ReceiptEntity>> = repo.receipts.state(emptyMap())
    val draft: StateFlow<InspectionDraft?> = repo.draft.state(null)

    /** In the demo the device is not on the demo railroad, so it rides a simulated hi-rail run. */
    val simulate =
        MutableStateFlow(
            c.settings.session.value
                ?.mode == Session.Mode.DEMO,
        )
    val locationPermission = MutableStateFlow(false)

    private val fixes: Flow<Fix?> =
        combine(simulate, reference, locationPermission) { sim, ref, perm -> Triple(sim, ref, perm) }
            .flatMapLatest { (sim, ref, perm) ->
                when {
                    ref == null -> emptyFlow()
                    sim -> SimulatedRun(LinearReferencer(ref.lines.first()), Milepost(8_900), mph = 22.0).fixes()
                    perm -> GpsLocationSource(c.context).fixes()
                    else -> emptyFlow()
                }
            }

    val here: StateFlow<Here> = combine(fixes, reference) { fix, ref -> locate(fix, ref) }.state(Here())

    val today: StateFlow<LocalDate> =
        reference
            .map { ref -> LocalDate.now(c.clock.withZone(ZoneId.of(ref?.railroad?.timezone ?: "UTC"))) }
            .state(LocalDate.now(c.clock))

    val statuses: StateFlow<List<SegmentStatus>> =
        combine(reference, records, today) { ref, recs, t ->
            if (ref == null) emptyList() else TrackState.segmentStatuses(ref, recs, t).sortedBy { TrackState.urgency.indexOf(it.worst) }
        }.state(emptyList())

    val openDefects: StateFlow<List<OpenDefect>> = records.map { TrackState.openDefects(it) }.state(emptyList())

    private val syncRunning = MutableStateFlow(false)
    private val syncTick = MutableStateFlow(0)
    val sync: StateFlow<SyncUi> =
        combine(syncRunning, repo.pendingCount, repo.oldestPending, syncTick) { running, n, oldest, _ ->
            SyncUi(running, n, oldest, c.settings.lastSyncAt, c.settings.lastSyncError)
        }.state(SyncUi())

    val message = MutableStateFlow<String?>(null)

    val versionLabel: String get() = c.versionLabel
    val deviceId: String get() = c.settings.deviceId
    val keyId: String get() = runCatching { c.keys.signingKey().keyId }.getOrDefault("unavailable")

    private fun locate(
        fix: Fix?,
        ref: ReferenceData?,
    ): Here {
        if (fix == null || ref == null) return Here(fix)
        val net = LineNetwork(ref.lines)
        val loc = net.locate(fix.point, maxOffsetMeters = 75.0)
        if (loc == null) {
            val nearest = net.referencers.minOfOrNull { it.locate(fix.point).offsetMeters }
            return Here(fix, nearestLineMeters = nearest)
        }
        val line = ref.lines.first { it.id == loc.lineId }
        val seg =
            ref.segments.firstOrNull {
                it.lineId == loc.lineId && it.trackType == tieplate.core.part213.TrackType.MAIN &&
                    loc.milepost.thousandths in it.fromMp..it.toMp
            }
        return Here(fix, loc, line.name, seg, loc.offsetMeters)
    }

    // ------------------------------------------------------------------ session

    /** Loads the fictional demo railroad and its signed history, then signs in; the Run screen opens with everything ready. */
    fun startDemo() =
        viewModelScope.launch {
            repo.saveReference(DemoRailroad.reference)
            if (records.value.isEmpty()) {
                val today = LocalDate.now(c.clock.withZone(ZoneId.of(DemoRailroad.railroad.timezone)))
                val history =
                    withContext(Dispatchers.Default) {
                        DemoHistory(today, SigningKey.generate(), SigningKey.generate(), versionLabel).generate()
                    }
                repo.storeDemo(history)
            }
            simulate.value = true
            c.settings.save(
                Session(
                    mode = Session.Mode.DEMO,
                    userId = DemoRailroad.inspector.userId,
                    username = "demo.inspector",
                    displayName = DemoRailroad.inspector.name,
                    qualification = DemoRailroad.inspector.qualification,
                    role = Role.INSPECTOR.name,
                    railroadId = DemoRailroad.RAILROAD_ID,
                    railroadName = DemoRailroad.railroad.name,
                ),
            )
        }

    fun login(
        serverUrl: String,
        username: String,
        password: String,
        onDone: (String?) -> Unit,
    ) = viewModelScope.launch {
        val url = serverUrl.trim().trimEnd('/').let { if (it.startsWith("http")) it else "https://$it" }
        val result =
            runCatching {
                val res = ApiClient(url, { null }).login(username, password)
                val s =
                    Session(
                        Session.Mode.SERVER,
                        url,
                        res.token,
                        res.user.id,
                        res.user.username,
                        res.user.displayName,
                        res.user.qualification,
                        res.user.role.name,
                        res.user.railroadId,
                        res.user.railroadName,
                    )
                c.settings.save(s)
                val api = ApiClient(url, { s.token })
                api.registerKey(c.settings.deviceId, c.keys.signingKey().publicKey)
                c.settings.save(s.copy(keyRegistered = true))
                repo.saveReference(api.reference())
                simulate.value = false
            }
        onDone(result.exceptionOrNull()?.let { it.message ?: "Could not sign in" })
        if (result.isSuccess) syncNow()
    }

    fun signOut() {
        c.settings.save(null)
    }

    // ------------------------------------------------------------------ drafts

    /** Starts a draft at the current milepost (or reuses the open one) and calls [onReady] once it is saved. */
    fun startInspection(onReady: () -> Unit) =
        viewModelScope.launch {
            val ref = reference.value ?: return@launch
            if (draft.value != null) {
                onReady()
                return@launch
            }
            val h = here.value
            val lineId = h.location?.lineId ?: ref.lines.first().id
            val mp = h.location?.milepost?.thousandths ?: ref.segments.first { it.lineId == lineId }.fromMp
            val segs = ref.segments.filter { it.lineId == lineId && it.trackName == "Main" && mp in it.fromMp..it.toMp }
            repo.saveDraft(
                InspectionDraft(
                    lineId = lineId,
                    segmentIds = segs.map { it.id },
                    startedAt = Records.timestamp(c.clock.instant()),
                    fromMp = mp,
                    toMp = mp,
                    tracksTraversed = listOf("Main"),
                ),
            )
            draft.first { it != null }
            onReady()
        }

    fun updateDraft(transform: (InspectionDraft) -> InspectionDraft) =
        viewModelScope.launch {
            val d = draft.value ?: return@launch
            repo.saveDraft(transform(d))
        }

    /** Sets the end milepost from GPS and selects the segments the run covered. */
    fun extendToHere() =
        updateDraft { d ->
            val ref = reference.value ?: return@updateDraft d
            val loc = here.value.location?.takeIf { it.lineId == d.lineId } ?: return@updateDraft d
            val to = loc.milepost.thousandths
            d.copy(toMp = to, segmentIds = coveredSegments(ref, d.copy(toMp = to)).map { it.id }.ifEmpty { d.segmentIds })
        }

    /** Segments the run has covered end to end on the tracks traversed, counted the same way as the server. */
    fun coveredSegments(
        ref: ReferenceData,
        d: InspectionDraft,
    ): List<TrackSegment> = d.tracksTraversed.flatMap { track -> TrackState.segmentsCovered(ref.segments, d.lineId, track, d.fromMp, d.toMp) }

    fun newDeviation(code: String): DraftDeviation {
        val loc = here.value.location
        val d = draft.value
        val mp = loc?.takeIf { it.lineId == d?.lineId }?.milepost?.thousandths ?: d?.toMp ?: 0
        return DraftDeviation(
            code = code,
            milepost = mp,
            latE6 =
                here.value.fix
                    ?.point
                    ?.latE6,
            lonE6 =
                here.value.fix
                    ?.point
                    ?.lonE6,
        )
    }

    fun saveDeviation(dev: DraftDeviation) =
        updateDraft { d ->
            val list = d.deviations.filterNot { it.id == dev.id } + dev
            d.copy(deviations = list.sortedBy { it.milepost })
        }

    fun removeDeviation(id: String) = updateDraft { d -> d.copy(deviations = d.deviations.filterNot { it.id == id }) }

    fun discardDraft() = viewModelScope.launch { draft.value?.let { repo.discardDraft(it.id) } }

    fun addPhoto(
        file: File,
        onAdded: (tieplate.core.record.PhotoRef) -> Unit,
    ) = viewModelScope.launch {
        onAdded(repo.addPhoto(file))
    }

    fun photoFile(sha: String) = repo.photoFile(sha)

    // ------------------------------------------------------------------ signing

    fun signDraft(onSigned: (SignedRecord) -> Unit) =
        viewModelScope.launch {
            val s = session.value ?: return@launch
            val ref = reference.value ?: return@launch
            val d = draft.value ?: return@launch
            val rec = repo.signInspection(s, ref, d)
            onSigned(rec)
            syncNow()
        }

    fun signAmendment(
        target: SignedRecord,
        reason: String,
        changes: List<AmendmentChange>,
        onSigned: (SignedRecord) -> Unit,
    ) = viewModelScope.launch {
        val s = session.value ?: return@launch
        onSigned(repo.signAmendment(s, target, reason, changes))
        syncNow()
    }

    fun signRemediation(
        inspection: SignedRecord,
        deviationId: String,
        action: String,
        restores: TrackClass?,
        onSigned: (SignedRecord) -> Unit,
    ) = viewModelScope.launch {
        val s = session.value ?: return@launch
        val ref = reference.value ?: return@launch
        onSigned(repo.signRemediation(s, ref, inspection, deviationId, action, restores))
        syncNow()
    }

    // ------------------------------------------------------------------ sync

    fun syncNow() =
        viewModelScope.launch {
            if (session.value?.mode != Session.Mode.SERVER) return@launch
            syncRunning.value = true
            val outcome = c.sync.sync()
            syncRunning.value = false
            syncTick.value++
            if (outcome.error != null) message.value = outcome.error
        }

    suspend fun awaitReference(): ReferenceData = reference.first { it != null }!!

    fun record(id: String): SignedRecord? = records.value.firstOrNull { it.recordId == id }
}
