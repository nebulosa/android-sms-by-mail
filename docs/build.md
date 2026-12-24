# Build and test

It is built with the SDK's own tools, in Docker, without Gradle.

## Your key

Once, make a key of your own to sign with, and `signing.conf`, which says where it is. Neither belongs in
the repo.

```sh
mkdir -p -m 700 ~/.config/android-sms-by-mail && cd ~/.config/android-sms-by-mail && umask 077
keytool -genkeypair -keystore release.keystore -alias release -keyalg RSA -keysize 3072 \
  -validity 10000 -dname CN=sms-by-mail       # asks for a password
"${EDITOR:-vi}" passwords                      # two lines: storePassword=... and keyPassword=...
printf 'keystore=%s\nalias=release\npasswords=%s\n' "$PWD/release.keystore" "$PWD/passwords" \
  > signing.conf
```

**Back the key up.** Without it the app on a phone cannot be updated, only uninstalled.

## Build

```sh
app/release.sh
```

It leaves `app/build/sms-by-mail.apk`. The version people see is the commit it was built from, with
`-dirty` if a file was changed since. Android's own version code is written in `app/build.sh`: never lower
than the one before, or it does not install over that one.

## Test

No phone needed. This covers routing, the queue, the retries and SMTP:

```sh
cd app
docker run --rm --network none --cpus 2 -v "$PWD":/app -w /app \
  ghcr.io/cirruslabs/android-sdk:36 sh test.sh
```

`app/e2e/run.sh` drives the release APK on an Android 15 emulator, and needs `/dev/kvm`. It covers real SMS
broadcasts, reboots, a changed SIM, Doze, no network and bad certificates. The top of the script says how
to run it.
