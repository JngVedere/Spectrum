[ "$(id -u)" = 0 ] || exit 10
if [ "$#" = 0 ]; then
    module() {
        if [ ! -d "$1" ]; then echo absent
        elif [ -e "$1/disable" ] || [ -e "$1/remove" ]; then echo disabled
        else echo installed; fi
    }
    if [ -x /data/adb/ksu/bin/ksud ]; then ksu=found; else ksu=unknown; fi
    echo "ROOT $ksu $(module /data/adb/modules/zygisksu) $(module /data/adb/modules/zygisk_vector)"
fi
# The firmware Spectrum was made for, or the one the user accepted the warning for (Firmware.java).
build=$(getprop ro.build.display.id)
[ "$(getprop ro.build.version.sdk)" = 37 ] && [ -n "$build" ] || exit 11
if [ -n "${accept-}" ]; then setprop persist.spectrum.firmware "$build"; fi
[ "$build" = 'OPD2515_17.0.1.201(CN01)' ] || [ "$(getprop persist.spectrum.firmware)" = "$build" ] || exit 11
