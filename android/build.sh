#!/bin/bash
# APK 만들기. 서명 키(anbon.keystore)가 바뀌면 업데이트 설치가 안 되니 잘 보관할 것.
set -e
cd "$(dirname "$0")"; J=/usr/lib/android-sdk/platforms/android-23/android.jar; rm -rf out; mkdir -p out/gen out/cls out/assets
cp ../web/index.html ../web/icon-192.png out/assets/
aapt package -f -m -J out/gen -M AndroidManifest.xml -S res -A out/assets -I $J -0 arsc -F out/a.apk
javac -nowarn -source 8 -target 8 -bootclasspath $J -encoding UTF-8 -d out/cls $(find src out/gen -name '*.java') 2>&1 | grep -vE "Picked up|warning|^Note" || true
[ -f out/cls/io/github/saddo/anbon/MainActivity.class ]
dalvik-exchange --dex --min-sdk-version=26 --output=out/classes.dex out/cls 2>&1 | grep -v "Picked up" || true
(cd out && aapt add a.apk classes.dex >/dev/null)
zipalign -f 4 out/a.apk out/b.apk
# 서명: 비밀번호는 환경 변수 ANBON_KS_PASS 또는 keystore.pass 파일(공개 금지)에서 읽는다. 키가 없으면 서명 없는 APK 까지만 만든다.
if [ ! -f anbon.keystore ]; then mv out/b.apk out/anbon-unsigned.apk; echo "서명 키가 없어 서명하지 않았습니다: out/anbon-unsigned.apk"; exit 0; fi
[ -n "$ANBON_KS_PASS" ] || ANBON_KS_PASS="$(cat keystore.pass)"; export ANBON_KS_PASS
apksigner sign --ks anbon.keystore --ks-pass env:ANBON_KS_PASS --min-sdk-version 26 --out out/anbon-alert.apk out/b.apk 2>&1 | grep -v "Picked up" || true
apksigner verify -v --min-sdk-version 26 out/anbon-alert.apk 2>/dev/null | head -4; ls -l out/anbon-alert.apk
