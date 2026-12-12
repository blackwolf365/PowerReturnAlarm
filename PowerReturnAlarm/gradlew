#!/usr/bin/env sh
set -eu

GRADLE_VERSION=8.13
GRADLE_USER_HOME="${GRADLE_USER_HOME:-$HOME/.gradle}"
GRADLE_CACHE="$GRADLE_USER_HOME/powerreturnalarm"
GRADLE_HOME="$GRADLE_CACHE/gradle-$GRADLE_VERSION"

if [ ! -x "$GRADLE_HOME/bin/gradle" ]; then
    mkdir -p "$GRADLE_CACHE"
    ZIP="${TMPDIR:-/tmp}/gradle-$GRADLE_VERSION-bin.zip"
    echo "Downloading Gradle $GRADLE_VERSION from services.gradle.org ..."
    if command -v curl >/dev/null 2>&1; then
        curl -fL "https://services.gradle.org/distributions/gradle-$GRADLE_VERSION-bin.zip" -o "$ZIP"
    else
        wget "https://services.gradle.org/distributions/gradle-$GRADLE_VERSION-bin.zip" -O "$ZIP"
    fi
    unzip -q -o "$ZIP" -d "$GRADLE_CACHE"
    rm -f "$ZIP"
fi

exec "$GRADLE_HOME/bin/gradle" "$@"
