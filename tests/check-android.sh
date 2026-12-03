#!/bin/sh
set -eu

adb=${ADB:-adb}
runs=${1:-3}
package=es.mmusic.android
activity=$package/.MainActivity

case "$runs" in
    ''|*[!0-9]*) printf '%s\n' 'Uso: tests/check-android.sh [número de arranques]' >&2; exit 2 ;;
esac
if [ "$runs" -lt 1 ]; then
    printf '%s\n' 'Indica al menos un arranque.' >&2
    exit 2
fi
if ! command -v "$adb" >/dev/null 2>&1; then
    printf '%s\n' 'Hace falta adb (Android Platform Tools).' >&2
    exit 2
fi
if [ "$("$adb" get-state)" != device ]; then
    printf '%s\n' 'Hace falta un dispositivo Android conectado mediante adb.' >&2
    exit 2
fi
if ! "$adb" shell pm path "$package" | grep -q '^package:'; then
    printf '%s\n' 'Instala la APK de MMusic en el dispositivo para medirla.' >&2
    exit 2
fi

run=1
missing=0
while [ "$run" -le "$runs" ]; do
    marker=mmusic-startup-$$-$run
    "$adb" shell am force-stop "$package"
    "$adb" shell log -t MMusicBenchmark "$marker"
    printf '\nArranque en frío %s de %s\n' "$run" "$runs"
    launch=$("$adb" shell am start -W -n "$activity")
    printf '%s\n' "$launch"
    if ! printf '%s\n' "$launch" | grep -q '^Status: ok'; then exit 1; fi

    attempt=0
    fully_drawn=
    while [ "$attempt" -le 25 ]; do
        fully_drawn=$("$adb" logcat -d -v brief -s MMusicBenchmark:I ActivityTaskManager:I ActivityManager:I |
            awk -v marker="$marker" -v activity="$activity" '
                index($0, marker) { started = 1 }
                started && index($0, "Fully drawn " activity ":") { measurement = $0 }
                END { if (measurement != "") print measurement }
            ')
        [ -n "$fully_drawn" ] && break
        [ "$attempt" -eq 25 ] && break
        sleep 1
        attempt=$((attempt + 1))
    done
    if [ -n "$fully_drawn" ]; then
        printf '%s\n' "$fully_drawn"
    else
        printf '%s\n' 'Falta la medida de contenido visible (TTFD).' >&2
        missing=1
    fi
    run=$((run + 1))
done

printf '\nMemoria del proceso tras el último arranque\n'
"$adb" shell dumpsys meminfo "$package"
exit "$missing"
