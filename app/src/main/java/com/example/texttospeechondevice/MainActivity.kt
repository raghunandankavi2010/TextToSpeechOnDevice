package com.example.texttospeechondevice

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.texttospeechondevice.presentation.tts.TtsViewModel
import com.example.texttospeechondevice.presentation.tts.TtsViewModelFactory
import com.example.texttospeechondevice.presentation.ui.tts.TtsScreen
import com.example.texttospeechondevice.ui.theme.TextToSpeechOnDeviceTheme

/**
 * Single-activity app hosting the offline text-to-speech screen. The [TtsViewModel]
 * owns the ONNX-backed [com.example.texttospeechondevice.data.tts.MmsOnnxSynthesizer]
 * and is retained across configuration changes, so rotation never re-loads the voices.
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            TextToSpeechOnDeviceTheme {
                TtsRoot()
            }
        }
    }
}

@Composable
private fun TtsRoot() {
    val context = LocalContext.current
    val viewModel: TtsViewModel = viewModel(factory = TtsViewModelFactory(context))
    val state by viewModel.state.collectAsStateWithLifecycle()
    val voiceStates by viewModel.voiceStates.collectAsStateWithLifecycle()

    TtsScreen(
        state = state,
        voiceStates = voiceStates,
        onToggleSpeak = viewModel::toggleSpeak,
    )
}
