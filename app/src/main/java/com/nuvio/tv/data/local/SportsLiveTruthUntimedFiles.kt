package com.nuvio.tv.data.local

import android.content.Context
import com.nuvio.tv.core.sportslive.truth.TruthUntimedStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * live.29 step 5 (F11): each profile's untimed live rows' first sightings ([com.nuvio.tv.core.sportslive.truth.TruthMemory.encodeUntimed],
 * at most 2,000 lines of "time,stream key"), beside the list snapshots (`sportslive/lists/‹profile›.untimed`), so an
 * untimed row is not "live again for 4 h" after every restart. Never synced, never sent anywhere; stream keys hold no
 * URL. A failed read or write only loses the sightings.
 */
@Singleton
class SportsLiveTruthUntimedFiles internal constructor(
    private val dir: File,
    private val ioDispatcher: CoroutineDispatcher,
    /** Writes wait this long, so a burst of passes costs one write. */
    private val writeDelayMs: Long = WRITE_DELAY_MS
) : TruthUntimedStore {

    @Inject
    constructor(@ApplicationContext context: Context) : this(File(context.filesDir, SportsLiveTruthUntimedFiles.UNTIMED_DIR), Dispatchers.IO)

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val pending = HashMap<String, String>()
    /** Each profile's newest text this process, written or not: what [read] answers first (#532 review F12). */
    private val latest = HashMap<String, String>()
    private var writer: Job? = null

    override suspend fun read(profileId: Int?): String? = withContext(ioDispatcher) {
        synchronized(pending) { latest[nameOf(profileId)] }
            ?: try {
                fileOf(profileId).takeIf { it.isFile }?.readText()
            } catch (e: Exception) {
                null
            }
    }

    override fun write(profileId: Int?, text: String) {
        synchronized(pending) {
            pending[nameOf(profileId)] = text
            latest[nameOf(profileId)] = text
            if (writer != null) return
            writer = scope.launch {
                delay(writeDelayMs)
                // Until nothing is waiting: a change made while a file is written is written next.
                while (true) {
                    val batch = synchronized(pending) {
                        if (pending.isEmpty()) {
                            writer = null
                            return@launch
                        }
                        HashMap(pending).also { pending.clear() }
                    }
                    for ((name, content) in batch) writeFile(File(dir, name), content)
                }
            }
        }
    }

    /** Writes through a temporary file, so a crash never leaves half a list. */
    private fun writeFile(file: File, text: String) {
        try {
            dir.mkdirs()
            val temp = File(dir, file.name + ".tmp")
            temp.writeText(text)
            if (!temp.renameTo(file)) {
                file.delete()
                temp.renameTo(file)
            }
        } catch (e: Exception) {
            // Failure-silent: the next change writes again.
        }
    }

    private fun nameOf(profileId: Int?): String = "${profileId ?: "none"}.untimed"

    private fun fileOf(profileId: Int?): File = File(dir, nameOf(profileId))

    internal companion object {
        const val UNTIMED_DIR = "sportslive/lists"
        const val WRITE_DELAY_MS = 5_000L
    }
}
