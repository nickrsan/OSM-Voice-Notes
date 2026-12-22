package org.osm.voicenotes.core.platform

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Uncompressed mono 16-bit little-endian audio held in memory. */
class PcmAudio(
    val bytes: ByteArray,
    val sampleRate: Int
) {
    val durationMillis: Long
        get() = bytes.size.toLong() / BYTES_PER_SAMPLE * 1_000L / sampleRate

    companion object {
        const val BYTES_PER_SAMPLE = 2
    }
}

/** Turns a recording into [PcmAudio]. */
fun interface PcmDecoder {
    fun decode(audioFile: File): PcmAudio
}

/**
 * Decodes the app's `.m4a` (AAC) recordings with `MediaCodec`. The result stays in memory, so no
 * second copy of the audio is ever written to storage; two minutes at 16 kHz is under 4 MB.
 */
class M4aPcmDecoder : PcmDecoder {

    override fun decode(audioFile: File): PcmAudio {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(audioFile.absolutePath)
            val trackIndex = (0 until extractor.trackCount).firstOrNull { index ->
                extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw IOException("The recording has no audio track")
            extractor.selectTrack(trackIndex)

            val format = extractor.getTrackFormat(trackIndex)
            val mimeType = requireNotNull(format.getString(MediaFormat.KEY_MIME))
            val codec = MediaCodec.createDecoderByType(mimeType)
            try {
                codec.configure(format, null, null, 0)
                codec.start()
                return drain(extractor, codec, format)
            } finally {
                codec.release()
            }
        } finally {
            extractor.release()
        }
    }

    /** Feeds compressed samples in and collects decoded audio until the end of the stream. */
    private fun drain(extractor: MediaExtractor, codec: MediaCodec, inputFormat: MediaFormat): PcmAudio {
        var sampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channelCount = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val decoded = ByteArrayOutputStream()
        val info = MediaCodec.BufferInfo()
        var isInputFinished = false
        var idlePolls = 0

        while (idlePolls < MAX_IDLE_POLLS) {
            if (!isInputFinished) {
                val inputIndex = codec.dequeueInputBuffer(POLL_TIMEOUT_MICROS)
                if (inputIndex >= 0) {
                    val buffer = requireNotNull(codec.getInputBuffer(inputIndex))
                    val size = extractor.readSampleData(buffer, 0)
                    if (size < 0) {
                        codec.queueInputBuffer(inputIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        isInputFinished = true
                    } else {
                        codec.queueInputBuffer(inputIndex, 0, size, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }

            val outputIndex = codec.dequeueOutputBuffer(info, POLL_TIMEOUT_MICROS)
            when {
                outputIndex >= 0 -> {
                    idlePolls = 0
                    val buffer = requireNotNull(codec.getOutputBuffer(outputIndex))
                    buffer.position(info.offset)
                    val chunk = ByteArray(info.size)
                    buffer.get(chunk)
                    decoded.write(chunk)
                    codec.releaseOutputBuffer(outputIndex, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                        return PcmAudio(downmixToMono(decoded.toByteArray(), channelCount), sampleRate)
                    }
                }

                outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    sampleRate = codec.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channelCount = codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                }

                else -> idlePolls++
            }
        }
        throw IOException("The audio decoder stopped responding")
    }

    private companion object {
        const val POLL_TIMEOUT_MICROS = 10_000L
        const val MAX_IDLE_POLLS = 500
    }
}

/** Averages interleaved 16-bit channels into one. Mono input is returned unchanged. */
fun downmixToMono(pcm: ByteArray, channelCount: Int): ByteArray {
    if (channelCount <= 1) return pcm
    val source = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
    val frameCount = source.remaining() / channelCount
    val mono = ByteBuffer.allocate(frameCount * PcmAudio.BYTES_PER_SAMPLE).order(ByteOrder.LITTLE_ENDIAN)
    repeat(frameCount) { frame ->
        var sum = 0
        repeat(channelCount) { channel -> sum += source.get(frame * channelCount + channel) }
        mono.putShort((sum / channelCount).toShort())
    }
    return mono.array()
}
