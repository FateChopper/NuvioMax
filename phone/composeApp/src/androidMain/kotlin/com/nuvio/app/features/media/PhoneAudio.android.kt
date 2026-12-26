package com.nuvio.app.features.media

import android.Manifest
import android.app.Activity
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val AudioPermission =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

@Composable
internal actual fun rememberPhoneAudio(): PhoneAudio {
    val context = LocalContext.current
    val activity = LocalActivity.current
    var allowed by remember { mutableStateOf(context.canReadAudio()) }
    // It can also be granted or taken away in the system's settings.
    LifecycleResumeEffect(context) {
        allowed = context.canReadAudio()
        onPauseOrDispose {}
    }
    val answers = remember(context) { context.getSharedPreferences("phone_audio", Context.MODE_PRIVATE) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        allowed = granted
        // Perhaps for good, and then only the system's settings can change it. They open at the next tap: this one was answered.
        answers.edit().putBoolean(Refused, !granted && activity?.mayAskAgain() == false).apply()
    }
    return remember(context, activity, launcher, allowed) {
        PhoneAudio(allowed, ask = {
            if (activity != null && answers.getBoolean(Refused, false) && !activity.mayAskAgain()) activity.openAppSettings()
            else launcher.launch(AudioPermission)
        }, load = { context.phoneTracks() })
    }
}

private const val Refused = "refused"

private fun Activity.mayAskAgain() = ActivityCompat.shouldShowRequestPermissionRationale(this, AudioPermission)

private fun Context.canReadAudio() = ContextCompat.checkSelfPermission(this, AudioPermission) == PackageManager.PERMISSION_GRANTED

private fun Activity.openAppSettings() {
    runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) }
}

/** Songs and audiobooks; not ringtones, alarms and notification sounds. */
private suspend fun Context.phoneTracks(): List<PhoneTrack> = withContext(Dispatchers.IO) {
    val marksBooks = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
    val audio = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    val columns = listOfNotNull(
        MediaStore.Audio.Media._ID,
        MediaStore.Audio.Media.TITLE,
        MediaStore.Audio.Media.ARTIST,
        MediaStore.Audio.Media.ALBUM,
        MediaStore.Audio.Media.ALBUM_ID,
        MediaStore.Audio.Media.DURATION,
        if (marksBooks) MediaStore.Audio.Media.IS_AUDIOBOOK else null,
    )
    val wanted = "${MediaStore.Audio.Media.IS_MUSIC} != 0" + if (marksBooks) " OR ${MediaStore.Audio.Media.IS_AUDIOBOOK} != 0" else ""
    val order = "${MediaStore.Audio.Media.ALBUM}, ${MediaStore.Audio.Media.TRACK}, ${MediaStore.Audio.Media.TITLE}"
    contentResolver.query(audio, columns.toTypedArray(), wanted, null, order)?.use { rows ->
        buildList {
            while (rows.moveToNext()) {
                val albumId = rows.getLong(4)
                val album = rows.getString(3).known()
                val uri = ContentUris.withAppendedId(audio, rows.getLong(0)).toString()
                val track = AudioTrack(
                    id = uri,
                    title = rows.getString(1).known().ifEmpty { album },
                    artist = rows.getString(2).known(),
                    url = uri,
                    artworkUrl = ContentUris.withAppendedId(AlbumArt, albumId).toString(),
                    durationMs = rows.getLong(5),
                )
                add(PhoneTrack(track, album, albumId.toString(), isBook = marksBooks && rows.getInt(6) != 0))
            }
        }
    }.orEmpty()
}

private fun String?.known(): String = this?.takeUnless { it == MediaStore.UNKNOWN_STRING }.orEmpty()

private val AlbumArt: Uri = Uri.parse("content://media/external/audio/albumart")
