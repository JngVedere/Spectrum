[ "$(id -u)" = 0 ] || exit 10
if [ "$#" = 0 ]; then
    module() {
        if [ ! -d "$1" ]; then echo absent
        elif [ -e "$1/disable" ] || [ -e "$1/remove" ]; then echo disabled
        else echo installed; fi
    }
    if [ -x /data/adb/ksud ] || [ -x /data/adb/ksu/bin/ksud ]; then ksu=found; else ksu=unknown; fi
    echo "ROOT $ksu $(module /data/adb/modules/zygisksu) $(module /data/adb/modules/zygisk_vector)"
fi
# Any firmware of this Android. What needs the very same system file checks that file itself.
[ "$(getprop ro.build.version.sdk)" = 37 ] || exit 11
