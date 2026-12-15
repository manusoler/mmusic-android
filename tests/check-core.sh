#!/bin/sh
set -eu

project_dir=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
sources="$project_dir/app/src/main/java/es/mmusic/android"
tests="$project_dir/tests/host"
classes=$(mktemp -d)
trap 'rm -rf "$classes"' EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

java=java
javac=javac
if [ -n "${JAVA_HOME:-}" ]; then
    java="$JAVA_HOME/bin/java"
    javac="$JAVA_HOME/bin/javac"
fi

"$javac" --release 17 -encoding UTF-8 -Xlint:all -d "$classes" \
    "$sources/RequestCancellation.java" \
    "$sources/Navidrome.java" \
    "$sources/AlbumPreviewStore.java" \
    "$sources/AlbumDiscs.java" \
    "$sources/ArtworkDownload.java" \
    "$sources/ArtworkDiskCache.java" \
    "$sources/CatalogItems.java" \
    "$sources/FavoriteItems.java" \
    "$sources/LibraryPreviewStore.java" \
    "$sources/ArtistIndex.java" \
    "$sources/ListeningHistory.java" \
    "$sources/QueueOrder.java" \
    "$sources/SleepTimer.java" \
    "$sources/SongLyrics.java" \
    "$sources/StreamRetry.java" \
    "$sources/QueueStore.java" \
    "$sources/QueueWrites.java" \
    "$sources/TrackFilter.java" \
    "$sources/LibraryIds.java" \
    "$tests"/*.java

# The HTTP suites install JVM-global URL handlers, so use a separate process for each suite.
for suite in AlbumPreview Api Artwork ArtworkDisk Cancellation Catalog FavoritePreview LibraryIds ListeningHistory Queue QueueOrder SleepTimer StreamRetry TrackFilter; do
    "$java" -cp "$classes" "es.mmusic.android.MMusic${suite}Smoke"
done
