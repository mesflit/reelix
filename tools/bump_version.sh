#!/bin/sh
# Kullanım: tools/bump_version.sh 2.1.1
# version.txt (GitHub yayınını tetikler) ve app/build.gradle.kts'deki versionName/versionCode'u birlikte günceller.
set -e
V="$1"
echo "$V" | grep -Eq '^[0-9]+\.[0-9]+\.[0-9]+$' || { echo "Biçim: 1.2.3"; exit 1; }
cd "$(dirname "$0")/.."
MA=$(echo "$V" | cut -d. -f1); MI=$(echo "$V" | cut -d. -f2); PA=$(echo "$V" | cut -d. -f3)
CODE=$((MA * 10000 + MI * 100 + PA))
sed -i -E "s/^( *versionCode = )[0-9]+/\1$CODE/; s/^( *versionName = )\"[^\"]*\"/\1\"$V\"/" app/build.gradle.kts
echo "$V" > version.txt
echo "versionName=$V versionCode=$CODE"
echo "Değişiklik notu: fastlane/metadata/android/*/changelogs/$CODE.txt"
