package com.nuviomax.tv

import android.app.NativeActivity
import android.content.ActivityNotFoundException
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageInstaller
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import android.text.format.DateFormat
import android.view.Display
import android.view.KeyEvent
import java.io.File
import java.io.IOException
import kotlin.math.abs

/** Starts the Rust app, and does for it what only an Activity can. */
class MainActivity : NativeActivity() {
    private val screens = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) = Unit
        override fun onDisplayRemoved(id: Int) = Unit
        override fun onDisplayChanged(id: Int) {
            screen()?.takeIf { it.displayId == id }?.let { shows(it.refreshRate) }
        }
    }

    private fun screen() = getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)

    override fun onCreate(state: Bundle?) {
        if (starts.getBoolean(LIGHT, false)) setTheme(R.style.App_Light)
        super.onCreate(state)
        getSystemService(DisplayManager::class.java)?.registerDisplayListener(screens, Handler(Looper.getMainLooper()))
    }

    override fun onDestroy() {
        getSystemService(DisplayManager::class.java)?.unregisterDisplayListener(screens)
        super.onDestroy()
    }

    /**
     * Called from Rust. Asks for the TV's quickest mode with the size it has, or for one near 60 pictures a second when
     * more are too many for this device. Returns how many it shows now. A change is told to [shows].
     */
    fun quicken(most: Boolean): Float {
        val screen = screen() ?: return 0f
        runOnUiThread {
            val modes = screen.sameSize()
            // Right after a film the TV can still have that one's mode.
            val now = modes.firstOrNull { it.modeId == window.attributes.preferredDisplayModeId } ?: screen.mode
            val best = modes.filter { most || it.refreshRate < 61f }.maxByOrNull { it.refreshRate } ?: now
            // 60 instead of 59.94 isn't worth a black moment.
            ask(if (abs(best.refreshRate - now.refreshRate) > 1f) best else now)
        }
        return screen.refreshRate
    }

    /** Written in Rust (`android.rs`). */
    private external fun shows(rate: Float)

    private val starts by lazy { getSharedPreferences("start", MODE_PRIVATE) }

    /** Called from Rust. The next start begins on light or dark paper, as the app's theme has it. */
    fun startsLight(light: Boolean) {
        if (starts.getBoolean(LIGHT, false) == light) return
        starts.edit().putBoolean(LIGHT, light).apply()
        // Before Android 12 the very first picture is always the dark one.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val theme = if (light) R.style.App_Light else R.style.App
            runOnUiThread { splashScreen.setSplashScreenTheme(theme) }
        }
    }

    /** Called from Rust. `request` is the JSON that `media3.rs` writes. */
    fun play(request: String) {
        startActivity(Intent(this, PlayerActivity::class.java).putExtra(PlayerActivity.REQUEST, request))
    }

    /** Called from Rust. `request` is the JSON that `wall.rs` writes. */
    fun wall(request: String) = WallActivity.open(this, request)

    /** Called from Rust. `request` is the JSON that `sites.rs` writes. */
    fun site(request: String) = SiteActivity.open(this, request)

    /** Called from Rust. `order` is the JSON that `speaker/android.rs` writes. */
    fun music(order: String) = MusicService.order(applicationContext, order)

    private val sounds by lazy { Sounds(applicationContext) }

    /** Called from Rust, on the thread for sounds. `at` is a place in `Sounds.kt`. */
    fun sound(at: Int, loud: Float) = sounds.play(at, loud)

    /** Called from Rust, to leave the app while its music goes on. */
    fun hide() = runOnUiThread { moveTaskToBack(true) }

    /** Called from Rust with a web address. Returns whether something could open it. */
    fun openPage(url: String): Boolean = try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }

    /** Called from Rust with a checked app file. Android then asks whether to install it. */
    fun install(path: String): Boolean = try {
        val installer = packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(packageName)
        installer.openSession(installer.createSession(params)).use { session ->
            val file = File(path)
            session.openWrite("app", 0, file.length()).use { out ->
                file.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val answer = Intent(this, InstallAnswer::class.java)
            val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or mutable
            session.commit(PendingIntent.getBroadcast(this, 0, answer, flags).intentSender)
        }
        true
    } catch (_: IOException) {
        false
    } catch (_: SecurityException) {
        false
    }

    /** Called from Rust. Whether the clock is set to say 8:15 PM and not 20:15. */
    fun halvesTheDay(): Boolean = !DateFormat.is24HourFormat(this)

    /** Called from Rust. Whether something here turns speech into words. */
    fun canListen(): Boolean = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).resolveActivity(packageManager) != null

    /** Called from Rust. 1 when the TV takes HDR10, HDR10+ or HLG, and 2 more for Dolby Vision. */
    fun hdrKinds(): Int {
        val display = screen() ?: return 0
        val kinds = if (Build.VERSION.SDK_INT >= 34) {
            display.mode.supportedHdrTypes
        } else {
            @Suppress("DEPRECATION")
            display.hdrCapabilities?.supportedHdrTypes
        } ?: return 0
        val vision = Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION
        return (if (kinds.any { it != vision }) 1 else 0) + (if (vision in kinds) 2 else 0)
    }

    /** Called from Rust, on its own thread. */
    fun listen() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Say a film, a series or a name")
        startActivityForResult(intent, LISTEN)
    }

    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        super.onActivityResult(request, result, data)
        if (request != LISTEN || result != RESULT_OK) return
        data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let(::heard)
    }

    /** Written in Rust (`android.rs`). */
    private external fun heard(words: String)

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // Game controllers and some remotes send their own OK and Back.
        val same = when (event.keyCode) {
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_NUMPAD_ENTER -> KeyEvent.KEYCODE_DPAD_CENTER
            KeyEvent.KEYCODE_BUTTON_B -> KeyEvent.KEYCODE_BACK
            else -> return super.dispatchKeyEvent(event)
        }
        return super.dispatchKeyEvent(KeyEvent(event.downTime, event.eventTime, event.action, same, event.repeatCount))
    }

    private companion object {
        private const val LIGHT = "light"
        const val LISTEN = 1

        // Android starts the Rust app by itself, but finds `heard` only this way.
        init {
            System.loadLibrary("nuvio_max")
        }
    }
}
