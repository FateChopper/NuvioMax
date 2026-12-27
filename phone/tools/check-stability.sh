#!/usr/bin/env bash
# Usage: bash tools/check-stability.sh [focused|expanded|matrix|all]
set -euo pipefail
cd "$(dirname "$0")/.."
if [[ ! -f local.properties ]]; then
    echo 'Set sdk.dir in phone/local.properties per BUILD-MAX.md first.' >&2
    exit 2
fi
patterns=(
    LibraryDownloadsTest LibraryChipRowTest LibraryDisplaySettingsTest LibraryListManagementControllerTest
    LibraryProviderOrdersTest RootTabHostTest DuplicateSafeLazyKeysTest
    SkinTouchTest SkinWallpaperTest SkinTileGroupsTest FoldGlassEffectsAgreementTest
    DownloadQueueTest DownloadRestoreTest DownloadReplacementTest DownloadSubtitlesTest
    DownloadedEntriesTest AndroidDownloadLifecycleTest
    ArtworkCacheTest BoundedResponseBytesTest NotificationArtworkTest SongVideoStateTest
)
case ${1:-focused} in
    focused) ;;
    expanded)
        patterns+=('features.library.*' 'features.downloads.*' 'features.themestore.*' FirstThemeTest)
        ;;
    matrix) patterns=(FirstThemeTest SkinMatrixTest SkinPagesTest LibraryHingeTest) ;;
    all) patterns=() ;;
    *) echo 'Select focused, expanded, matrix or all' >&2; exit 2 ;;
esac
filters=()
for pattern in "${patterns[@]}"; do filters+=(--tests "*$pattern*"); done
bash ./gradlew :composeApp:testAndroidHostTest -Pnuvio.android.distribution=full "${filters[@]}"
