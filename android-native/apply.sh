#!/usr/bin/env bash
# À lancer depuis la racine du dépôt, après `npx cap add android`.
set -euo pipefail
dest=android/app/src/main/java/com/shineplayer/app
mkdir -p "$dest"
cp android-native/ShinePlayerPlugin.java android-native/PlayerActivity.java android-native/MainActivity.java "$dest/"
python3 android-native/patch.py
