#!/usr/bin/env bash
# Creates the release signing key on first use:
#   keystore/release.jks     the key itself
#   keystore.properties      where Gradle reads the key path and passwords from
# Both are git-ignored. Keep them somewhere safe: an installed or published
# APK can only be updated with the same key.
set -euo pipefail
cd "$(dirname "$0")/.."

if [ -f keystore.properties ] && [ -f keystore/release.jks ]; then
    exit 0
fi

mkdir -p keystore
# Alphanumerics only, so the value needs no escaping in the properties file.
PASS="$(head -c 48 /dev/urandom | base64 | tr -d '/+=' | head -c 28)"

keytool -genkeypair -keystore keystore/release.jks -alias pedesis \
    -keyalg RSA -keysize 2048 -validity 10950 \
    -storepass "$PASS" -keypass "$PASS" \
    -dname "CN=pedesis, O=pedesis, C=CN" >/dev/null

umask 077
cat > keystore.properties <<EOF
storeFile=keystore/release.jks
storePassword=$PASS
keyAlias=pedesis
keyPassword=$PASS
EOF

echo "created keystore/release.jks and keystore.properties (keep both; updates of this app require this key)"
