#!/usr/bin/env bash
# F-Droid's own build of Mininotes, run in WSL Ubuntu before the recipe is sent (docs/FDROID.md, Phases 3 and 4).
#
#   wsl -d Ubuntu -u root -- bash /mnt/c/<path to the clone>/tools/fdroid/check-recipe.sh [commit]
#
# 1. fdroidserver lints the recipe and builds the app the way F-Droid's servers do, from a clone of this repository at the
#    commit (the recipe's Repo and commit replaced for the test only: the public tag does not exist before a release).
# 2. The same commit is built a second time as the release workflow builds it (a JDK 17, ./gradlew, the fdroid channel).
# 3. The two unsigned APKs are compared: the same bytes means F-Droid can publish our signed file (Phase 4).
# Everything, the report included, lives under ~/mininotes-fdroid inside WSL (root's home): nothing is written to Windows.
set -euo pipefail
# The repository is the one this script sits in (two folders up), so the check runs from any clone on any laptop;
# HERE=... in the environment still overrides it.
HERE=${HERE:-$(cd "$(dirname "$0")/../.." && pwd)}
WORK=~/mininotes-fdroid
COMMIT=${1:-$(git -C "$HERE" rev-parse HEAD)}
REPORT=${REPORT:-$WORK/report.txt}
mkdir -p "$WORK" && cd "$WORK"
say(){ echo "== $(date '+%F %T %Z') $*" | tee -a "$REPORT"; }
: > "$REPORT"
say "commit $COMMIT"
FDROIDSERVER=2.4.6
LAUNCHER_SHA256=a69bdee5d9f2174355546b6a84b7bc634bbbbd41079a129a03eb7b5e46ef3179

# Tools: fdroidserver from pip in a venv, a JDK 17, the Android command-line tools.
if [ ! -x venv/bin/fdroid ]; then
  apt-get update -qq && DEBIAN_FRONTEND=noninteractive apt-get install -y -qq python3-venv openjdk-17-jdk-headless git unzip diffoscope apksigner >/dev/null
  python3 -m venv venv && venv/bin/pip -q install "fdroidserver==$FDROIDSERVER"
fi
# pip's fdroidserver comes without gradlew-fdroid, the launcher it starts Gradle with: taken from the same version's tag,
# its checksum pinned (change both together).
LAUNCHER=$(venv/bin/python -c 'import fdroidserver, os; print(os.path.dirname(os.path.dirname(fdroidserver.__file__)))')/gradlew-fdroid
if [ ! -x "$LAUNCHER" ]; then
  curl -fsSLo gradlew-fdroid.new "https://gitlab.com/fdroid/fdroidserver/-/raw/$FDROIDSERVER/gradlew-fdroid"
  echo "$LAUNCHER_SHA256  gradlew-fdroid.new" | sha256sum -c --quiet
  chmod 755 gradlew-fdroid.new && mv gradlew-fdroid.new "$LAUNCHER"
fi
# Ubuntu's default Java is newer than the project's: every Java here, sdkmanager and both Gradle builds, is the JDK 17.
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-$(dpkg --print-architecture)
[ -x "$JAVA_HOME/bin/java" ] || { say "no JDK 17 at $JAVA_HOME"; exit 1; }
export JAVA_HOME PATH="$JAVA_HOME/bin:$PATH"
export ANDROID_HOME="$WORK/sdk"
if [ ! -x "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" ]; then
  mkdir -p "$ANDROID_HOME/cmdline-tools"
  curl -sSLo tools.zip https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip
  unzip -q tools.zip -d "$ANDROID_HOME/cmdline-tools" && mv "$ANDROID_HOME/cmdline-tools/cmdline-tools" "$ANDROID_HOME/cmdline-tools/latest"
fi
# sdkmanager closes the pipe once every licence is accepted, which ends "yes" with an error: only sdkmanager's own result counts.
if [ ! -f "$ANDROID_HOME/licenses/android-sdk-license" ]; then
  { yes 2>/dev/null || true; } | "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" --licenses >/dev/null
fi

# The repository F-Droid would clone, at the commit, with LF endings as on GitHub's runner.
rm -rf src && git clone -q --no-local "$HERE" src && git -C src -c advice.detachedHead=false checkout -q "$COMMIT"
VERSION=$(sed -n "s/.*versionName '\([^']*\)'.*/\1/p" src/android/app/build.gradle)
CODE=$(sed -n "s/.*versionCode \([0-9]*\).*/\1/p" src/android/app/build.gradle)
say "version $VERSION ($CODE)"

# An fdroiddata in miniature: the recipe, pointed at the clone and the commit.
mkdir -p data/metadata data/config && cd data
# F-Droid's own list of categories, which lint checks the recipe against; without the icon lines, as the pictures are not here.
curl -fsSLo categories.new https://gitlab.com/fdroid/fdroiddata/-/raw/master/config/categories.yml
sed '/^ *icon:/d' categories.new > config/categories.yml && rm categories.new
printf 'sdk_path: %s\n' "$ANDROID_HOME" > config.yml && chmod 600 config.yml
sed -e "s#^Repo: .*#Repo: $WORK/src#" -e "s#commit: .*#commit: $COMMIT#" \
    -e "s#versionName: .*#versionName: $VERSION#" -e "s#versionCode: .*#versionCode: $CODE#" \
    -e "s#CurrentVersion: .*#CurrentVersion: $VERSION#" -e "s#CurrentVersionCode: .*#CurrentVersionCode: $CODE#" \
    -e '/^Binaries:/d' -e '/^AllowedAPKSigningKeys:/d' \
    "$HERE/tools/fdroid/org.mininotes.android.yml" > metadata/org.mininotes.android.yml
../venv/bin/fdroid readmeta 2>&1 | tee -a "$REPORT"
../venv/bin/fdroid lint org.mininotes.android 2>&1 | tee -a "$REPORT" || say "lint said something (above)"
../venv/bin/fdroid rewritemeta org.mininotes.android 2>&1 | tee -a "$REPORT"
# fdroid build reads a date from the data folder's git history and crashes without one, so the folder is a repository.
[ -d .git ] || git init -q
git add config metadata
git diff --cached --quiet || git -c user.name=check -c user.email=check@localhost commit -qm "Miniature fdroiddata for the check"
say "fdroid build"
../venv/bin/fdroid build -v --no-tarball org.mininotes.android:"$CODE" 2>&1 | tail -60 | tee -a "$REPORT"
THEIRS=$(ls "$WORK"/data/unsigned/org.mininotes.android_"$CODE".apk)
say "F-Droid's APK: $(sha256sum "$THEIRS")"
cd "$WORK"

# Ours, as release.yml builds it.
say "our build"
rm -rf ours && git clone -q --no-local "$HERE" ours && git -C ours -c advice.detachedHead=false checkout -q "$COMMIT"
( cd ours/android && ./gradlew --no-daemon -q --max-workers=1 assembleRelease -Pmininotes.channel=fdroid )
MINE=ours/android/app/build/outputs/apk/release/app-release-unsigned.apk
say "our APK: $(sha256sum "$MINE")"

if cmp -s "$THEIRS" "$MINE"; then say "SAME BYTES: reproducible"
else
  say "DIFFERENT: diffoscope follows (first 200 lines)"
  diffoscope --text - "$THEIRS" "$MINE" 2>&1 | head -200 | tee -a "$REPORT" || true
fi
say "done"
