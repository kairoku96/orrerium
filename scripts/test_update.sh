#!/usr/bin/env bash
# Update a real packaged app, as the app does it, on this computer: take a copy of the package that
# calls itself an old version (1.0.0), serve the package from a local web server, run the old copy's
# updater and check that the new version is in its place and starts.
#   Windows  the portable copy; then, on CI or with --installed, the installed one. That installs
#            Orrerium for this user and removes it again, so not on a computer that has it.
#   macOS    the .app from the .dmg
#
# Usage: scripts/test_update.sh [--installed]     (after ./package.sh, whose output is the new version)
# Everything happens in build/update-test/; settings go there too, not to ~/.orrerium.
set -eo pipefail
cd "$(dirname "$0")/.."
INSTALLED=0
if [ "$1" = --installed ] || [ -n "$CI" ]; then INSTALLED=1; fi
OLD=1.0.0
NEW="${APP_VERSION:-$(./package.sh --version)}"
PORT=8917
case "$(uname -s)" in Darwin) OS=mac ;; MINGW*|MSYS*|CYGWIN*) OS=windows ;; *) echo "macOS or Windows only" >&2; exit 2 ;; esac
if [ "$OS" = windows ]; then ROOT="$(pwd -W)"; else ROOT="$(pwd)"; fi
T="$ROOT/build/update-test"
say() { printf '\033[36m==> %s\033[0m\n' "$*"; }
fail() {
    echo "FAILED: $*" >&2
    cat "$T"/home*/.orrerium/updates/update.log 2>/dev/null || true
    exit 1
}

ls build/package/dist/Orrerium-"$NEW"-* >/dev/null || fail "run ./package.sh first"
rm -rf "$T"; mkdir -p "$T/new" "$T/old"
cp build/package/dist/Orrerium-"$NEW"-* "$T/new/"
bash scripts/release_files.sh "$NEW" "$T/new" --allow-missing
PY="$(command -v python3 || command -v python)"
if ! "$PY" -c '' 2>/dev/null; then PY=python; fi      # the Microsoft Store's python3 stub
"$PY" scripts/range_server.py $PORT "$T/new" > "$T/server.log" 2>&1 &
SERVER=$!
trap 'kill $SERVER 2>/dev/null || true' EXIT
# Python takes the port, looks its own name up (slow on some Macs) and only then listens; a connection
# made in between hangs until it times out. So wait until it answers.
up=0
for _ in $(seq 60); do
    if curl -fsS --noproxy '*' --max-time 2 -o /dev/null "http://127.0.0.1:$PORT/" 2>/dev/null; then up=1; break; fi
    kill -0 $SERVER 2>/dev/null || break
    sleep 1
done
[ $up = 1 ] || { cat "$T/server.log" >&2; fail "the local web server did not start"; }

# The version a packaged app takes itself for is a line in its launcher's settings.
make_old() { chmod u+w "$1"; sed "s/app-version=$NEW/app-version=$OLD/" "$1" > "$T/cfg"; cat "$T/cfg" > "$1"; }

# update <launcher> <its .cfg> <home folder> <now|restart>
update() {
    grep -q "app-version=$OLD" "$2" || fail "$2 is not version $OLD"
    mkdir -p "$3"
    local opts="-Duser.home=$3 -Dsss.update=$4 -Dsss.update.url=http://127.0.0.1:$PORT"
    (cd / && JAVA_TOOL_OPTIONS="$opts" "$1" 2>&1 | cat) || fail "the updater reported an error"
    for _ in $(seq 120); do
        if grep -q " installed " "$3/.orrerium/updates/update.log" 2>/dev/null; then break; fi
        sleep 1
    done
    grep -q " installed " "$3/.orrerium/updates/update.log" || fail "the new version was not put in place"
    grep -q "app-version=$NEW" "$2" || fail "$2 is not version $NEW"
    # The new copy starts, finds nothing newer, and tidies up after the update.
    (cd / && JAVA_TOOL_OPTIONS="${opts/=restart/=now}" "$1" 2>&1 | cat) | tee "$T/second.log"
    grep -q "is up to date" "$T/second.log" || fail "the new version did not start"
}

