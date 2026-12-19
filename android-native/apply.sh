#!/usr/bin/env bash
# À lancer depuis la racine du dépôt, après `npx cap add android`.
set -euo pipefail
dest=android/app/src/main/java/com/shineplayer/app
mkdir -p "$dest"
cp android-native/ShinePlayerPlugin.java android-native/PlayerActivity.java android-native/MainActivity.java "$dest/"
mkdir -p android/app/src/main/res/drawable-xhdpi
cp android-native/tv_banner.png android/app/src/main/res/drawable-xhdpi/tv_banner.png
python3 android-native/patch.py
