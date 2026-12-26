@file:androidx.annotation.OptIn(UnstableApi::class)

package com.nuvio.app.features.player

import android.content.Context
import android.content.res.Configuration
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.os.Build
import android.util.Log
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import java.nio.ByteBuffer

private const val TAG = "NuvioDownmix"

/**
 * What the output that media plays on now can take, or null when sound should go there as it is. [takesDolby] tells
 * whether it takes Dolby Digital.
 */
internal fun Context.outputLayout(takesDolby: () -> Boolean = { false }): SpeakerLayout? = runCatching {
    val audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
    // Spatial audio makes headphones sound like surround, and needs every channel for it.
    if (audio.spatializesSurround()) return null
    val device = audio.mediaOutputDevice() ?: return null
    val isTv = resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK == Configuration.UI_MODE_TYPE_TELEVISION
    val layout = outputChannels(device.type, device.pcmChannels(), isTv)?.let(SpeakerLayout::forOutput)
    // An ordinary ARC or optical cable has room for two channels, or for six that are packed.
    if (layout == SpeakerLayout.Stereo && device.type in CABLES && takesDolby()) SpeakerLayout.Dolby51 else layout
}.getOrNull()

/** How many channels an output of this [type] plays, or null when only the system knows. */
internal fun outputChannels(type: Int, reported: Int?, isTv: Boolean): Int? = when (type) {
    AudioDeviceInfo.TYPE_WIRED_HEADSET,
    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
    AudioDeviceInfo.TYPE_LINE_ANALOG,
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
    AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE,
    AudioDeviceInfo.TYPE_HEARING_AID,
    AudioDeviceInfo.TYPE_BLE_HEADSET,
    AudioDeviceInfo.TYPE_BLE_SPEAKER,
    AudioDeviceInfo.TYPE_BLE_BROADCAST,
    // Undecoded, an optical cable carries more. Decoded sound is stereo there.
    AudioDeviceInfo.TYPE_LINE_DIGITAL -> 2
    // Some TVs make surround out of their own speakers, and say so or not. Phones have two sides.
    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> if (isTv) reported else maxOf(reported ?: 2, 2)
    else -> reported
}

/** The most channels of decoded sound that this output says it takes, or null when it doesn't say. */
internal fun AudioDeviceInfo.pcmChannels(): Int? {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        audioProfiles.filter { Util.isEncodingLinearPcm(it.format) }
            .flatMap { profile -> (profile.channelMasks + profile.channelIndexMasks).map(Integer::bitCount) }
            .maxOrNull()?.let { return it }
    }
    return (channelCounts.toList() + (channelMasks + channelIndexMasks).map(Integer::bitCount)).maxOrNull()
}

private fun AudioManager.spatializesSurround(): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S_V2) return false
    val film = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
        .build()
    val surround = AudioFormat.Builder()
        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
        .setSampleRate(48_000)
        .setChannelMask(AudioFormat.CHANNEL_OUT_5POINT1)
        .build()
    return spatializer.isAvailable && spatializer.isEnabled && spatializer.canBeSpatialized(film, surround)
}

private val CABLES = listOf(
    AudioDeviceInfo.TYPE_HDMI,
    AudioDeviceInfo.TYPE_HDMI_ARC,
    AudioDeviceInfo.TYPE_HDMI_EARC,
    AudioDeviceInfo.TYPE_LINE_DIGITAL,
)

/** What the output was found to take, for the processor to read when the sink is set up. */
internal class OutputLayout {
    @Volatile
    var layout: SpeakerLayout? = null
}

/**
 * Keeps [current], which a [DownmixProcessor] inside [sink] mixes down to, at what the output can play. When the output
 * changes during a film, [sink] is set up again for the same sound, and plays on without a new decoder.
 */
internal class SpeakerSink(
    sink: AudioSink,
    private val current: OutputLayout,
    private val now: () -> Long = System::nanoTime,
    private val look: () -> SpeakerLayout?,
) : ForwardingAudioSink(sink) {

    private var again: (() -> Unit)? = null
    private var channels = 0
    private var lookedAt = 0L
    private var isInsideBuffer = false

    override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        lookAgain()
        super.configure(inputFormat, specifiedBufferSize, outputChannels)
        isInsideBuffer = false
        channels = inputFormat.channelCount
        // What an encoder put before the sound is already gone then.
        val rest = inputFormat.buildUpon().setEncoderDelay(0).build()
        again = { super.configure(rest, specifiedBufferSize, outputChannels) }
            .takeIf { inputFormat.sampleMimeType == MimeTypes.AUDIO_RAW }
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        // The sink wants a buffer it has begun to be finished before anything else.
        if (!isInsideBuffer && now() - lookedAt >= LOOK_EVERY_NS) followOutput()
        val consumed = super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
        isInsideBuffer = !consumed
        return consumed
    }

    override fun flush() {
        isInsideBuffer = false
        super.flush()
    }

    override fun reset() {
        isInsideBuffer = false
        super.reset()
    }

    private fun followOutput() {
        val before = current.layout
        lookAgain()
        val after = current.layout
        if (before == after) return
        // Stereo sounds the same on every output.
        val matters = listOfNotNull(before, after).any {
            Downmix.matrix(channels, it) != null || it == SpeakerLayout.Dolby51 && Downmix.speakersOf(channels) != null
        }
        if (!matters) return
        Log.i(TAG, "The output changed: $channels channels, mixed down to ${after ?: "nothing"}")
        try {
            again?.invoke()
        } catch (error: AudioSink.ConfigurationException) {
            Log.w(TAG, "Going on as before", error)
        }
    }

    private fun lookAgain() {
        lookedAt = now()
        current.layout = look()
    }

    private companion object {
        const val LOOK_EVERY_NS = 1_000_000_000L
    }
}
