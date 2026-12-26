package com.nuvio.app.features.player

import android.app.Application
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import com.nuvio.app.features.player.PlaybackProblem.Picture
import com.nuvio.app.features.player.PlaybackProblem.Sound
import com.nuvio.app.features.player.PlaybackRemedy.AppDecoders
import com.nuvio.app.features.player.PlaybackRemedy.OtherEngine
import com.nuvio.app.features.player.PlaybackRemedy.OtherSoundTrack
import com.nuvio.app.foldable.FoldProfileStorage
import com.nuvio.app.foldable.ProfileValue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlaybackRepairTest {
    private lateinit var memory: ProfileValue<RepairMemory>
    private val unfixable = mutableListOf<PlaybackProblem>()

    private val dolbyVision4k = playbackTraits("video/hevc", "hvc1.2.4.L153", 2160, listOf("HDR10"), "audio/vnd.dts", null, 6)
    private val other4k = playbackTraits("video/hevc", "hvc1.1.6.L153", 2160, emptyList(), "audio/mp4a-latm", null, 2)

    @Before
    fun initialize() {
        FoldProfileStorage.initialize(RuntimeEnvironment.getApplication())
        memory = ProfileValue("repair_test_${System.nanoTime()}", RepairMemory.serializer(), RepairMemory())
    }

    @Test
    fun everyRemedyIsTriedOnceAndThenNothingIsLeft() {
        val repairs = repairs()
        val local = setOf(AppDecoders, OtherSoundTrack)

        assertEquals(AppDecoders, repairs.next(Sound, dolbyVision4k, local))
        assertEquals(OtherEngine, repairs.next(Sound, dolbyVision4k, local))
        assertEquals(OtherSoundTrack, repairs.next(Sound, dolbyVision4k, local))
        assertNull(repairs.next(Sound, dolbyVision4k, local))
    }

    @Test
    fun theOtherEngineIsLeftOutWhileItMayNotBeUsed() {
        assertNull(repairs(engine = false).next(Picture, dolbyVision4k, emptySet()))
    }

    @Test
    fun whatWorkedComesFirstForTheSameKindOfVideo() {
        assertEquals(AppDecoders, repairs().next(Picture, dolbyVision4k, setOf(AppDecoders)))

        repairs().run {
            next(Picture, dolbyVision4k, setOf(AppDecoders))
            next(Picture, dolbyVision4k, setOf(AppDecoders))
            playFor(30)
        }

        assertEquals(OtherEngine, repairs().next(Picture, dolbyVision4k, setOf(AppDecoders)))
        assertEquals(OtherEngine, repairs().next(Picture, other4k, setOf(AppDecoders)), "a similar video profits too")
        assertEquals(AppDecoders, repairs().next(Sound, dolbyVision4k, setOf(AppDecoders)), "sound is another matter")
    }

    @Test
    fun aKindThatKeepsFailingStartsWithItsRemedy() {
        assertNull(repairs().startWith(dolbyVision4k, setOf(AppDecoders)))
        repeat(2) { repairs().fixPictureWithTheOtherEngine() }

        assertEquals(OtherEngine, repairs().startWith(dolbyVision4k, setOf(AppDecoders)))
        assertNull(repairs().startWith(other4k, setOf(AppDecoders)), "never on a guess from similar videos")
        assertNull(repairs(engine = false).startWith(dolbyVision4k, setOf(AppDecoders)))
    }

    @Test
    fun oneFailureIsNotEnoughToStartWithARemedy() {
        repairs().fixPictureWithTheOtherEngine()

        assertNull(repairs().startWith(dolbyVision4k, setOf(AppDecoders)))
    }

    @Test
    fun theUsualWayIsTriedAgainAfterAWhile() {
        repeat(3) { repairs().fixPictureWithTheOtherEngine() }

        val starts = generateSequence { repairs().startWith(dolbyVision4k, emptySet()) }.take(100).count()

        assertTrue(starts in 1..20, "skipped the usual way $starts times")
    }

    @Test
    fun aRemedyThatShowsNothingDoesNotCountAsAFix() {
        repeat(3) {
            repairs().run {
                next(Picture, dolbyVision4k, emptySet())
                playFor(30, picture = false)
            }
        }

        assertNull(repairs().startWith(dolbyVision4k, emptySet()))
    }

    @Test
    fun seekingIsNotPlaying() {
        val repairs = repairs()
        repairs.next(Picture, dolbyVision4k, emptySet())

        assertFalse(repairs.onPlaying(0))
        assertFalse(repairs.onPlaying(3_600_000))
        assertFalse(repairs.onPlaying(3_601_000))
    }

    @Test
    fun videosThatSimplyPlayLeaveNothingBehind() {
        val repairs = repairs()
        repairs.startWith(other4k, setOf(AppDecoders))
        repairs.playFor(30)

        assertEquals(RepairMemory(), memory.current)
    }

    @Test
    fun aChosenEngineTeachesNothing() {
        val repairs = repairs()
        repairs.next(Picture, dolbyVision4k, emptySet())
        val before = memory.current
        repairs.stopLearning()
        repairs.playFor(60)

        assertEquals(before, memory.current)
    }

    @Test
    fun whatCannotBeFixedIsSaidOncePerSource() {
        val repairs = repairs()
        repeat(3) { repairs.giveUp(Picture) }
        assertEquals(listOf(Picture), unfixable)

        repairs.reset()
        repairs.giveUp(Picture)
        assertEquals(listOf(Picture, Picture), unfixable)
    }

    @Test
    fun theMemoryStaysSmall() {
        val full = (1..500).fold(RepairMemory()) { all, n -> all.learned(listOf("picture", "picture/codec$n"), null, worked = false) }

        assertEquals(200, full.tallies.size)
        assertTrue("picture" in full.tallies && "picture/codec500" in full.tallies)
    }

    @Test
    fun aVideoWithoutADecoderIsNoticed() {
        val tracks = Tracks(
            listOf(
                group(MimeTypes.VIDEO_H265, C.FORMAT_UNSUPPORTED_SUBTYPE, selected = false),
                group(MimeTypes.AUDIO_AAC, C.FORMAT_HANDLED, selected = true),
            ),
        )

        assertTrue(tracks.lacksDecoderFor(Picture))
        assertFalse(tracks.lacksDecoderFor(Sound))
        assertFalse(Tracks(listOf(group(MimeTypes.VIDEO_H265, C.FORMAT_EXCEEDS_CAPABILITIES, selected = true))).lacksDecoderFor(Picture))
        assertFalse(Tracks(listOf(group(MimeTypes.AUDIO_AAC, C.FORMAT_HANDLED, selected = true))).lacksDecoderFor(Picture), "a radio channel")
    }

    private fun group(mime: String, support: Int, selected: Boolean) = Tracks.Group(
        TrackGroup(mime, Format.Builder().setSampleMimeType(mime).build()),
        /* adaptiveSupported = */ false,
        intArrayOf(support),
        booleanArrayOf(selected),
    )

    private fun repairs(engine: Boolean = true) =
        PlaybackRepairs(memory, canSwitchEngine = { engine }, switchEngine = { engine }, onUnfixable = unfixable::add)

    private fun PlaybackRepairs.fixPictureWithTheOtherEngine() {
        assertEquals(OtherEngine, next(Picture, dolbyVision4k, emptySet()))
        playFor(30)
    }

    private fun PlaybackRepairs.playFor(seconds: Int, picture: Boolean = true) {
        for (second in 0..seconds) if (onPlaying(second * 1_000L)) judge(picture = picture, sound = true)
    }
}
