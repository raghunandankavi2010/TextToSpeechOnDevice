package com.example.texttospeechondevice.data.tts

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import com.example.texttospeechondevice.domain.model.Language
import com.example.texttospeechondevice.domain.repository.SpeechSynthesizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.nio.LongBuffer

/**
 * Offline text-to-speech using Meta **MMS-TTS** VITS models via ONNX Runtime. The
 * bundled voices ship in `assets/tts/<code>/` (`model.with_runtime_opt.ort` +
 * `vocab.json`), so no OS voice download is ever needed. Output is 16 kHz mono float
 * PCM, played through [AudioTrack].
 *
 * Sessions are cached per language and kept loaded so switching languages and repeat
 * taps don't pay session-creation cost again.
 */
class MmsOnnxSynthesizer(
    context: Context,
    private val voiceManager: VoiceManager,
) : SpeechSynthesizer {

    private val appContext = context.applicationContext
    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val loadMutex = Mutex()

    // Sessions are cached per language and kept loaded so switching languages and
    // repeat taps don't pay session-creation cost again.
    private val sessions = HashMap<String, OrtSession>()
    private val tokenizers = HashMap<String, MmsVitsTokenizer>()

    @Volatile
    private var audioTrack: AudioTrack? = null

    override suspend fun speak(text: String, language: Language): Unit = withContext(Dispatchers.Default) {
        val code = language.mmsCode
        // On-demand voices download here on first use; suspends until the pack lands.
        // UI observes VoiceManager.state(language) for progress meanwhile.
        voiceManager.ensureAvailable(language)
        val (session, tokenizer) = ensureLoaded(language)

        val chunks = splitIntoChunks(text)
        if (chunks.isEmpty()) {
            Log.w(TAG, "nothing speakable in text for $code")
            return@withContext
        }

        // Pipeline synthesis and playback: VITS is a single forward pass, so a whole
        // paragraph would otherwise be fully synthesized before any audio starts. By
        // splitting into sentence-sized chunks and synthesizing the next one while the
        // current one plays, time-to-first-audio drops to ~one chunk's synth time. The
        // rendezvous channel (capacity 1) keeps at most one chunk buffered ahead.
        coroutineScope {
            val channel = Channel<FloatArray>(capacity = 1)
            launch {
                try {
                    for (chunk in chunks) {
                        ensureActive()
                        val ids = tokenizer.encode(chunk)
                        if (ids.isEmpty()) continue
                        val started = System.currentTimeMillis()
                        val samples = infer(session, ids)
                        Log.i(TAG, "synthesized $code: ${ids.size} tokens -> ${samples.size} samples in ${System.currentTimeMillis() - started} ms")
                        channel.send(samples)
                    }
                } finally {
                    channel.close()
                }
            }
            withContext(Dispatchers.IO) { playStream(channel) }
        }
    }

    /**
     * Splits text into sentence-sized synthesis chunks. Breaks on sentence terminators
     * (including the Devanagari danda `।`/`॥`), then greedily merges adjacent sentences
     * up to [MAX_CHUNK_CHARS] so we start audio quickly on the first sentence without
     * paying per-inference overhead on tiny fragments. Short single-sentence input
     * yields exactly one chunk.
     */
    private fun splitIntoChunks(text: String): List<String> {
        val terminators = charArrayOf('।', '॥', '.', '!', '?', ';', '\n')
        val sentences = ArrayList<String>()
        val sb = StringBuilder()
        for (ch in text) {
            sb.append(ch)
            if (ch in terminators) {
                sb.toString().trim().takeIf { it.isNotEmpty() }?.let { sentences.add(it) }
                sb.setLength(0)
            }
        }
        sb.toString().trim().takeIf { it.isNotEmpty() }?.let { sentences.add(it) }

        val chunks = ArrayList<String>()
        val cur = StringBuilder()
        for (s in sentences) {
            if (cur.isNotEmpty() && cur.length + 1 + s.length > MAX_CHUNK_CHARS) {
                chunks.add(cur.toString())
                cur.setLength(0)
            }
            if (cur.isNotEmpty()) cur.append(' ')
            cur.append(s)
        }
        if (cur.isNotEmpty()) chunks.add(cur.toString())
        return chunks
    }

    override suspend fun warmUp(language: Language): Unit = withContext(Dispatchers.Default) {
        val code = language.mmsCode
        // Never trigger an on-demand download during warm-up — only prime voices
        // already on device (bundled, or previously fetched). Downloads happen on tap.
        if (!language.isBundled && voiceManager.locationIfReady(language) == null) return@withContext
        val (session, _) = ensureLoaded(language)
        // A tiny inference primes ORT's memory arena so the first real tap is fast.
        runCatching { infer(session, longArrayOf(0L, 1L, 0L)) }
        Log.i(TAG, "warmed up $code")
    }

    private suspend fun ensureLoaded(language: Language): Pair<OrtSession, MmsVitsTokenizer> = loadMutex.withLock {
        val code = language.mmsCode
        sessions[code]?.let { existing -> return@withLock existing to tokenizers.getValue(code) }

        // Voices ship in ORT format (.ort): a flatbuffer that loads faster than parsing
        // the .onnx protobuf, cutting session-creation/warmup time. ORT infers the format
        // from the .ort extension. Bundled voices are copied out of assets; on-demand
        // packs are already real files on disk, loaded straight from the pack directory.
        val modelPath: String
        val tokenizer: MmsVitsTokenizer
        if (language.isBundled) {
            modelPath = copyAssetIfNeeded("tts/$code/model.with_runtime_opt.ort", "mms-$code.ort")
            tokenizer = MmsVitsTokenizer(loadVocabFromAssets("tts/$code/vocab.json"))
        } else {
            val base = voiceManager.locationIfReady(language)
                ?: error("voice pack for $code not available")
            modelPath = File(base, "tts/$code/model.with_runtime_opt.ort").absolutePath
            tokenizer = MmsVitsTokenizer(loadVocabFromFile(File(base, "tts/$code/vocab.json")))
        }

        val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
        val options = OrtSession.SessionOptions().apply {
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            // Memory pattern optimization can reduce memory usage and improve performance.
            setMemoryPatternOptimization(true)
            // Enable memory mapping for the model file to reduce RAM pressure.
            addConfigEntry("session.use_mmap", "1")
            
            // XNNPACK provides highly optimized ARM CPU kernels for the conv/matmul-heavy
            // VITS graph — typically the biggest reliable speedup on mobile. 
            // We cap threads at 4 to avoid over-subscription on typical mobile CPUs.
            val xnnpack = runCatching {
                addXnnpack(mapOf("intra_op_num_threads" to threads.toString()))
                setIntraOpNumThreads(1)
            }.isSuccess
            if (!xnnpack) {
                Log.w(TAG, "XNNPACK EP unavailable; using default CPU EP")
                setIntraOpNumThreads(threads)
            }
        }
        val newSession = env.createSession(modelPath, options)

        sessions[code] = newSession
        tokenizers[code] = tokenizer
        Log.i(TAG, "loaded MMS model for $code (threads=$threads)")
        newSession to tokenizer
    }

    private fun infer(session: OrtSession, ids: LongArray): FloatArray {
        val shape = longArrayOf(1, ids.size.toLong())
        OnnxTensor.createTensor(env, LongBuffer.wrap(ids), shape).use { input ->
            session.run(mapOf(INPUT_NAME to input)).use { result ->
                val out = result[0] as OnnxTensor
                val buffer = out.floatBuffer
                return FloatArray(buffer.remaining()).also { buffer.get(it) }
            }
        }
    }

    private suspend fun playStream(channel: ReceiveChannel<FloatArray>) {
        val minBuffer = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_FLOAT,
        )
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setBufferSizeInBytes(maxOf(minBuffer, 16 * 1024))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        audioTrack = track

        try {
            track.play()
            // One track for the whole utterance: consuming chunks as they arrive keeps
            // playback gapless while later chunks are still being synthesized.
            var totalSamples = 0
            for (samples in channel) {
                var offset = 0
                while (offset < samples.size) {
                    currentCoroutineContext().ensureActive()
                    val written = track.write(samples, offset, samples.size - offset, AudioTrack.WRITE_BLOCKING)
                    if (written <= 0) break
                    offset += written
                }
                totalSamples += samples.size
            }
            // Let the streamed buffer drain so speak() suspends until audio finishes.
            while (track.playState == AudioTrack.PLAYSTATE_PLAYING &&
                track.playbackHeadPosition < totalSamples
            ) {
                currentCoroutineContext().ensureActive()
                delay(50)
            }
        } finally {
            runCatching { track.stop() }
            runCatching { track.release() }
            if (audioTrack === track) audioTrack = null
        }
    }

    override fun stop() {
        audioTrack?.let {
            runCatching { it.pause() }
            runCatching { it.flush() }
        }
    }

    override fun release() {
        stop()
        runCatching { audioTrack?.release() }
        audioTrack = null
        sessions.values.forEach { runCatching { it.close() } }
        sessions.clear()
        tokenizers.clear()
    }

    private fun copyAssetIfNeeded(assetPath: String, fileName: String): String {
        val target = File(appContext.filesDir, fileName)
        if (target.exists() && target.length() > 0L) return target.absolutePath
        appContext.assets.open(assetPath).use { input ->
            target.outputStream().buffered().use { output -> input.copyTo(output) }
        }
        return target.absolutePath
    }

    private fun loadVocabFromAssets(assetPath: String): Map<String, Int> =
        parseVocab(appContext.assets.open(assetPath).bufferedReader().use { it.readText() })

    private fun loadVocabFromFile(file: File): Map<String, Int> =
        parseVocab(file.bufferedReader().use { it.readText() })

    private fun parseVocab(json: String): Map<String, Int> {
        val obj = JSONObject(json)
        val map = HashMap<String, Int>(obj.length())
        for (key in obj.keys()) map[key] = obj.getInt(key)
        return map
    }

    private companion object {
        const val TAG = "OnDeviceTts"
        const val SAMPLE_RATE = 16_000
        const val INPUT_NAME = "input_ids"
        // Upper bound on characters per synthesis chunk. Small enough that the first
        // chunk starts playing quickly; large enough to avoid choppy per-sentence gaps
        // and repeated inference overhead.
        const val MAX_CHUNK_CHARS = 160
    }
}