# Remove the installed copy, as Windows' list of apps does.
uninstall() {
    # Windows Installer's own list: where the uninstall entry is in the registry depends on the account.
    powershell.exe -NoProfile -Command '
        $get = [Reflection.BindingFlags]::GetProperty
        $msi = New-Object -ComObject WindowsInstaller.Installer
        $found = 0
        foreach ($p in $msi.GetType().InvokeMember("ProductsEx", $get, $null, $msi, @("", "", 7))) {
            try { $name = $p.GetType().InvokeMember("InstallProperty", $get, $null, $p, @("ProductName")) } catch { continue }
            if ($name -ne "Orrerium") { continue }
            $found++
            $code = $p.GetType().InvokeMember("ProductCode", $get, $null, $p, $null)
            $run = Start-Process msiexec -ArgumentList "/x", $code, "/qn", "/norestart" -Wait -PassThru
            if ($run.ExitCode -notin 0, 3010) { Write-Host "msiexec /x ended with $($run.ExitCode)"; exit 1 }
        }
        if ($found -eq 0) { Write-Host "Windows Installer lists no Orrerium"; exit 1 }
        exit 0' || fail "uninstalling"
}

if [ "$OS" = mac ]; then
    say "macOS: the .app"
    mkdir "$T/My Apps"
    M="$(mktemp -d)"
    hdiutil attach -nobrowse -readonly -mountpoint "$M" "$T"/new/*.dmg >/dev/null
    ditto "$M/Orrerium.app" "$T/My Apps/Orrerium.app"
    mkdir "$T/reference"; ditto "$M/Orrerium.app" "$T/reference/Orrerium.app"
    hdiutil detach "$M" >/dev/null
    make_old "$T/My Apps/Orrerium.app/Contents/app/Orrerium.cfg"
    codesign --force --deep --sign - "$T/My Apps/Orrerium.app"      # the edit broke the seal
    update "$T/My Apps/Orrerium.app/Contents/MacOS/Orrerium" "$T/My Apps/Orrerium.app/Contents/app/Orrerium.cfg" "$T/home" now
    codesign --verify --deep --strict "$T/My Apps/Orrerium.app" || fail "signature"
    if ls "$T/home/.orrerium/updates/"*.dmg >/dev/null 2>&1; then fail "it downloaded all of the new version, not only what changed"; fi
    diff -r "$T/My Apps/Orrerium.app" "$T/reference/Orrerium.app" || fail "it is not the same as the new version"
    [ "$(ls -A "$T/My Apps")" = Orrerium.app ] || fail "left behind: $(ls -A "$T/My Apps")"
else
    say "Windows: the portable copy"
    mkdir "$T/My Apps"
    "$PY" -c 'import sys, zipfile; zipfile.ZipFile(sys.argv[1]).extractall(sys.argv[2])' \
        "$T/new/Orrerium-$NEW-windows-x64.zip" "$T/My Apps"
    A="$T/My Apps/Orrerium"
    make_old "$A/app/Orrerium.cfg"
    echo mine > "$A/my notes.txt"
    before="$(ls -A "$A")"
    update "$A/Orrerium.exe" "$A/app/Orrerium.cfg" "$T/home" restart
    if ls "$T/home/.orrerium/updates/"*.zip >/dev/null 2>&1; then fail "it downloaded all of the new version, not only what changed"; fi
    [ "$(cat "$A/my notes.txt")" = mine ] || fail "a file of the user's is gone"
    [ "$(ls -A "$A")" = "$before" ] || fail "the folder now holds: $(ls -A "$A")"

    if [ $INSTALLED = 1 ]; then
        say "Windows: the installed copy, in a folder of its own"
        # The upgrade is the installer's work, so this needs a real older installer.
        APP_VERSION=$OLD ./package.sh > "$T/package.log" 2>&1 || { tail -n 20 "$T/package.log"; fail "packaging $OLD"; }
        cp "build/package/dist/Orrerium-$OLD-setup.exe" "$T/old/"
        # First by the changed files; then, as if the release had no zip, by the new installer.
        for WAY in changes installer; do
            A="$T/Installed-$WAY"; H="$T/home-$WAY"
            if [ $WAY = installer ]; then sed -i '/^windows-portable/d' "$T/new/latest.properties"; fi
            MSYS2_ARG_CONV_EXCL='*' "$T/old/Orrerium-$OLD-setup.exe" /qn /norestart "INSTALLDIR=$(cygpath -w "$A")" || fail "installing $OLD"
            update "$A/Orrerium.exe" "$A/app/Orrerium.cfg" "$H" now
            [ ! -e "$A/portable.txt" ] || fail "the installed copy became a portable one"
            if [ $WAY = changes ] && grep -q "installed .*setup.exe" "$H/.orrerium/updates/update.log"; then fail "it ran the whole installer"; fi
            say "removing it again"
            uninstall
            [ ! -e "$A/app" ] && [ ! -e "$A/Orrerium.exe" ] || fail "uninstalling left: $(ls -A "$A")"
        done
    fi
fi
say "updates from $OLD to $NEW work"
