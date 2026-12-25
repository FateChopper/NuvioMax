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
