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
[ "$(getprop ro.product.model)" = OPD2515 ] &&
[ "$(getprop ro.build.version.sdk)" = 37 ] &&
[ "$(getprop ro.build.display.id)" = 'OPD2515_17.0.1.201(CN01)' ] || exit 11
