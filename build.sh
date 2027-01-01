#!/bin/sh
# Gradle なしのビルド。結果は out/punctja.apk
set -eu
cd "$(dirname "$0")"
export JAVA_HOME="$HOME/Android/jdk"; export PATH="$JAVA_HOME/bin:$PATH"
BT="$HOME/Android/Sdk/build-tools/34.0.0"; AJ="$HOME/Android/Sdk/platforms/android-34/android.jar"
rm -rf out/apk; mkdir -p out/apk/classes out/apk/gen out/apk/aar
unzip -q lib/ort-android.aar -d out/apk/aar
"$BT/aapt2" compile --dir res -o out/apk/res.zip
"$BT/aapt2" link -o out/apk/base.apk -I "$AJ" --manifest AndroidManifest.xml -0 onnx -0 spm -0 tsv -A assets --java out/apk/gen out/apk/res.zip
javac -encoding utf-8 --release 11 -d out/apk/classes -cp "$AJ:out/apk/aar/classes.jar" src/jp/local/punctja/*.java out/apk/gen/jp/local/punctja/R.java
"$BT/d8" --release --min-api 31 --lib "$AJ" --output out/apk $(find out/apk/classes -name '*.class') out/apk/aar/classes.jar
mkdir -p out/apk/lib/arm64-v8a; cp out/apk/aar/jni/arm64-v8a/*.so out/apk/lib/arm64-v8a/
(cd out/apk && zip -q base.apk classes.dex lib/arm64-v8a/*.so)
"$BT/zipalign" -f -p 4 out/apk/base.apk out/apk/aligned.apk
[ -f sign.keystore ] || keytool -genkeypair -keystore sign.keystore -storepass punctja -keypass punctja -alias k -keyalg RSA -validity 36500 -dname CN=punctja >/dev/null 2>&1
"$BT/apksigner" sign --ks sign.keystore --ks-pass pass:punctja --out out/punctja.apk out/apk/aligned.apk
ls -lh out/punctja.apk
