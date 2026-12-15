"""Applique le lecteur natif au projet Android généré par `npx cap add android`."""
import re, sys, pathlib

app = pathlib.Path("android/app")
manifest = app / "src/main/AndroidManifest.xml"
gradle = app / "build.gradle"

m = manifest.read_text(encoding="utf-8")
if "usesCleartextTraffic" not in m:
    m = m.replace("<application", '<application android:usesCleartextTraffic="true"', 1)
if "PlayerActivity" not in m:
    activity = ('    <activity android:name=".PlayerActivity" android:exported="false"'
                ' android:theme="@style/AppTheme.NoActionBar"'
                ' android:screenOrientation="sensorLandscape"'
                ' android:configChanges="orientation|screenSize|keyboardHidden|smallestScreenSize|screenLayout|uiMode" />\n')
    m = m.replace("</application>", activity + "    </application>", 1)
assert "PlayerActivity" in m and "usesCleartextTraffic" in m, "manifeste non modifié"
manifest.write_text(m, encoding="utf-8")

g = gradle.read_text(encoding="utf-8")
if "androidx.media3" not in g:
    deps = ('dependencies {\n'
            '    implementation "androidx.media3:media3-exoplayer:1.5.1"\n'
            '    implementation "androidx.media3:media3-exoplayer-hls:1.5.1"\n'
            '    implementation "androidx.media3:media3-ui:1.5.1"\n')
    g, n = re.subn(r"^dependencies \{\n", deps, g, count=1, flags=re.M)
    assert n == 1, "bloc dependencies introuvable"
gradle.write_text(g, encoding="utf-8")
print("Lecteur natif appliqué.")
