#!/bin/sh
# Builds build/apk/aligned.apk, still unsigned, with the SDK's own tools and no Gradle. It needs no
# key, so it can run on any machine; sign.sh does the rest. release.sh runs both.
set -eu
# Android's own version code, not the name of a release: it installs none over a higher one. It is
# written here and nowhere else.
VERSION_CODE=${VERSION_CODE:-1}
# What people see is the commit it was built from. Where there is no git, release.sh says it.
if [ -z "${VERSION_NAME:-}" ]; then
  VERSION_NAME=$(git rev-parse --short=7 HEAD)
  [ -z "$(git --no-optional-locks status --porcelain --untracked-files=no)" ] \
    || VERSION_NAME=$VERSION_NAME-dirty
fi
BT=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)
JAR=$ANDROID_HOME/platforms/android-36/android.jar
O=build/apk
rm -rf $O && mkdir -p $O/classes $O/dex $O/gen

"$BT/aapt2" compile --dir res -o $O/res.zip
"$BT/aapt2" link --manifest AndroidManifest.xml -I "$JAR" --version-code $VERSION_CODE \
  --version-name $VERSION_NAME --java $O/gen -o $O/unsigned.apk $O/res.zip

# "options" is only javac asking for --release, which cannot be used with android.jar.
javac -source 17 -target 17 -Xlint:all,-options -Werror -classpath "$JAR" -d $O/classes \
  $(find src $O/gen -name '*.java')
"$BT/d8" --release --min-api 34 --lib "$JAR" --output $O/dex $(find $O/classes -name '*.class')

(cd $O/dex && "$BT/aapt" add ../unsigned.apk classes.dex >/dev/null)
"$BT/zipalign" -f 4 $O/unsigned.apk $O/aligned.apk
