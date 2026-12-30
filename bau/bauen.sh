#!/bin/bash
# SPDX-FileCopyrightText: 2026 communing
# SPDX-License-Identifier: AGPL-3.0-or-later
# Baut und unterschreibt die App in einem Container:  bau/bauen.sh <schluessel.jks> <datei mit dem passwort>   → ausgabe/VoiceDesk-<nr>.apk
set -euo pipefail
cd "$(dirname "$0")/.."; KEY=$(realpath "$1"); PASS=$(realpath "$2"); N=$(grep -oP 'versionCode = \K[0-9]+' app/build.gradle.kts); mkdir -p ausgabe
docker build -q -t voicedesk-android-bau - < bau/Dockerfile >/dev/null
docker run --rm --cpus "${CPUS:-2}" --memory 3g -v "$PWD:/app" -v "${CACHE:-voicedesk-android-cache}:/cache" -v "$KEY:/k/key.jks:ro" -v "$PASS:/k/key.pass:ro" voicedesk-android-bau bash -euo pipefail -c "
  gradle --no-daemon --console=plain -Dorg.gradle.workers.max=2 -Pkotlin.compiler.execution.strategy=in-process -Dorg.gradle.jvmargs='-Xmx1800m -XX:MaxMetaspaceSize=700m' :app:assembleRelease
  python3 -I bau/klein.py app/build/outputs/apk/release/app-release-unsigned.apk app/build/klein.apk
  B=\$ANDROID_HOME/build-tools/36.0.0; \$B/zipalign -f -P 16 4 app/build/klein.apk /tmp/a.apk
  \$B/apksigner sign --ks /k/key.jks --ks-pass file:/k/key.pass --out ausgabe/VoiceDesk-$N.apk /tmp/a.apk
  \$B/apksigner verify --print-certs ausgabe/VoiceDesk-$N.apk | head -2
  \$B/aapt2 dump badging ausgabe/VoiceDesk-$N.apk | grep -E 'package:|native-code|targetSdk'; \$B/aapt2 dump permissions ausgabe/VoiceDesk-$N.apk"
rm -f ausgabe/*.idsig; ls -la ausgabe
