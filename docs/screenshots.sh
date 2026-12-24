#!/bin/sh
# Takes the pictures in docs/screenshots again, on an emulator and with made-up data. The one on top
# of the README is put together from them by docs/images/hero.html. It needs what
# app/e2e/run.sh needs, with a signed build in app/build. From anywhere, as root or with docker:
set -eu
cd "$(dirname "$0")/../app"
docker network create --ipv6 ip6 2>/dev/null || true
docker run --rm --device /dev/kvm --network ip6 -v "$PWD":/app -w /app \
  ghcr.io/cirruslabs/android-sdk:36 sh e2e/run.sh readme
mkdir -p ../docs/screenshots
cp out/screenshots/*.webp ../docs/screenshots/
