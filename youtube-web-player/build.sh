#!/usr/bin/env bash
# Adds the web player to a YouTube APK that has already been patched with ReVanced (default
# patches). The result is renamed (YTWEB_PACKAGE, default app.ytweb.android.youtubeweb; same length
# as the input's package name) and labelled (YTWEB_LABEL, default "YouTube Web"), so it installs
# next to ReVanced YouTube. YouTube's own player starts off: no spoofing, no video loading.
#
#   ANDROID_BUILD_TOOLS=.../build-tools/36.0.0 ANDROID_JAR=.../platforms/android-36/android.jar \
#   APKTOOL_JAR=.../apktool.jar ./build.sh revanced-youtube.apk youtube-web-player.apk
#
# The APK is signed with ytweb.jks next to this script (made on first use, ignored by git). Keep
# it: Android only installs an update signed with the same key.
set -euo pipefail

HERE=$(cd "$(dirname "$0")" && pwd)
REPO=$(cd "$HERE/.." && pwd)
IN=$(realpath "$1")
OUT=$(realpath -m "$2")
: "${ANDROID_BUILD_TOOLS:?set ANDROID_BUILD_TOOLS to an Android build-tools directory}"
: "${ANDROID_JAR:?set ANDROID_JAR to a platform android.jar}"
: "${APKTOOL_JAR:?set APKTOOL_JAR to apktool.jar}"
KEYSTORE=${YTWEB_KEYSTORE:-$HERE/ytweb.jks}
KEYPASS=${YTWEB_KEYSTORE_PASSWORD:-ytwebplayer}

WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT

echo "== Compiling the web player"
mkdir -p "$WORK/classes" "$WORK/dex"
javac -nowarn -Xlint:-options -source 8 -target 8 -bootclasspath "$ANDROID_JAR:$ANDROID_BUILD_TOOLS/core-lambda-stubs.jar" \
  -d "$WORK/classes" $(find "$HERE/src" -name '*.java')
"$ANDROID_BUILD_TOOLS/d8" --release --min-api 28 --lib "$ANDROID_JAR" --output "$WORK/dex" \
  $(find "$WORK/classes" -name '*.class')

echo "== Page script"
# YTDead's ad removal, then the web player's own script; each in its own scope, run once.
TWEAKS="$REPO/app/src/main/assets/extensions/tweaks"
mkdir -p "$WORK/add/assets/ytweb"
{
  echo 'if (!window.__ytweb) { window.__ytweb = true;'
  for f in "$TWEAKS/ads-page.js" "$TWEAKS/ads-player.js" "$HERE/js/ytweb.js"; do
    echo "try { (function () {"
    cat "$f"
    echo "})(); } catch (e) { console.log('ytweb: ' + e); }"
  done
  echo '}'
} > "$WORK/add/assets/ytweb/inject.js"

echo "== Hooking YouTube's Application.onCreate"
java -jar "$APKTOOL_JAR" d -q -r --no-assets -f -o "$WORK/dec" "$IN"
APP=$("$ANDROID_BUILD_TOOLS/aapt2" dump xmltree --file AndroidManifest.xml "$IN" \
  | awk '/E: application/{a=1} a && /A: http:\/\/schemas.android.com\/apk\/res\/android:name\(/{print; exit}' \
  | sed -E 's/.*="([^"]+)".*/\1/')
echo "application class: $APP"
cls=$(echo "$APP" | tr . /)
target=""
while [ -n "$cls" ] && [ "$cls" != "android/app/Application" ]; do
  file=$(grep -rl --include='*.smali' -m1 "^\.class.* L$cls;\$" "$WORK"/dec/smali* | head -1)
  [ -n "$file" ] || { echo "class $cls not found" >&2; exit 1; }
  if grep -qE '^\.method (public |protected )?(final )?onCreate\(\)V' "$file"; then
    target=$file
    break
  fi
  cls=$(sed -n 's/^\.super L\(.*\);$/\1/p' "$file")
