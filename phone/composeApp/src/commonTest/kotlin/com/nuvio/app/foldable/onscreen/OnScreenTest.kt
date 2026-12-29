package com.nuvio.app.foldable.onscreen

import com.nuvio.app.features.details.MetaPerson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class OnScreenTest {
    /** Faces are numbers, and a picture holds the numbers of those in it. */
    private class Reader(val ready: Boolean = true) : FaceReader {
        val learnt = mutableListOf<String>()
        override suspend fun prepare() = ready
        override suspend fun learn(photo: String): FloatArray? {
            learnt += photo
            return photo.toFloatOrNull()?.let { floatArrayOf(it) }
        }
        override suspend fun find(picture: FilmPicture, cast: List<List<FloatArray>>) =
            picture.rgba.map { face -> cast.indexOfFirst { known -> known.any { it[0] == face.toFloat() } } }.filter { it >= 0 }
        var rests = 0
        override fun rest() {
            rests++
        }
    }

    private fun picture(vararg faces: Int) = FilmPicture(ByteArray(faces.size) { faces[it].toByte() }, 1, 1, false)

    /** An id that no service is asked about. */
    private fun question(vararg known: MetaPerson, drawn: Boolean = false) = CastQuestion("test", "movie", null, null, null, drawn, known.toList())

    private fun TestScope.settle() {
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        runCurrent()
    }

    private val people = arrayOf(MetaPerson("A", "One", "1"), MetaPerson("B", photo = "2"), MetaPerson("C", "Robot (voice)", "3"), MetaPerson("D"))

    @Test
    fun `a pause names who is in the picture`() = runTest {
        val reader = Reader()
        val onScreen = OnScreen { reader }
        backgroundScope.launch { onScreen.look() }
        assertNull(onScreen.shown)
        onScreen.meet(question(*people))
        assertEquals(listOf("1", "2"), reader.learnt)
        onScreen.pause(picture(2, 1))
        settle()
        assertEquals(PeopleShown.Kind.OnScreen to listOf("B", "A"), onScreen.shown?.run { kind to people.map(Actor::name) })
        onScreen.goOn()
        settle()
        assertEquals(PeopleShown.Kind.Cast, onScreen.shown?.kind)
        onScreen.pause(picture(3, 9))
        settle()
        assertEquals(PeopleShown.Kind.Cast to listOf("A", "B", "C", "D"), onScreen.shown?.run { kind to people.map(Actor::name) })
        onScreen.forget()
        assertNull(onScreen.shown)
    }

    @Test
    fun `a pause before the faces are known is looked at later`() = runTest {
        val onScreen = OnScreen { Reader() }
        backgroundScope.launch { onScreen.look() }
        onScreen.pause(picture(1))
        settle()
        assertNull(onScreen.shown)
        onScreen.meet(question(*people))
        settle()
        assertEquals(PeopleShown.Kind.OnScreen, onScreen.shown?.kind)
    }

    @Test
    fun `going on in the middle of a look gives the memory back`() = runTest {
        val slow = Reader()
        val onScreen = OnScreen { object : FaceReader by slow { override suspend fun find(picture: FilmPicture, cast: List<List<FloatArray>>) = awaitCancellation() } }
        backgroundScope.launch { onScreen.look() }
        onScreen.meet(question(*people))
        onScreen.pause(picture(1))
        settle()
        assertEquals(1, slow.rests)
        onScreen.goOn()
        settle()
        assertEquals(2, slow.rests)
    }

    @Test
    fun `without the network of faces it names the cast`() = runTest {
        val reader = Reader(ready = false)
        val onScreen = OnScreen { reader }
        backgroundScope.launch { onScreen.look() }
        onScreen.meet(question(*people))
        onScreen.pause(picture(1))
        settle()
        assertEquals(PeopleShown.Kind.Cast, onScreen.shown?.kind)
        assertEquals(emptyList(), reader.learnt)
    }

    @Test
    fun `a drawn title names its voices`() = runTest {
        val reader = Reader()
        val onScreen = OnScreen { reader }
        onScreen.meet(question(*people, drawn = true))
        assertEquals(PeopleShown.Kind.Voices, onScreen.shown?.kind)
        assertEquals(emptyList(), reader.learnt)
    }
}
