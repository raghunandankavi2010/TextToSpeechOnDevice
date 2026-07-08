package com.example.texttospeechondevice.domain.repository

import com.example.texttospeechondevice.domain.model.Language

/**
 * On-device text-to-speech. Implementations synthesize speech fully offline (no OS
 * voice download) and play it back. The domain layer depends only on this contract.
 */
interface SpeechSynthesizer {

    /**
     * Synthesizes [text] in [language] and plays it. Suspends until playback
     * finishes; cancelling the coroutine stops playback. Not re-entrant — callers
     * should cancel any in-flight call before starting a new one.
     */
    suspend fun speak(text: String, language: Language)

    /**
     * Pre-loads [language]'s model and primes the runtime so the first [speak] is
     * fast. Best-effort; safe to call repeatedly.
     */
    suspend fun warmUp(language: Language)

    /** Stops any current playback immediately. */
    fun stop()

    /** Releases native resources (ONNX sessions, audio). */
    fun release()
}
