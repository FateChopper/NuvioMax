package com.nuvio.app.features.player.models

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.nuvio.app.features.player.motion.MotionShaders
import com.nuvio.app.features.player.upscale.UpscalePlan
import com.nuvio.app.features.player.upscale.files
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ModelUpdatesTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val keys = keyPair()
    private val website = mutableMapOf<String, ByteArray>()
    private val asked = mutableListOf<String>()
    private val smallest = "//!HOOK LUMA\nvec4 hook() { return vec4(1.0); }\n".encodeToByteArray()

    private fun keyPair() = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()

    private fun load(place: String, limit: Int): ByteArray {
        asked += place
        return website[place]?.also { assertTrue(it.size <= limit) } ?: throw IOException("404 $place")
    }

    private fun update() = ModelUpdates.update(context, ::load, keys.public)

    /** The app's own set as [number], with its lightest model replaced. */
    private fun offer(number: Int, format: Int = 1, signer: java.security.KeyPair = keys) {
        val sum = MessageDigest.getInstance("SHA-256").digest(smallest).joinToString("") { "%02x".format(it) }
        val own = Json.parseToJsonElement(AppModels.catalogueText).jsonObject
        val list = JsonObject(
            own + mapOf(
                "number" to JsonPrimitive(number),
                "format" to JsonPrimitive(format),
                "models" to buildJsonArray {
                    own.getValue("models").jsonArray.map { it.jsonObject }.forEach { model ->
                        val replaced = model["id"] == JsonPrimitive("Anime4kSmall")
                        add(if (replaced) JsonObject(model + ("file" to JsonPrimitive("New.glsl"))) else model)
                    }
                },
                "files" to JsonObject(
                    own.getValue("files").jsonObject + ("New.glsl" to buildJsonObject {
                        put("size", smallest.size)
                        put("sha256", sum)
                    }),
                ),
            ),
        ).toString()
        val signature = Signature.getInstance("SHA256withECDSA").run {
            initSign(signer.private)
            update(list.encodeToByteArray())
            Base64.getEncoder().encodeToString(sign())
        }
        val set = buildJsonObject {
            put("catalogue", list)
            put("signature", signature)
        }
        website["models.json"] = buildJsonObject { put("sets", buildJsonArray { add(set) }) }.toString().encodeToByteArray()
        website["models/$number/New.glsl"] = smallest
    }

    @Before
    fun freshStart() {
        ModelStore.restart()
        File(context.filesDir, "models").deleteRecursively()
        preferences(context).edit().clear().commit()
    }

    @Test
    fun `the app's own list fits its files`() {
        val own = ModelStore.current(context)
        assertNull(own.folder)
        own.catalogue.needed.forEach { own.catalogue.check(it, modelBytes(context, it, folder = null)) }
        MotionShaders.parse(own.motion(context))
    }

    @Test
    fun `a newer set is used at once, and only what changed is loaded`() {
        offer(3)
        assertTrue(update())
        assertEquals(listOf("models.json", "models/3/New.glsl"), asked)
        val set = ModelStore.current(context)
        assertEquals(3, set.catalogue.number)
        val lightest = set.upscaling.film.last()
        assertTrue(smallest.contentEquals(UpscalePlan(listOf(lightest)).files(context).single().readBytes()))
        assertEquals(AppModels.catalogue.files.getValue("motion.glsl").size, set.motion(context).encodeToByteArray().size)
        assertFalse(update(), "nothing newer")
    }

    @Test
    fun `sets that aren't ours, or aren't for this app, change nothing`() {
        offer(3, signer = keyPair())
        assertFalse(update())
        offer(3, format = 2)
        assertFalse(update())
        offer(2)
        assertFalse(update())
        offer(3)
        website["models/3/New.glsl"] = smallest.reversedArray()
        assertFailsWith<IOException> { update() }
        website.remove("models/3/New.glsl")
        assertFailsWith<IOException> { update() }
        website["models.json"] = "<html>".encodeToByteArray()
        assertFailsWith<IllegalArgumentException> { update() }
        assertNull(ModelStore.current(context).folder)
    }

    @Test
    fun `a set this device can't run isn't loaded again, but the next one is`() {
        offer(3)
        update()
        assertNull(ModelStore.reject(context, ModelStore.current(context)).folder)
        assertFalse(update())
        offer(4)
        assertTrue(update())
    }

    @Test
    fun `a set is still there after a restart, and an older one is cleared away`() {
        offer(3)
        update()
        offer(4)
        update()
        ModelStore.restart()
        assertEquals(4, ModelStore.current(context, keys.public).catalogue.number)
        assertEquals(listOf("4"), File(context.filesDir, "models").list().orEmpty().toList())
    }

    @Test
    fun `a damaged file makes the app go back to its own models`() {
        offer(3)
        update()
        File(context.filesDir, "models/3/New.glsl").writeText("half")
        ModelStore.restart()
        assertNull(ModelStore.current(context, keys.public).folder)
    }

    @Test
    fun `after a restart, a set with a foreign signature makes way for the app's own`() {
        offer(3)
        update()
        ModelStore.restart()
        // The test's key isn't the project's.
        assertNull(ModelStore.current(context).folder)
        assertTrue(File(context.filesDir, "models").listFiles().orEmpty().isEmpty())
    }

    @Test
    fun `the real list from the publishing tool opens with the key in the app`() {
        val sample = assertNotNull(javaClass.getResource("/models/models.json")).readText()
        val (_, catalogue) = assertNotNull(ModelFeed.parse(sample).newest())
        assertEquals(1, catalogue.number)
    }

    @Test
    fun `shaders for motion with a missing step are refused`() {
        val text = ModelStore.current(context).motion(context)
        assertFailsWith<IllegalArgumentException> { MotionShaders.parse(text.replace("//!STEP Settle", "// Settle")) }
    }
}
