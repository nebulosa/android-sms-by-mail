#!/bin/sh
# Proves the release APK on an Android 15 emulator. Needs root and /dev/kvm, in the build image,
# after test.sh and release.sh, and with builds of a lower and a higher VERSION_CODE as
# build/earlier.apk and build/next.apk;
# everything it leaves goes to out/. The network must have IPv6: the emulator looks for its modem,
# and so its SIM, at ::1, and finds no such address in a container without it. From the app folder:
#   docker network create --ipv6 ip6
#   docker run --rm --device /dev/kvm --network ip6 -v "$PWD":/app -w /app \
#     ghcr.io/cirruslabs/android-sdk:36 sh e2e/run.sh e2e delivery
# The other parts are "e2e chats", which is RCS, "e2e screens", "e2e update", "e2e restart" and
# "e2e blocked", a phone that does not let the app start. "fit" looks for what the system's bars or
# the keyboard cover, and for a password manager that is asked. "captures es" and "captures en"
# take a picture of every screen, "readme" the ones of the README and docs/setup.md.
set -eu
IMAGE='system-images;android-35;google_apis;x86_64'
mkdir -p out
install() { # what to call it, command
  sh -c "$2" > "out/$1.log" 2>&1 || { tail -20 "out/$1.log"; exit 1; }
}
[ -d "$ANDROID_HOME/system-images/android-35/google_apis" ] && [ -d "$ANDROID_HOME/emulator" ] \
  || install sdk "yes | sdkmanager --install emulator '$IMAGE'"
install apt 'apt-get update && apt-get install -y libpulse0 libnss3 libxcomposite1 libxcursor1 \
  libxi6 libxtst6 libxdamage1 libxkbfile1 libasound2t64 libx11-xcb1 libdrm2 libgbm1 libxrandr2'
BT=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)
JAR=$ANDROID_HOME/platforms/android-36/android.jar
mkdir -p build/e2e
"$BT/d8" --min-api 34 --lib "$JAR" --output build/e2e $(find build/test/classes -name '*.class')
C=build/test/certs
openssl req -x509 -newkey rsa:2048 -nodes -days 30 -subj /CN=e2e-ca -keyout build/e2e/ca.key \
  -out build/e2e/ca.pem 2>/dev/null
openssl req -newkey rsa:2048 -nodes -subj /CN=10.0.2.2 -keyout build/e2e/server.key \
  -out build/e2e/server.csr 2>/dev/null
printf 'subjectAltName=IP:10.0.2.2\nbasicConstraints=CA:FALSE\n' > build/e2e/ext
openssl x509 -req -in build/e2e/server.csr -CA build/e2e/ca.pem -CAkey build/e2e/ca.key \
  -CAcreateserial -days 30 -extfile build/e2e/ext -out build/e2e/server.pem 2>/dev/null
echo no | avdmanager create avd -n e2e -k "$IMAGE" -d medium_phone --force >/dev/null
printf 'hw.lcd.width=720\nhw.lcd.height=1640\nhw.lcd.density=280\nhw.ramSize=3072\n' \
  >> "$HOME/.android/avd/e2e.avd/config.ini"
"$ANDROID_HOME/emulator/emulator" -avd e2e -no-window -no-audio -no-boot-anim -no-snapshot \
  -gpu swiftshader_indirect -accel on > out/emulator.log 2>&1 &
javac -source 17 -target 17 -Xlint:-options -classpath "$JAR" -d build/e2e/sim e2e/AddSim.java \
  e2e/SetClip.java e2e/FakeSms.java
mkdir -p build/e2e/simdex
"$BT/d8" --min-api 34 --lib "$JAR" --output build/e2e/simdex build/e2e/sim/*.class
script=$1; shift
[ "$script" != readme ] || install webp "apt-get install -y webp"
javac -source 17 -target 17 -Xlint:-options -classpath "$JAR" -d build/e2e/saver e2e/saver/*.java
mkdir -p build/e2e/saverdex
"$BT/d8" --min-api 34 --lib "$JAR" --output build/e2e/saverdex \
  $(find build/e2e/saver -name '*.class')
keytool -genkeypair -keystore build/e2e/debug.p12 -storepass changeit -alias d -keyalg RSA \
  -dname CN=e2e 2>/dev/null
for p in e2e.saver e2e.form com.mediatek.duraspeed; do
  f=build/e2e/${p##*.}.apk
  "$BT/aapt2" link --manifest e2e/saver/AndroidManifest.xml -I "$JAR" \
    --rename-manifest-package "$p" -o "$f"
  (cd build/e2e/saverdex && "$BT/aapt" add ../../../$f classes.dex > /dev/null)
  "$BT/apksigner" sign --ks build/e2e/debug.p12 --ks-pass pass:changeit "$f"
done
exec python3 "e2e/$script.py" "$@"
