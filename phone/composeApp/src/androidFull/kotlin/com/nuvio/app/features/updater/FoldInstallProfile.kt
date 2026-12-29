// SPDX-License-Identifier: GPL-3.0-only
package com.nuvio.app.features.updater

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.AssetManager
import android.util.Log
import androidx.profileinstaller.DeviceProfileWriter
import androidx.profileinstaller.ProfileInstaller
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * The list of code that Android compiles while it installs an update. Without it an update runs uncompiled, and so
 * slower, until the phone has once been idle on its charger. A store sends this file along; here the app makes it from the
 * profile inside the APK, which first has to be put into the form this version of Android reads.
 */
@SuppressLint("RestrictedApi")
internal object FoldInstallProfile {
    private const val TAG = "FoldInstallProfile"

    /** What the APK and its profile are called in the install session. Android pairs them by name. */
    const val APK = "base.apk"
    const val NAME = "base.dm"

    /** Null when there is none to be had: the update is then installed without. */
    fun of(context: Context, apk: File): File? {
        val packed = File(apk.parentFile, NAME)
        packed.delete()
        return try {
            val profile = transcode(assetsOf(context, apk), File(apk.parentFile, "primary.prof")) ?: return null
            ZipOutputStream(packed.outputStream()).use { zip ->
                zip.putNextEntry(ZipEntry("primary.prof"))
                zip.write(profile)
                zip.closeEntry()
            }
            packed
        } catch (error: Throwable) {
            // Not even a class that is missing from the library may hold the update back.
            Log.w(TAG, "No profile for this update", error)
            packed.delete()
            null
        }
    }

    internal fun transcode(assets: AssetManager, target: File): ByteArray? {
        target.delete()
        return try {
            val writer = DeviceProfileWriter(
                assets, Runnable::run, silent, APK, "dexopt/baseline.prof", "dexopt/baseline.profm", target,
            )
            val written = writer.deviceAllowsProfileInstallerAotWrites() && writer.read().transcodeIfNeeded().write()
            if (written) target.readBytes() else null
        } finally {
            target.delete()
        }
    }

    private fun assetsOf(context: Context, apk: File): AssetManager {
        val packages = context.packageManager
        val app = requireNotNull(packages.getPackageArchiveInfo(apk.path, 0)?.applicationInfo) { "Invalid APK." }
        app.sourceDir = apk.path
        app.publicSourceDir = apk.path
        return packages.getResourcesForApplication(app).assets
    }

    private val silent = object : ProfileInstaller.DiagnosticsCallback {
        override fun onDiagnosticReceived(code: Int, data: Any?) = Unit
        override fun onResultReceived(code: Int, data: Any?) = Unit
    }
}