done
[ -n "$target" ] || { echo "no onCreate() found" >&2; exit 1; }
echo "hooking $target"
if ! grep -q 'Lapp/ytweb/WebPlayer;' "$target"; then
  awk '
    /^\.method (public |protected )?(final )?onCreate\(\)V/ { inm = 1 }
    { print }
    inm && /^[[:space:]]*\.(locals|registers) / {
      print "    invoke-static {p0}, Lapp/ytweb/WebPlayer;->init(Landroid/app/Application;)V"
      inm = 0
    }
  ' "$target" > "$target.new"
  mv "$target.new" "$target"
fi
changed=("$target")

echo "== Turning ReVanced's Spoof video streams off by default"
# Its setting is read once into SPOOF_STREAMING_DATA; pass it through WebPlayer.spoofVideoStreams.
spoof=$(find "$WORK"/dec/smali* -path '*/app/revanced/extension/shared/spoof/SpoofVideoStreamsPatch.smali' | head -1)
if [ -z "$spoof" ]; then
  echo "not in this APK (patched without Spoof video streams)"
elif grep -q 'Lapp/ytweb/WebPlayer;->spoofVideoStreams' "$spoof"; then
  echo "already hooked"
else
  awk '
    /^[[:space:]]*sput-boolean [vp][0-9]+, Lapp\/revanced\/extension\/shared\/spoof\/SpoofVideoStreamsPatch;->SPOOF_STREAMING_DATA:Z/ {
      reg = $2; sub(/,$/, "", reg)
      print "    invoke-static {" reg "}, Lapp/ytweb/WebPlayer;->spoofVideoStreams(Z)Z"
      print "    move-result " reg
      done++
    }
    { print }
    END { if (done != 1) { print "SPOOF_STREAMING_DATA assignment not found" > "/dev/stderr"; exit 1 } }
  ' "$spoof" > "$spoof.new"
  mv "$spoof.new" "$spoof"
  changed+=("$spoof")
fi

echo "== Keeping YouTube's own player from loading videos while it is off"
# ReVanced's spoofing hooks ExoPlayer's DataSpec constructor (removeVideoPlaybackPostBody); right
# after it, the request's URI goes through WebPlayer.nativeMediaUri.
dataspec=$(grep -rl --include='*.smali' 'SpoofVideoStreamsPatch;->removeVideoPlaybackPostBody' "$WORK"/dec/smali* \
  | grep -v '/app/revanced/' | head -1 || true)
if [ -z "$dataspec" ]; then
  echo "not in this APK (patched without Spoof video streams): YouTube's player isn't blocked"
elif grep -q 'Lapp/ytweb/WebPlayer;->nativeMediaUri' "$dataspec"; then
  echo "already hooked"
else
  awk '
    match($0, /iget-object [vp][0-9]+, [vp][0-9]+, L[^;]+;->[A-Za-z0-9_$]+:Landroid\/net\/Uri;/) {
      split($0, w, /[ ,]+/)
      for (i = 1; i <= length(w); i++) if (w[i] == "iget-object") { reg = w[i+1]; obj = w[i+2]; fld = w[i+3] }
    }
    /SpoofVideoStreamsPatch;->removeVideoPlaybackPostBody/ { armed = 1 }
    { print }
    armed && /^[[:space:]]*iput-object / {
      print "    iget-object " reg ", " obj ", " fld
      print "    invoke-static {" reg "}, Lapp/ytweb/WebPlayer;->nativeMediaUri(Landroid/net/Uri;)Landroid/net/Uri;"
      print "    move-result-object " reg
      print "    iput-object " reg ", " obj ", " fld
      armed = 0; done++
    }
    END { if (done != 1) { print "DataSpec hook point not found" > "/dev/stderr"; exit 1 } }
  ' "$dataspec" > "$dataspec.new"
  mv "$dataspec.new" "$dataspec"
  echo "hooked $(basename "$dataspec")"
  changed+=("$dataspec")
fi

