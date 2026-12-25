#!/usr/bin/env bash
# Run after cargo build --locked in native/ and the full Gradle debug build.
set -euo pipefail
cd "$(dirname "$0")/.."
cache="${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1"
stdlib=$(find "$cache/org.jetbrains.kotlin/kotlin-stdlib/2.0.21" -name kotlin-stdlib-2.0.21.jar -print -quit)
sample="app/build/speech/debug/whisper.cpp-1.7.6/samples/jfk.wav"
ffmpeg -v error -i "$sample" -ac 1 -ar 48000 -f s16le - |
    java -cp "app/build/tmp/kotlin-classes/debug:$stdlib" -Djava.library.path=native/target/debug tools/CheckSpeech.java
