package com.example.texttospeechondevice.data.tts

import android.content.Context
import android.util.Log
import com.example.texttospeechondevice.domain.model.Language
import com.google.android.play.core.assetpacks.AssetPackManager
import com.google.android.play.core.assetpacks.AssetPackManagerFactory
import com.google.android.play.core.assetpacks.AssetPackState
import com.google.android.play.core.assetpacks.AssetPackStateUpdateListener
import com.google.android.play.core.assetpacks.model.AssetPackStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import java.util.concurrent.ConcurrentHashMap

/** Availability of a language's voice model. */
sealed interface VoiceState {
    /** On device and ready to synthesize (bundled, or already downloaded). */
    data object Ready : VoiceState

    /** An on-demand pack that has not been fetched yet. */
    data object NotDownloaded : VoiceState

    /** Download in progress. [progress] is 0f..1f, or -1f when not yet known. */
    data class Downloading(val progress: Float) : VoiceState

    /** Download failed; [message] is a short diagnostic. */
    data class Failed(val message: String) : VoiceState
}

/**
 * Resolves where each language's voice model lives and drives on-demand downloads
 * via Play Asset Delivery.
 *
 * Hindi is bundled in the base app and always [VoiceState.Ready]. The other voices
 * are on-demand asset packs: [state] reports their availability/progress and
 * [ensureAvailable] fetches a pack (suspending until it lands) before first use.
 */
class VoiceManager(context: Context) {

    private val appContext = context.applicationContext
    private val manager: AssetPackManager = AssetPackManagerFactory.getInstance(appContext)

    // One hot state flow per pack, created lazily and kept for the app's lifetime.
    private val flows = ConcurrentHashMap<String, MutableStateFlow<VoiceState>>()

    private val listener = AssetPackStateUpdateListener { onStateUpdate(it) }

    init {
        manager.registerListener(listener)
    }

    /** Observable availability of [language]'s voice. Bundled voices are always ready. */
    fun state(language: Language): StateFlow<VoiceState> {
        if (language.isBundled) return BUNDLED_READY
        return flowFor(language.assetPackName!!)
    }

    /**
     * Filesystem directory containing `tts/<code>/…` for a downloaded pack voice, or
     * `null` for a bundled voice (read from `assets`) or a pack not yet on device.
     */
    fun locationIfReady(language: Language): String? {
        if (language.isBundled) return null
        return manager.getPackLocation(language.assetPackName!!)?.assetsPath()
    }

    /**
     * Ensures [language]'s voice is on device, triggering (and awaiting) an on-demand
     * download if needed. Returns the pack's assets directory, or `null` for a bundled
     * voice. Throws if the download fails.
     */
    suspend fun ensureAvailable(language: Language): String? {
        if (language.isBundled) return null
        locationIfReady(language)?.let { return it }

        val pack = language.assetPackName!!
        manager.fetch(listOf(pack)) // fire-and-observe; progress arrives via the listener
        state(language).first { it is VoiceState.Ready || it is VoiceState.Failed }

        return locationIfReady(language)
            ?: error("voice pack '$pack' unavailable after download")
    }

    fun release() {
        runCatching { manager.unregisterListener(listener) }
    }

    private fun flowFor(pack: String): MutableStateFlow<VoiceState> =
        flows.getOrPut(pack) {
            val installed = manager.getPackLocation(pack)?.assetsPath() != null
            MutableStateFlow(if (installed) VoiceState.Ready else VoiceState.NotDownloaded)
        }

    private fun onStateUpdate(s: AssetPackState) {
        val flow = flows[s.name()] ?: return
        flow.value = when (s.status()) {
            AssetPackStatus.COMPLETED -> VoiceState.Ready
            AssetPackStatus.FAILED -> VoiceState.Failed("error ${s.errorCode()}")
            AssetPackStatus.CANCELED, AssetPackStatus.NOT_INSTALLED -> VoiceState.NotDownloaded
            AssetPackStatus.DOWNLOADING, AssetPackStatus.TRANSFERRING -> {
                val total = s.totalBytesToDownload()
                val progress = if (total > 0) {
                    (s.bytesDownloaded().toFloat() / total).coerceIn(0f, 1f)
                } else {
                    -1f
                }
                VoiceState.Downloading(progress)
            }
            // PENDING / WAITING_FOR_WIFI / REQUIRES_USER_CONFIRMATION / UNKNOWN
            else -> VoiceState.Downloading(-1f)
        }
        Log.i(TAG, "pack ${s.name()} status=${s.status()} -> ${flow.value}")
    }

    private companion object {
        const val TAG = "OnDeviceTts"
        // Shared, immutable "ready" flow for every bundled voice.
        val BUNDLED_READY: StateFlow<VoiceState> = MutableStateFlow(VoiceState.Ready)
    }
}
