#!/bin/sh
# Signs what build.sh left, as build/sms-by-mail.apk. release.sh runs it inside an Android SDK
# image, with the keystore at /key/keystore and at /key/passwords a file with the lines
# storePassword= and keyPassword=.
set -eu
KEYSTORE=/key/keystore
# From the file to the environment of this shell: never an argument, which any process can see.
STORE_PASSWORD=$(sed -n 's/^storePassword=//p' /key/passwords)
KEY_PASSWORD=$(sed -n 's/^keyPassword=//p' /key/passwords)
export STORE_PASSWORD KEY_PASSWORD
[ -n "$STORE_PASSWORD" ] && [ -n "$KEY_PASSWORD" ] && [ -n "$KEY_ALIAS" ] \
  || { echo "build: the signing settings are incomplete" >&2; exit 1; }
BT=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)
O=build/apk
# Android 14 does not look at a v1 signature, and that one would carry the name of the key.
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-key-alias "$KEY_ALIAS" --ks-pass env:STORE_PASSWORD \
  --key-pass env:KEY_PASSWORD \
  --v1-signing-enabled false \
  --out build/sms-by-mail.apk $O/aligned.apk
chmod 644 build/sms-by-mail.apk

# It must carry the certificate of the keystore, and no other.
want=$(keytool -exportcert -keystore "$KEYSTORE" -storepass:env STORE_PASSWORD \
  -alias "$KEY_ALIAS" | sha256sum | cut -d' ' -f1)
"$BT/apksigner" verify --print-certs build/sms-by-mail.apk > $O/certs
grep 'certificate SHA-' $O/certs
got=$(sed -n 's/.*certificate SHA-256 digest: //p' $O/certs)
[ "$got" = "$want" ] || { echo "build: the APK has another certificate" >&2; exit 1; }
"$BT/aapt2" dump badging build/sms-by-mail.apk \
  | grep -E "^(package|minSdk|targetSdk|launchable-activity|uses-permission|locales)"
ls -l build/sms-by-mail.apk
