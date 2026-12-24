#!/bin/sh
# Builds the signed APK in the build image; "release.sh sign" only signs, for a build made on
# another machine. Which key signs is said outside the repo, in
# ~/.config/android-sms-by-mail/signing.conf (see docs/build.md); its files are only read, in place.
set -eu
do="sh build.sh && sh sign.sh"
[ "${1:-}" != sign ] || do="sh sign.sh"
cd "$(dirname "$0")"
CONF=${SIGNING_CONF:-$HOME/.config/android-sms-by-mail/signing.conf}
[ -f "$CONF" ] || { echo "release: no $CONF (see docs/build.md)" >&2; exit 1; }
field() { sed -n "s/^$1=//p" "$CONF"; }
KEYSTORE=$(field keystore)
PASSWORDS=$(field passwords)
for f in "$KEYSTORE" "$PASSWORDS"; do
  [ -f "$f" ] || { echo "release: signing.conf names a file that is not there" >&2; exit 1; }
done
# The build image has no git.
NAME=$(git rev-parse --short=7 HEAD)
[ -z "$(git --no-optional-locks status --porcelain --untracked-files=no)" ] || NAME=$NAME-dirty
exec nice docker run --rm --cpus 2 --user "$(id -u):$(id -g)" -e HOME=/tmp \
  -e VERSION_CODE -e VERSION_NAME="$NAME" -e KEY_ALIAS="$(field alias)" -v "$PWD":/app -w /app \
  -v "$KEYSTORE":/key/keystore:ro -v "$PASSWORDS":/key/passwords:ro \
  ghcr.io/cirruslabs/android-sdk:36 sh -c "$do"
