package com.example.texttospeechondevice.data.tts

/**
 * Reproduces the HuggingFace `VitsTokenizer` used by MMS-TTS (verified against the
 * reference tokenizer for all five languages):
 *
 * 1. lowercase (a no-op for Indic scripts; matters only for stray Latin/ASCII),
 * 2. keep only characters present in [vocab] (unknowns like `!`/`?` are dropped —
 *    this is the `normalize=true` behavior),
 * 3. intersperse the blank/pad token ([padId] = 0) between every character and at
 *    both ends (`add_blank=true`): `[0, c0, 0, c1, 0, … , 0]`.
 *
 * The models' scripts are all in the Unicode BMP, so Kotlin `Char` iteration equals
 * the code-point iteration the Python tokenizer performs.
 */
class MmsVitsTokenizer(
    vocab: Map<String, Int>,
    private val padId: Int = 0,
) {
    private val charVocab: Map<Char, Int> = vocab.entries
        .filter { it.key.length == 1 }
        .associate { it.key[0] to it.value }

    /** Returns blank-interspersed token ids, or an empty array if nothing is speakable. */
    fun encode(text: String): LongArray {
        val ids = ArrayList<Long>(text.length * 2 + 1)
        ids.add(padId.toLong())
        var matched = false
        for (ch in text) {
            // Check both original and lowercase for matches, avoiding string allocations.
            val id = charVocab[ch] ?: charVocab[ch.lowercaseChar()] ?: continue
            ids.add(id.toLong())
            ids.add(padId.toLong())
            matched = true
        }
        return if (matched) ids.toLongArray() else LongArray(0)
    }
}
