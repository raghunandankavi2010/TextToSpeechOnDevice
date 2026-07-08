package com.example.texttospeechondevice.presentation.ui.tts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.texttospeechondevice.R
import com.example.texttospeechondevice.data.tts.VoiceState
import com.example.texttospeechondevice.domain.model.Language
import com.example.texttospeechondevice.presentation.tts.TtsUiState

/** A sample sentence to synthesize. */
private data class SamplePhrase(
    val language: Language,
    val textRes: Int,
    val key: String,
)

private val SAMPLE_PHRASES = listOf(
    SamplePhrase(Language.HINDI, R.string.tts_hindi_1, "hi-1"),
    SamplePhrase(Language.HINDI, R.string.tts_hindi_2, "hi-2"),
    SamplePhrase(Language.KANNADA, R.string.tts_kannada_1, "kn-1"),
    SamplePhrase(Language.KANNADA, R.string.tts_kannada_2, "kn-2"),
    SamplePhrase(Language.TELUGU, R.string.tts_telugu_1, "te-1"),
    SamplePhrase(Language.TELUGU, R.string.tts_telugu_2, "te-2"),
    SamplePhrase(Language.MARATHI, R.string.tts_marathi_1, "mr-1"),
    SamplePhrase(Language.MARATHI, R.string.tts_marathi_2, "mr-2"),
    SamplePhrase(Language.GUJARATI, R.string.tts_gujarati_1, "gu-1"),
    SamplePhrase(Language.GUJARATI, R.string.tts_gujarati_2, "gu-2"),
    // Paragraph samples: longer, multi-sentence text to measure synthesis speed and
    // exercise the sentence-level pipelining (first sentence plays while the rest synth).
    SamplePhrase(Language.HINDI, R.string.tts_hindi_para, "hi-para"),
    SamplePhrase(Language.KANNADA, R.string.tts_kannada_para, "kn-para"),
    SamplePhrase(Language.TELUGU, R.string.tts_telugu_para, "te-para"),
    SamplePhrase(Language.MARATHI, R.string.tts_marathi_para, "mr-para"),
    SamplePhrase(Language.GUJARATI, R.string.tts_gujarati_para, "gu-para"),
)

/**
 * Text-to-speech screen: sample sentences per language, each with a Speak/Stop
 * control backed by the bundled offline MMS voices.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TtsScreen(
    state: TtsUiState,
    voiceStates: Map<Language, VoiceState>,
    onToggleSpeak: (text: String, language: Language, key: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = { TopAppBar(title = { Text(stringResource(R.string.tts_title)) }) },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(vertical = 16.dp),
        ) {
            item {
                Text(
                    text = stringResource(R.string.tts_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            items(SAMPLE_PHRASES, key = { it.key }) { phrase ->
                val text = stringResource(phrase.textRes)
                PhraseCard(
                    languageLabel = phrase.language.displayName,
                    text = text,
                    active = state.activeKey == phrase.key,
                    voiceState = voiceStates[phrase.language] ?: VoiceState.Ready,
                    onToggle = { onToggleSpeak(text, phrase.language, phrase.key) },
                )
            }
        }
    }
}

@Composable
private fun PhraseCard(
    languageLabel: String,
    text: String,
    active: Boolean,
    voiceState: VoiceState,
    onToggle: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = languageLabel,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = text,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
            )
            // A one-line hint for voices that need (or failed) a download.
            when (voiceState) {
                is VoiceState.NotDownloaded -> VoiceHint("Voice not installed · downloads on first tap")
                is VoiceState.Failed -> VoiceHint("Download failed (${voiceState.message}) · tap to retry")
                else -> Unit
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                Spacer(Modifier.weight(1f))
                val downloading = voiceState as? VoiceState.Downloading
                FilledTonalButton(onClick = onToggle, enabled = downloading == null) {
                    when {
                        downloading != null -> {
                            if (downloading.progress >= 0f) {
                                CircularProgressIndicator(
                                    progress = { downloading.progress },
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                )
                            } else {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                )
                            }
                            val pct = if (downloading.progress >= 0f) {
                                " ${(downloading.progress * 100).toInt()}%"
                            } else {
                                ""
                            }
                            Text(text = "Downloading$pct", modifier = Modifier.padding(start = 8.dp))
                        }

                        active -> {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                            Text(
                                text = stringResource(R.string.action_stop),
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }

                        else -> {
                            Icon(
                                painter = painterResource(R.drawable.ic_volume_up),
                                contentDescription = stringResource(R.string.cd_speak),
                            )
                            val label = when (voiceState) {
                                is VoiceState.NotDownloaded -> "Download & speak"
                                is VoiceState.Failed -> "Retry"
                                else -> stringResource(R.string.action_speak)
                            }
                            Text(text = label, modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceHint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 8.dp),
    )
}
