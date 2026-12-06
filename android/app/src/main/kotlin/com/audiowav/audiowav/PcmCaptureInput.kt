package com.audiowav.audiowav

import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord

/** stop() interrupts read(); close() belongs exclusively to the processing worker. */
interface PcmCaptureInput : AutoCloseable {
    fun start()
    fun read(stereo: ShortArray): Int
    fun stop()
}

@android.annotation.TargetApi(29)
internal class PlaybackCaptureInput(config: AudioPlaybackCaptureConfiguration) : PcmCaptureInput {
    private val record: AudioRecord
    init {
        val minimum = AudioRecord.getMinBufferSize(48000, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        check(minimum > 0) { "Entrada de captura no compatible." }
        record = AudioRecord.Builder().setAudioFormat(AudioFormat.Builder().setSampleRate(48000)
            .setChannelMask(AudioFormat.CHANNEL_IN_STEREO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(maxOf(minimum, 19200)).setAudioPlaybackCaptureConfig(config).build()
    }
    override fun start() {
        check(record.state == AudioRecord.STATE_INITIALIZED) { "No se pudo abrir la captura interna." }
        record.startRecording()
        check(record.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "Android no inició la captura." }
    }
    override fun read(stereo: ShortArray) = record.read(stereo, 0, stereo.size, AudioRecord.READ_BLOCKING)
    override fun stop() = record.stop()
    override fun close() { runCatching { record.stop() }; record.release() }
}
