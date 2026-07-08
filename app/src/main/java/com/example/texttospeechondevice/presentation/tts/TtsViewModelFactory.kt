package com.example.texttospeechondevice.presentation.tts

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.example.texttospeechondevice.data.tts.MmsOnnxSynthesizer
import com.example.texttospeechondevice.data.tts.VoiceManager

/**
 * Builds [TtsViewModel] with a fresh offline [MmsOnnxSynthesizer] backed by the
 * application context. The [VoiceManager] is shared between the synthesizer (which
 * downloads/loads voices) and the ViewModel (which surfaces download state to the UI).
 * No reflection DI framework — a plain factory is enough for a single-screen app.
 */
class TtsViewModelFactory(
    context: Context,
) : ViewModelProvider.Factory {

    private val appContext = context.applicationContext

    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        require(modelClass.isAssignableFrom(TtsViewModel::class.java)) {
            "Unknown ViewModel class: ${modelClass.name}"
        }
        val voiceManager = VoiceManager(appContext)
        return TtsViewModel(MmsOnnxSynthesizer(appContext, voiceManager), voiceManager) as T
    }
}
