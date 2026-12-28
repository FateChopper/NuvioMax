# Build NUVIO MAX for Android phones

You need JDK 21 and the Android SDK (platform 37.1, build-tools 36.0.0).

```bash
cd phone
echo "sdk.dir=/path/to/android-sdk" > local.properties
export NUVIO_SUPABASE_URL=https://api.nuvio.tv NUVIO_SUPABASE_FALLBACK_URL=""
export NUVIO_SUPABASE_ANON_KEY=...   # the public key in android/nuvio-public.properties of the Nuvio Fold repository
./gradlew :androidApp:assembleFullRelease -Pnuvio.android.distribution=full
```

The result is unsigned. Align it with `zipalign -P 16 4` and sign it with your own key using `apksigner`. The app only installs updates signed with the NUVIO MAX key, so a copy you sign yourself will not update itself.

Tests: `./gradlew :composeApp:testAndroidHostTest -Pnuvio.android.distribution=full`

The version is in `iosApp/Configuration/Version.xcconfig`.

## Check stability on phones and foldables

Run from `phone/` after setting up the SDK. These host tests require no signing credentials.

| Command | Coverage |
| --- | --- |
| `bash tools/check-stability.sh` | Library navigation, local downloads, missing or damaged data, theme changes, narrow panes and memory pressure |
| `bash tools/check-stability.sh expanded` | The focused checks plus all Library, download and theme store test classes and the first theme picker |
| `bash tools/check-stability.sh matrix` | Parameterized theme and posture tests, first theme picker and Library hinge tests. Allow extra time for rendering. |
| `bash tools/check-stability.sh all` | The complete Android host test task |

Open the HTML report in `composeApp/build/reports/tests/testAndroidHostTest/`. For a device check, start a transfer, switch themes, fold and unfold while scrolling Library, then play a completed movie and a grouped episode offline. Verify Back returns to the same source. Check that choosing a second source preserves the existing playable file.

## Check a signed APK before sending it to a phone

Run the check from `phone/` with `ANDROID_HOME` set or SDK Build Tools 36.0.0 on `PATH`.

```bash
bash tools/check-phone-apk.sh preview /path/to/signed-preview.apk
bash tools/check-phone-apk.sh release /path/to/signed-release.apk
```

Choose the mode matching the package. A preview uses `com.nuviomax.mobile.debug` and keeps its own data. A release uses `com.nuviomax.mobile`. Verify the intended signing certificate separately before distributing an update.

For local debug builds use `./gradlew :androidApp:assembleFullDebug -Pnuvio.android.distribution=full` without IDE flags. Passing `-Pandroid.injected.build.abi` can mark the APK as `testOnly`, which blocks tap-to-install. Check the final signed file even if the build passed. For a device smoke test, open that file from Downloads on an ARM64 Android phone. A test install with `adb install -t` misses this failure.
