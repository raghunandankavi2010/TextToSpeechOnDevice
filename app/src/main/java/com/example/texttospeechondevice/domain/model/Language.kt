package com.example.texttospeechondevice.domain.model

/**
 * A language with an offline MMS-TTS voice.
 *
 * [displayName] is the human-readable UI label. [mmsCode] is the Meta MMS-TTS
 * language code identifying the VITS voice under `tts/<mmsCode>/`.
 *
 * Hindi ships inside the base app ([assetPackName] == null); the other voices are
 * delivered as on-demand Play Asset Delivery packs named [assetPackName], fetched
 * the first time the language is used so the base install stays small.
 */
enum class Language(
    val displayName: String,
    val mmsCode: String,
    val assetPackName: String?,
) {
    HINDI("Hindi", "hin", null),
    KANNADA("Kannada", "kan", "voice_kan"),
    TELUGU("Telugu", "tel", "voice_tel"),
    MARATHI("Marathi", "mar", "voice_mar"),
    GUJARATI("Gujarati", "guj", "voice_guj");

    /** True when the voice is packaged in the base app and always available offline. */
    val isBundled: Boolean get() = assetPackName == null
}
