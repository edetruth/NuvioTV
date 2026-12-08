package com.nuvio.tv.ui.screens.sportslive

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.R
import com.nuvio.tv.core.auth.AuthManager
import com.nuvio.tv.core.sportslive.SportsLiveDisplayText
import com.nuvio.tv.core.sportslive.SportsLiveGameReadiness
import com.nuvio.tv.core.sportslive.SportsLiveGameWatch
import com.nuvio.tv.core.sportslive.SportsLiveLinkFailure
import com.nuvio.tv.core.sportslive.SportsLiveLinkMarks
import com.nuvio.tv.core.sportslive.SportsLiveMatchedEvents
import com.nuvio.tv.core.sportslive.SportsLiveReadyMark
import com.nuvio.tv.core.sportslive.SportsLiveToastKind
import com.nuvio.tv.core.sportslive.SportsLiveToasts
import com.nuvio.tv.core.sportslive.SportsLiveUnidentified
import com.nuvio.tv.core.sportslive.report.SportsLiveCrashReport
import com.nuvio.tv.core.sportslive.scores.EspnFeedHealth
import com.nuvio.tv.core.sportslive.report.SportsLiveReport
import com.nuvio.tv.core.sportslive.report.SportsLiveReportFiles
import com.nuvio.tv.core.sportslive.report.SportsLiveReportInput
import com.nuvio.tv.core.sportslive.report.SportsLiveReportKey
import com.nuvio.tv.core.sportslive.report.SportsLiveReportKeyAction
import com.nuvio.tv.core.sportslive.report.SportsLiveReportQrPrompt
import com.nuvio.tv.core.sportslive.report.SportsLiveReportTrail
import com.nuvio.tv.data.local.SportsLivePreferencesDataStore
import com.nuvio.tv.domain.model.AuthState
import com.nuvio.tv.domain.repository.AddonRepository
import com.nuvio.tv.ui.screens.player.LoggingDataSource
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Report a problem (#172): saves a privacy-safe snapshot of what the app is doing to a file the coordinator pulls over
 * adb ([SportsLiveReportFiles]), shows its summary as a QR code where adb is not at hand, and takes a short voice note.
 * Triggered by holding Play/Pause or Info ([SportsLiveReportKey], from MainActivity), from Hold OK → More… → Report a
 * problem on a Sports & Live row or in the player ([report]), or from Settings → Sports & Live → More → Report a problem.
 * A report asked for from the remote also keeps a screenshot next to its file (live.25, [SportsLiveScreenCapture]), so a
 * report needs no phone photo; it is a local file only, never in the QR code. Nothing leaves the TV by itself.
 */
@Singleton
class SportsLiveReporter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val addonRepository: AddonRepository,
    private val prefs: SportsLivePreferencesDataStore,
    private val authManager: AuthManager,
    private val feedHealth: EspnFeedHealth
) {
    /** One saved report: its [number], its [file] and the [text] in it. */
    data class Saved(val number: Int, val file: File, val text: String)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private val key = SportsLiveReportKey()
    private val _qrPrompt = MutableStateFlow(false)

    /** True while the QR dialog a remote save opened is up ([SportsLiveReportQrPrompt]); MainActivity's host shows it. */
    val qrPrompt: StateFlow<Boolean> = _qrPrompt.asStateFlow()

    fun dismissQrPrompt() {
        _qrPrompt.value = false
    }

    private val dir: File
        get() = File(context.getExternalFilesDir(null) ?: context.filesDir, SportsLiveReportFiles.FOLDER)

    internal val files: SportsLiveReportFiles
        get() = SportsLiveReportFiles(dir)

    /** The addons' secrets and the scores line kept current for a crash report, which cannot wait for them. */
    @Volatile private var addonSecrets: List<String> = emptyList()
    @Volatile private var scoresNow: String? = null

    /** Keeps [addonSecrets] and [scoresNow] current; once, from [SportsLiveCrashCapture.install]. */
    internal fun startCrashCaches() {
        scope.launch { runCatching { addonRepository.getInstalledAddons().collect { addonSecrets = addonSecretsOf(it) } } }
        scope.launch { runCatching { prefs.scoreSettings.collect { scoresNow = scoresLine(it) } } }
        // My sports reaches the report from here too: the in-player panel is not the only place that knows it (report #23).
        scope.launch { runCatching { prefs.mySports.collect { SportsLiveReportTrail.onMySports(mySportsReportLine(it)) } } }
    }

    /** The secrets known now, without waiting: for a crash. */
    internal fun secretsNow(): List<String> = addonSecrets + accountSecrets()

    /** The report's snapshot at a crash: in-memory state only. */
    internal fun crashInput(number: Int, now: Long, zone: ZoneId): SportsLiveReportInput =
        input(number, now, zone, SportsLiveCrashReport.TRIGGER, scoresNow ?: "unknown")

    /** Saves one report with [text] under the report lock; the file. */
    internal suspend fun saveText(text: (number: Int, now: Long, zone: ZoneId) -> String): File = withContext(Dispatchers.IO) {
        lock.withLock {
            val files = files
            val number = files.nextNumber()
            val now = System.currentTimeMillis()
            val zone = ZoneId.systemDefault()
            files.save(number, text(number, now, zone), now, zone)
        }
    }

    /** Where `adb pull` finds the reports; null when the TV has no external files folder (then only the QR code helps). */
    val pullPath: String?
        get() = context.getExternalFilesDir(null)?.let { "/sdcard/Android/data/${context.packageName}/files/${SportsLiveReportFiles.FOLDER}/" }

    /** MainActivity's dispatchKeyEvent: true when the key is the shortcut's (eaten); a long enough hold saves a report. */
    fun onKey(event: KeyEvent): Boolean {
        // Audit G30: over a movie the keys are the player's as upstream, never a sports report about the last game.
        if (SportsLiveOverMovie.now) return false
        val action = key.onKey(event.keyCode, event.action, event.repeatCount, event.downTime, event.eventTime)
        if (action == SportsLiveReportKeyAction.REPORT) {
            report(if (event.keyCode == KeyEvent.KEYCODE_INFO) "Hold Info" else "Hold Play/Pause")
        }
        return action != SportsLiveReportKeyAction.PASS
    }

    /**
     * Saves a report asked for by [trigger] from the remote (a held key, or Hold OK → More… → Report a problem) and says
     * so: "Report #N saved" with how to send it, or, with adb off and no video playing, the QR dialog at once. Its
     * screenshot is taken a moment later ([REPORT_SHOT_DELAY_MS]): a More… sheet Report a problem was picked in has
     * closed by then, and the toast is not up yet.
     */
    fun report(trigger: String) {
        val shot = startShot(REPORT_SHOT_DELAY_MS)
        scope.launch {
            val saved = runCatching { save(trigger) }.getOrNull()
            saveShot(saved, shot)
            announce(saved)
        }
    }

    /**
     * #218: the report's snapshot taken now (Hold OK in the player, before its menu draws, so the report says what was
     * on screen); the function returned saves it when Report a problem is picked, with the same toast as [report].
     * Nothing is saved when it is never called. The screenshot is taken now too, before the menu draws.
     */
    fun capture(trigger: String): () -> Unit {
        val captured = input(0, System.currentTimeMillis(), ZoneId.systemDefault(), trigger, scoresNow ?: "unknown")
        val shot = startShot(0L)
        return {
            scope.launch {
                val saved = runCatching {
                    val secrets = secrets()
                    lock.withLock {
                        val files = files
                        val number = files.nextNumber()
                        val input = captured.copy(number = number)
                        val text = SportsLiveReport.text(input, secrets)
                        Saved(number, files.save(number, text, input.savedAtMs, input.zone), text)
                    }
                }.getOrNull()
                saveShot(saved, shot)
                announce(saved)
            }
        }
    }

    /** Where no other app can read the reports folder ([SportsLiveReportFiles.shotsAllowed]); asked once. */
    private val shotsAllowed: Boolean by lazy {
        SportsLiveReportFiles.shotsAllowed(Build.VERSION.SDK_INT, externalFolder = context.getExternalFilesDir(null) != null)
    }

    /** The screenshot for a report, copied [delayMs] from now; null where shots are not allowed or the copy fails. */
    private fun startShot(delayMs: Long): Deferred<Bitmap?> =
        runCatching { if (shotsAllowed) SportsLiveScreenCapture.take(delayMs) else null }.getOrNull() ?: CompletableDeferred<Bitmap?>(null)

    /** Keeps [shot] next to [saved]'s file as a JPEG; a failure only loses the screenshot, never the report. */
    private suspend fun saveShot(saved: Saved?, shot: Deferred<Bitmap?>) {
        val bitmap = withTimeoutOrNull(SHOT_WAIT_MS) { shot.await() } ?: return
        try {
            if (saved == null) return
            val jpeg = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, SHOT_JPEG_QUALITY, it) }.toByteArray()
            lock.withLock { files.saveShot(saved.file, jpeg) }
        } catch (e: Exception) {
            Log.w(TAG, "Report screenshot not saved: ${e.javaClass.simpleName}")
        } finally {
            bitmap.recycle()
        }
    }

    /** "Report #N saved" with how to send it, or the QR dialog at once (adb off, no video playing); a failure toast for none. */
    private fun announce(saved: Saved?) {
        val adb = adbOn()
        val miniPlaying = com.nuvio.tv.ui.screens.sportslive.mini.SportsLiveMiniPlayers.controller.isActive
        if (saved == null) {
            SportsLiveToasts.show(SportsLiveToastKind.PROBLEM, context.getString(R.string.sports_live_report_failed))
        } else if (SportsLiveReportQrPrompt.opensAfterSave(adb, SportsLiveReportTrail.screen, miniPlaying)) {
            // adb is off and no video plays (coordinator decision 4): the QR code at once; its subtitle names the report.
            _qrPrompt.value = true
        } else {
            SportsLiveToasts.show(
                SportsLiveToastKind.INFO,
                context.getString(R.string.sports_live_report_saved, saved.number),
                context.getString(if (adb) R.string.sports_live_report_saved_adb else R.string.sports_live_report_saved_qr)
            )
        }
    }

    /** Saves a report now, asked for by [trigger]. */
    suspend fun save(trigger: String): Saved = withContext(Dispatchers.IO) {
        val secrets = secrets()
        val scores = withTimeoutOrNull(LOOKUP_MS) { prefs.scoreSettings.first() }
        lock.withLock {
            val files = files
            val number = files.nextNumber()
            val now = System.currentTimeMillis()
            val zone = ZoneId.systemDefault()
            val text = SportsLiveReport.text(input(number, now, zone, trigger, scores?.let { scoresLine(it) } ?: "unknown"), secrets)
            Saved(number, files.save(number, text, now, zone), text)
        }
    }

    /** The newest saved report, or null when there is none. */
    suspend fun latest(): Saved? = withContext(Dispatchers.IO) {
        val file = files.latest() ?: return@withContext null
        val number = SportsLiveReportFiles.numberOf(file.name) ?: return@withContext null
        runCatching { Saved(number, file, file.readText()) }.getOrNull()
    }

    /** Adds the voice note's [words] to [saved] (redacted like the rest); the updated report. */
    suspend fun addNote(saved: Saved, words: String): Saved = withContext(Dispatchers.IO) {
        val secrets = secrets()
        lock.withLock {
            val text = SportsLiveReport.withNote(saved.text, words, secrets)
            files.rewrite(saved.file, text)
            saved.copy(text = text)
        }
    }

    /** USB or Wi-Fi debugging is on: the coordinator can pull the file. */
    fun adbOn(): Boolean {
        val resolver = context.contentResolver
        val usb = runCatching { Settings.Global.getInt(resolver, Settings.Global.ADB_ENABLED, 0) == 1 }.getOrDefault(false)
        val wifi = runCatching { Settings.Global.getInt(resolver, ADB_WIFI_ENABLED, 0) == 1 }.getOrDefault(false)
        return usb || wifi
    }

    private fun input(number: Int, now: Long, zone: ZoneId, trigger: String, scores: String): SportsLiveReportInput {
        val item = SportsLiveReportTrail.gameOf(
            SportsLiveZapSessions.current()?.current, SportsLiveReportTrail.focusedItem,
            SportsLiveGameWatch.shared.lastWatchedItem(), SportsLiveReportTrail.screen
        )
        val readiness = SportsLiveGameReadiness.shared
        val marks = readiness.marks.value
        val game = item?.let {
            val snapshot = SportsLiveGameWatch.shared.snapshot(it.id)
            SportsLiveReportInput.Game(
                title = SportsLiveDisplayText.name(it.meta.name),
                teams = it.teams?.let { pair -> "${pair.home} vs ${pair.away}" },
                sport = it.sport,
                league = snapshot?.leagueName ?: SportsLiveMatchedEvents.shared.leagueOf(it.streamKey, now)?.path ?: it.meta.genres.firstOrNull(),
                live = it.isLive,
                sources = it.sourceCount,
                espn = snapshot?.let { s -> "${s.eventId} ${s.state.name.lowercase()}" }
                    ?: SportsLiveMatchedEvents.shared.leagueOf(it.streamKey, now)?.let { league -> "matched ${league.path}" }
            )
        }
        val (failed, played) = item?.let { SportsLiveLinkMarks.shared.counts(it.streamKey) } ?: (emptyMap<SportsLiveLinkFailure, Int>() to 0)
        return SportsLiveReportInput(
            number = number,
            savedAtMs = now,
            zone = zone,
            trigger = trigger,
            appVersion = BuildConfig.VERSION_NAME,
            appBuild = "${BuildConfig.VERSION_CODE} ${BuildConfig.BUILD_TYPE}",
            device = "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            screen = SportsLiveReportTrail.screen,
            focused = SportsLiveReportTrail.focused,
            game = game,
            linkChecks = SportsLiveReportInput.LinkChecks(
                gameMark = item?.let { readiness.of(it)?.name },
                gameChecking = item?.let { readiness.isChecking(it) } ?: false,
                gameFailed = failed.mapKeys { it.key.name.lowercase().replace('_', ' ') },
                gamePlayed = played,
                ready = marks.values.count { it == SportsLiveReadyMark.READY },
                noStream = marks.values.count { it == SportsLiveReadyMark.NO_STREAM },
                checking = readiness.checking.value.size
            ),
            scores = scores,
            playbackEvents = LoggingDataSource.recentEvents(),
            signInLog = SportsLiveReportTrail.signInLines(),
            unplaced = SportsLiveUnidentified.shared.snapshot().take(MAX_UNPLACED).map { "${it.loads}x | ${it.title}" },
            nearMisses = if (BuildConfig.IS_DEBUG_BUILD) SportsLiveReportTrail.nearMissLines() else null,
            feedDataErrors = feedHealth.dataErrorLines(now),
            mySports = SportsLiveReportTrail.mySports,
            panelScope = SportsLiveReportTrail.panelScope,
            panelRows = SportsLiveReportTrail.panelRows,
            channels = SportsLiveReportTrail.channels
        )
    }

    private fun scoresLine(settings: com.nuvio.tv.core.sportslive.scores.ScoreSettings): String =
        "${settings.mode.name.lowercase()} · delay ${settings.delaySeconds} s · real-time ${if (settings.realTime) "on" else "off"}"

    /** What must never be in a report: every addon's names, id, link and host, and the account's e-mail and id. */
    internal suspend fun secrets(): List<String> {
        val addons = withTimeoutOrNull(LOOKUP_MS) { runCatching { addonRepository.getInstalledAddons().first() }.getOrNull() }.orEmpty()
        return addonSecretsOf(addons) + accountSecrets()
    }

    private fun accountSecrets(): List<String> =
        (authManager.authState.value as? AuthState.FullAccount)?.let { listOf(it.email, it.userId) }.orEmpty()

    private fun addonSecretsOf(addons: List<com.nuvio.tv.domain.model.Addon>): List<String> = SportsLiveReport.addonSecrets(addons)

    private companion object {
        const val TAG = "SportsLiveReporter"
        const val LOOKUP_MS = 2_000L

        /** How long after a remote Report a problem its screenshot is taken: a closing sheet's fade is over by then. */
        const val REPORT_SHOT_DELAY_MS = 400L

        /** The longest a report waits for its screenshot before it is told as saved without one. */
        const val SHOT_WAIT_MS = 2_000L
        const val SHOT_JPEG_QUALITY = 80
        const val MAX_UNPLACED = 30

        /** Settings.Global.ADB_WIFI_ENABLED (Android 11), by name so older SDK stubs compile. */
        const val ADB_WIFI_ENABLED = "adb_wifi_enabled"
    }
}

/** For screens without a view model of their own (Settings → Sports & Live). */
@dagger.hilt.EntryPoint
@dagger.hilt.InstallIn(dagger.hilt.components.SingletonComponent::class)
interface SportsLiveReporterEntryPoint {
    fun sportsLiveReporter(): SportsLiveReporter
}
