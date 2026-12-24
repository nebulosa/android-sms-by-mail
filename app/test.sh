#!/bin/sh
# Runs the tests that need no phone, with the JDK alone. From this folder, in the build image:
#   docker run --rm --network none --cpus 2 -v "$PWD":/app -w /app ghcr.io/cirruslabs/android-sdk:36 sh test.sh
set -eu
P=build/test
rm -rf $P && mkdir -p $P/classes $P/certs $P/tmp

# One test authority, and servers with a good certificate and with each kind of bad one. The old
# PKCS12 ciphers are the ones both a JVM and Android read.
# keytool explains itself on stdout and stderr even when all is well: shown only when it fails.
key() {
  keytool -J-Dkeystore.pkcs12.legacy -storetype PKCS12 -storepass changeit "$@" \
    > $P/keytool.log 2>&1 || { cat $P/keytool.log >&2; exit 1; }
}
C=$P/certs
key -genkeypair -keystore $C/ca.p12 -alias ca -keyalg RSA -dname CN=test-ca -ext bc:c -validity 3650
key -exportcert -keystore $C/ca.p12 -alias ca -rfc -file $C/ca.pem
key -importcert -keystore $C/trust.p12 -alias ca -file $C/ca.pem -noprompt
leaf() { # name, host, start date, days
  key -genkeypair -keystore $C/$1.p12 -alias leaf -keyalg RSA -dname CN=$2
  key -certreq -keystore $C/$1.p12 -alias leaf -file $C/$1.csr
  key -gencert -keystore $C/ca.p12 -alias ca -infile $C/$1.csr -outfile $C/$1.pem -rfc \
    -ext san=dns:$2 -startdate "$3" -validity $4
  key -importcert -keystore $C/$1.p12 -alias ca -file $C/ca.pem -noprompt
  key -importcert -keystore $C/$1.p12 -alias leaf -file $C/$1.pem
}
leaf good localhost -1d 365
leaf otherhost other.example.com -1d 365
leaf expired localhost -30d 10
key -genkeypair -keystore $C/selfsigned.p12 -alias leaf -keyalg RSA -dname CN=localhost \
  -ext san=dns:localhost -validity 365

# "try" is about close() throwing InterruptedException, which a test may do.
javac --release 17 -Xlint:all,-try -Werror -d $P/classes \
  $(find src -path '*/core/*.java') $(find test -name '*.java')
java -cp $P/classes io.nebulosa.smsbymail.core.AllTests $P/certs res $P/tmp
