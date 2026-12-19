#!/usr/bin/env bash
# À lancer depuis la racine du dépôt, après `npx cap add android`.
set -euo pipefail
dest=android/app/src/main/java/com/shineplayer/app
mkdir -p "$dest"
cp android-native/ShinePlayerPlugin.java android-native/PlayerActivity.java android-native/MainActivity.java "$dest/"
mkdir -p android/app/src/main/res/drawable-xhdpi
cp android-native/tv_banner.png android/app/src/main/res/drawable-xhdpi/tv_banner.png
# Logo SHINE PLAYER : remplace l'icône Capacitor par défaut (icône classique, ronde et adaptative).
res=android/app/src/main/res
for d in android-native/icons/mipmap-*; do
  name=$(basename "$d")
  mkdir -p "$res/$name"
  cp "$d"/*.png "$res/$name/"
done
mkdir -p "$res/values"
cat > "$res/values/ic_launcher_background.xml" <<'XML'
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <color name="ic_launcher_background">#0A2358</color>
</resources>
XML
python3 android-native/patch.py
