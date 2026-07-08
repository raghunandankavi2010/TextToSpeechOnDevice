package com.example.texttospeechondevice.presentation.tts

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.texttospeechondevice.data.tts.VoiceManager
import com.example.texttospeechondevice.data.tts.VoiceState
import com.example.texttospeechondevice.domain.model.Language
import com.example.texttospeechondevice.domain.repository.SpeechSynthesizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** State for the text-to-speech screen. */
data class TtsUiState(
    /** Key of the phrase currently being synthesized/played, or `null`. */
    val activeKey: String? = null,
)

/**
 * Drives fully-offline text-to-speech via [SpeechSynthesizer] (bundled MMS models).
 * One phrase plays at a time; toggling the active phrase stops it. The engine is
 * released in [onCleared].
 */
class TtsViewModel(
    private val synthesizer: SpeechSynthesizer,
    private val voiceManager: VoiceManager,
) : ViewModel() {

    private val _state = MutableStateFlow(TtsUiState())
    val state: StateFlow<TtsUiState> = _state.asStateFlow()

    /**
     * Availability/download progress of every language's voice, for the UI to render
     * download prompts and progress on the on-demand voices.
     */
    val voiceStates: StateFlow<Map<Language, VoiceState>> =
        combine(
            Language.entries.map { language -> voiceManager.state(language).map { language to it } },
        ) { pairs -> pairs.toMap() }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = Language.entries.associateWith { voiceManager.state(it).value },
            )

    private var job: Job? = null

    init {
        // Pre-load and prime the bundled voice in the background so the first tap 
        // is instantaneous. On-demand voices are primed only when they become available.
        viewModelScope.launch {
            Language.entries.filter { it.isBundled }.forEach { language ->
                runCatching { synthesizer.warmUp(language) }
            }
        }
    }

    /** Speaks [text] in [language]; if [key] is already active, stops instead. */
    fun toggleSpeak(text: String, language: Language, key: String) {
        if (_state.value.activeKey == key) {
            stop()
            return
        }
        job?.cancel()
        synthesizer.stop()
        job = viewModelScope.launch {
            _state.update { it.copy(activeKey = key) }
            try {
                synthesizer.speak(text, language)
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                Log.e(TAG, "TTS failed for $key", t)
            } finally {
                _state.update { if (it.activeKey == key) it.copy(activeKey = null) else it }
            }
        }
    }

    fun stop() {
        job?.cancel()
        synthesizer.stop()
        _state.update { it.copy(activeKey = null) }
    }

    override fun onCleared() {
        job?.cancel()
        synthesizer.release()
        voiceManager.release()
    }

    private companion object {
        const val TAG = "OnDeviceTts"
    }
}
