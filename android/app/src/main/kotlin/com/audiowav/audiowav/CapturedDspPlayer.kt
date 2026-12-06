package com.audiowav.audiowav

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioTrack
import android.os.Process
import android.os.SystemClock
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** One worker owns the recorder, output, JNI engine and source attenuation. No PCM is saved. */
@android.annotation.TargetApi(29)
class CapturedDspPlayer private constructor(
    private val inputFactory: () -> PcmCaptureInput,
    initialSettings: JSONObject,
    private val audioManager: AudioManager,
    private val onUpdate: (Map<String, Any?>) -> Unit,
    private val onError: (String) -> Unit
) {
    constructor(capture: AudioPlaybackCaptureConfiguration, settings: JSONObject,
        audioManager: AudioManager, onUpdate: (Map<String, Any?>) -> Unit, onError: (String) -> Unit
    ) : this({ PlaybackCaptureInput(capture) }, settings, audioManager, onUpdate, onError)

    companion object {
        /** Test seam supplies generated samples; it never authorizes real capture. */
        internal fun generated(input: PcmCaptureInput, settings: JSONObject,
            audioManager: AudioManager, onUpdate: (Map<String, Any?>) -> Unit, onError: (String) -> Unit
        ) = CapturedDspPlayer({ input }, settings, audioManager, onUpdate, onError)
    }
    @Volatile private var stopped = false
    @Volatile private var settings = initialSettings
    @Volatile private var sessions: Set<Int> = emptySet()
    @Volatile var audioSessionId = 0
        private set
    private val thread = Thread({ run() }, "Audiowav-LiveDSP")
    // Only stop/pause may be called across threads to interrupt blocking I/O.
    // Creation, processing and release remain owned by the worker.
    @Volatile private var recorder: PcmCaptureInput? = null
    @Volatile private var sink: AudioTrack? = null
    fun start() = thread.start()
    fun stop() {
        stopped = true
        runCatching { recorder?.stop() }
        runCatching { sink?.pause() }
        thread.interrupt()
    }
    fun configure(next: JSONObject) { settings = next }
    fun sourceSessions(next: Set<Int>) { sessions = next }
    internal fun awaitStopped(timeoutMs: Long): Boolean { thread.join(timeoutMs); return !thread.isAlive }

    private fun run() {
        if (stopped) return
        var record: PcmCaptureInput? = null
        var output: AudioTrack? = null
        var engine: NativeReverb? = null
        var rack: EffectRack? = null
        val attenuator = SourceAttenuator()
        val meter = CaptureSignalMeter()
        val pcm = ShortArray(1024)
        val encoded = ShortArray(1024)
        val block = ByteBuffer.allocateDirect(512 * 8).order(ByteOrder.nativeOrder())
        val floats = block.asFloatBuffer()
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            record = inputFactory()
            recorder = record
            val outputMin = AudioTrack.getMinBufferSize(48000, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
            check(outputMin > 0) { "Salida DSP no compatible." }
            output = AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_NONE).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(48000).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setBufferSizeInBytes(maxOf(outputMin, 9600)).setTransferMode(AudioTrack.MODE_STREAM).build()
            sink = output
            check(output.state == AudioTrack.STATE_INITIALIZED)
            audioSessionId = output.audioSessionId
            rack = EffectRack(audioSessionId)
            engine = NativeReverb(48000)
            if (stopped) return
            record.start()
            val started = SystemClock.elapsedRealtime()
            val continuity = CaptureContinuity(started)
            var applied: JSONObject? = null
            var wasMuted = false
            var playing = false
            var writtenFrames = 0L
            var processedFrames = 0L
            var maxMicros = 0L
            var lastPublish = 0L
            var lastControlCheck = 0L
            var oldSessions: Set<Int> = emptySet()
            while (!stopped) {
                val count = record.read(pcm)
                if (stopped) break
                check(count >= 0) { "Se interrumpió la captura ($count)." }
                val now = SystemClock.elapsedRealtime()
                if (count == 0) {
                    check(!continuity.startupTimedOut(now)) { "No llegó señal de la app elegida. Reproduce una canción y vuelve a activar el DSP." }
                    Thread.sleep(5); continue
                }
                check(count % 2 == 0) { "La captura perdió la alineación estéreo." }
                val peak = meter.add(pcm, count)
                continuity.observe(now, meter.signalDetected && peak > 4)
                check(!continuity.startupTimedOut(now)) { "No llegó señal de la app elegida. Reproduce una canción y vuelve a activar el DSP." }
                if (now - lastControlCheck >= 1000 || sessions != oldSessions) {
                    check(audioManager.mode == AudioManager.MODE_NORMAL) { "DSP detenido porque el teléfono está usando audio de comunicación." }
                    if (wasMuted && continuity.controlSilencedInput(now)) {
                        attenuator.disable("La captura dejó de recibir señal al controlar el original. Se usa un retorno de reverb.")
                    }
                    val muted = attenuator.update(sessions, playing &&
                        (continuity.recent(now) || continuity.holdForVerification(now)))
                    val actualMuted = muted && attenuator.failure == null
                    continuity.muted(actualMuted, now)
                    if (wasMuted != actualMuted) applied = null
                    wasMuted = actualMuted
                    oldSessions = sessions
                    lastControlCheck = now
                }
                val next = settings
                if (applied !== next) {
                    engine.configure(CaptureDspSettings.from(next, wasMuted))
                    rack.apply(next)
                    val balance = next.optDouble("balance", 0.0).let { if (it.isFinite()) it.coerceIn(-1.0, 1.0) else 0.0 }
                    @Suppress("DEPRECATION")
                    output.setStereoVolume((1 - balance.coerceAtLeast(0.0)).toFloat(),
                        (1 + balance.coerceAtMost(0.0)).toFloat())
                    applied = next
                }
                val frames = count / 2
                for (i in 0 until count) floats.put(i, pcm[i] / 32768f)
                val processingStart = System.nanoTime()
                engine.process(block, frames)
                maxMicros = maxOf(maxMicros, (System.nanoTime() - processingStart) / 1000)
                processedFrames += frames
                for (i in 0 until count) encoded[i] = (floats.get(i).coerceIn(-1f, 1f) * 32767).toInt().toShort()
                var offset = 0
                while (!stopped && offset < count) {
                    val written = output.write(encoded, offset, count - offset,
                        if (playing) AudioTrack.WRITE_BLOCKING else AudioTrack.WRITE_NON_BLOCKING)
                    if (stopped) break
                    check(written >= 0) { "Se interrumpió la salida DSP ($written)." }
                    offset += written
                    writtenFrames += written / 2
                    if (!playing && (writtenFrames >= output.bufferSizeInFrames || written == 0)) {
                        output.play(); playing = true
                    }
                    if (written == 0) Thread.sleep(2)
                }
                if (now - lastPublish >= 250) {
                    onUpdate(meter.snapshot() + mapOf("dspReady" to (continuity.receivedSignal && playing), "originalMuted" to wasMuted,
                        "muteError" to attenuator.failure, "outputSession" to audioSessionId,
                        "signalRecent" to continuity.recent(now),
                        "processedFrames" to processedFrames, "maxProcessMicros" to maxMicros,
                        "underruns" to output.underrunCount, "outputCapabilities" to rack.capabilities()))
                    lastPublish = now
                }
            }
        } catch (failure: Throwable) {
            if (!stopped) onError(failure.localizedMessage ?: "El DSP externo se interrumpió.")
        } finally {
            recorder = null; sink = null
            // Restore the source even if decoding, JNI, permission or output fails.
            attenuator.close()
            runCatching { output?.pause() }; runCatching { output?.release() }
            runCatching { record?.close() }
            runCatching { rack?.release() }; runCatching { engine?.close() }
            audioSessionId = 0
            pcm.fill(0); encoded.fill(0)
        }
    }
}
