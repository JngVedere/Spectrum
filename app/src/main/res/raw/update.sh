# Installs the APK on stdin over this app. $1 is its size.
[ "$(id -u)" = 0 ] || exit 10
# When Vector's daemon took its own wrapper for the compiler, any install ends in a kernel panic (see reboot.sh).
for pid in $(pidof vectord); do
    for fd in /proc/$pid/fd/*; do
        case "$(readlink "$fd")" in */dex2oat*) ;; *) continue ;; esac
        for wrapper in /data/adb/modules/zygisk_vector/bin/dex2oat*; do
            cmp -s "$fd" "$wrapper" && exit 45
        done
    done
done
# Android itself refuses another signature or an older version. The app ends here when it works.
cat | pm install -r -S "$1" 2>&1 || exit 1
am start -n dev.opd.spectrum/.MainActivity >/dev/null 2>&1
