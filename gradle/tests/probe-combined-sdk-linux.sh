#!/usr/bin/env bash
set -euo pipefail
set +x
umask 077

case "${CI_DEBUG_TRACE:-false}" in
    false|FALSE|0) ;;
    *) echo "ERROR: CI debug tracing must be disabled"; exit 1 ;;
esac
: "${CI_JOB_TOKEN:?CI job token required}"
: "${CI_PROJECT_DIR:?CI project directory required}"
: "${ANDROID_HOME:?Android SDK required}"
: "${GRADLE_USER_HOME:?Gradle home required}"
[ "$(uname -s)" = Linux ] && [ "$(uname -m)" = x86_64 ] || {
    echo "ERROR: Linux x86-64 required"; exit 1
}

sdk_commit=f0a9a7f7b6821c84472dc5290ae0b27c51bc8de7
sdk_tree=cc99a8a5c589b6271506b9d70390b4d0474b93b9
core_commit=86710418b3f7cf12168fa81bb5f9a7e7e34e8aa3
core_tree=b73301802e4031ffe5fcae7429775e77a295bb5b
archive_sha=a51f54fbfc1c95a9583ac97daeec2f957fb42de87d27a9bbd823597184033ffd
inventory_sha=a818af15b3328b817b972e2fe81d9585cb54e9a952a0ec8e13936ee5987ee6a6
project_dir="$(cd "$CI_PROJECT_DIR" && pwd -P)"
work_dir="$(mktemp -d "$project_dir/.combined-sdk-probe.XXXXXXXX")"
trap 'rm -rf -- "$work_dir"' EXIT

unset GIT_CONFIG_COUNT GIT_CONFIG_PARAMETERS GIT_SSL_NO_VERIFY GIT_CURL_VERBOSE
unset WEARTAK_RELEASE_KEYSTORE_B64 RELEASE_STORE_PASSWORD RELEASE_KEY_ALIAS RELEASE_KEY_PASSWORD
unset WEARTAK_RELEASE_KEYSTORE_FILE WEARTAK_RELEASE_STORE_PASSWORD WEARTAK_RELEASE_KEY_ALIAS WEARTAK_RELEASE_KEY_PASSWORD
unset DITTO_COMMUNITY_IDENTITY
for variable in ${!GIT_TRACE@}; do unset "$variable"; done
export HOME="$work_dir" GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_NOSYSTEM=1
export GIT_TERMINAL_PROMPT=0 GIT_ASKPASS=/bin/false

[ "$(git -C "$project_dir" rev-parse "$sdk_commit^{commit}")" = "$sdk_commit" ]
[ "$(git -C "$project_dir" rev-parse "$sdk_commit^{tree}")" = "$sdk_tree" ]
git init --bare --quiet "$work_dir/core.git"
if ! git -C "$work_dir/core.git" \
    -c credential.helper= \
    -c 'credential.helper=!f() { if test "$1" = get; then printf "username=gitlab-ci-token\npassword=%s\n" "$CI_JOB_TOKEN"; fi; }; f' \
    -c http.followRedirects=false -c http.sslVerify=true \
    fetch --quiet --no-tags --depth=1 \
    https://git.tak.gov/core/weartak-core/wearos-tak-civ.git "$core_commit" >/dev/null 2>&1; then
    echo "ERROR: Pinned core source fetch failed; verify job-token access"
    exit 1
fi
[ "$(git -C "$work_dir/core.git" rev-parse 'FETCH_HEAD^{commit}')" = "$core_commit" ]
[ "$(git -C "$work_dir/core.git" rev-parse 'FETCH_HEAD^{tree}')" = "$core_tree" ]
unset CI_JOB_TOKEN CI_JOB_ARTIFACTORY_TOKEN

mkdir "$work_dir/core" "$work_dir/sdk"
git -C "$work_dir/core.git" archive "$core_commit" \
    ci/NormalizeSdkAarModes.java ci/plugin-sdk-transport | tar -xf - -C "$work_dir/core"
git -C "$project_dir" archive "$sdk_commit" | tar -xf - -C "$work_dir/sdk"
archive="$work_dir/core/ci/plugin-sdk-transport/transport-v1-overlay.zip"
inventory="$work_dir/core/ci/plugin-sdk-transport/overlay-source.sha256"
printf '%s  %s\n' "$archive_sha" "$archive" | sha256sum -c -
printf '%s  %s\n' "$inventory_sha" "$inventory" | sha256sum -c -

expected="$(cut -d ' ' -f3- "$inventory" | LC_ALL=C sort)"
[ "$(printf '%s\n' "$expected" | wc -l)" -eq 17 ]
[ "$(printf '%s\n' "$expected" | LC_ALL=C sort -u | wc -l)" -eq 17 ]
[ "$(jar tf "$archive" | LC_ALL=C sort)" = "$expected" ] || {
    echo "ERROR: Overlay archive differs from inventory"; exit 1
}
while IFS= read -r path; do
    case "$path" in
        *../*|/*|*\\*) echo "ERROR: Invalid overlay path"; exit 1 ;;
        src/main/aidl/com/weartak/plugin/sdk/transport/*|src/main/java/com/weartak/plugin/sdk/transport/*|src/test/java/com/weartak/plugin/sdk/transport/*) ;;
        *) echo "ERROR: Unexpected overlay path"; exit 1 ;;
    esac
    [ ! -e "$work_dir/sdk/$path" ] || {
        echo "ERROR: Overlay overlaps SDK source"; exit 1
    }
done <<< "$expected"
(cd "$work_dir/sdk" && jar xf "$archive" && sha256sum -c "$inventory")
chmod +x "$work_dir/sdk/gradlew"
(cd "$work_dir/sdk" && ./gradlew assembleRelease --no-daemon --max-workers=2 \
    -Pkotlin.compiler.execution.strategy=in-process --console=plain)
aar="$work_dir/sdk/build/outputs/aar/weartak-plugin-sdk-release.aar"
java "$work_dir/core/ci/NormalizeSdkAarModes.java" "$aar"
printf 'Combined SDK Linux SHA-256: '
sha256sum "$aar" | cut -d ' ' -f1
printf 'SDK commit=%s tree=%s core commit=%s tree=%s overlay=%s\n' \
    "$sdk_commit" "$sdk_tree" "$core_commit" "$core_tree" "$inventory_sha"