echo "== Package name and label (so it installs next to ReVanced YouTube)"
OLD=$("$ANDROID_BUILD_TOOLS/aapt2" dump packagename "$IN")
NEW=${YTWEB_PACKAGE:-app.ytweb.android.youtubeweb}
LABEL=${YTWEB_LABEL:-YouTube Web}
mkdir -p "$WORK/res"
unzip -q "$IN" AndroidManifest.xml resources.arsc 'res/*.xml' -d "$WORK/res"
resfiles=(AndroidManifest.xml)
if [ "$OLD" != "$NEW" ]; then
  [ ${#OLD} -eq ${#NEW} ] || { echo "YTWEB_PACKAGE must have ${#OLD} characters, like $OLD" >&2; exit 1; }
  echo "$OLD -> $NEW"
  while IFS= read -r f; do
    sed -i "s/${OLD//./\\.}/$NEW/g" "$f"
    changed+=("$f")
  done < <(grep -rlF --include='*.smali' "$OLD" "$WORK"/dec/smali* || true)
  while IFS= read -r f; do
    [ "$f" = AndroidManifest.xml ] || resfiles+=("$f")
  done < <(cd "$WORK/res" && find . -type f | sed 's|^\./||' \
    | xargs python3 -I "$HERE/tools/apkfix.py" rename "$OLD" "$NEW" | sed -n 's/^  \(.*\): [0-9]*$/\1/p')
fi
python3 -I "$HERE/tools/apkfix.py" label "$WORK/res/AndroidManifest.xml" "$LABEL"

dexnames=()
for f in "${changed[@]}"; do
  smalidir=$(echo "${f#"$WORK/dec/"}" | cut -d/ -f1)
  if [ "$smalidir" = smali ]; then d=classes.dex; else d=${smalidir#smali_}.dex; fi
  [[ " ${dexnames[*]} " == *" $d "* ]] || dexnames+=("$d")
done
echo "rebuilding ${dexnames[*]}"
java -jar "$APKTOOL_JAR" b -q -o "$WORK/rebuilt.apk" "$WORK/dec"
unzip -q -o "$WORK/rebuilt.apk" "${dexnames[@]}" -d "$WORK/add"

echo "== Assembling"
last=$(unzip -Z1 "$IN" | sed -n 's/^classes\([0-9]*\)\.dex$/\1/p' | sort -n | tail -1)
next=$(( ${last:-1} + 1 ))
cp "$WORK/dex/classes.dex" "$WORK/add/classes$next.dex"
cp "$IN" "$WORK/out.apk"
zip -q -d "$WORK/out.apk" 'stamp-cert-sha256' 'META-INF/*.SF' 'META-INF/*.RSA' 'META-INF/*.EC' \
  'META-INF/*.DSA' 'META-INF/MANIFEST.MF' 2>/dev/null || true
(cd "$WORK/add" && zip -q -X -9 -r "$WORK/out.apk" "${dexnames[@]}" "classes$next.dex" assets)
# resources.arsc must stay uncompressed (Android 11+ refuses to install the APK otherwise).
others=()
for f in "${resfiles[@]}"; do [ "$f" = resources.arsc ] || others+=("$f"); done
(cd "$WORK/res" && zip -q -X -9 "$WORK/out.apk" "${others[@]}")
if [[ " ${resfiles[*]} " == *" resources.arsc "* ]]; then
  (cd "$WORK/res" && zip -q -X -0 "$WORK/out.apk" resources.arsc)
fi
"$ANDROID_BUILD_TOOLS/zipalign" -P 16 -f 4 "$WORK/out.apk" "$WORK/aligned.apk"

if [ ! -f "$KEYSTORE" ]; then
  echo "== Making signing key $KEYSTORE"
  keytool -genkeypair -keystore "$KEYSTORE" -storepass "$KEYPASS" -keypass "$KEYPASS" \
    -alias ytweb -keyalg RSA -keysize 4096 -validity 36500 -dname "CN=YouTube web player" >/dev/null
fi
"$ANDROID_BUILD_TOOLS/apksigner" sign --ks "$KEYSTORE" --ks-pass "pass:$KEYPASS" \
  --ks-key-alias ytweb --out "$OUT" "$WORK/aligned.apk"
rm -f "$OUT.idsig"
"$ANDROID_BUILD_TOOLS/apksigner" verify "$OUT"
echo "== Done: $OUT"
