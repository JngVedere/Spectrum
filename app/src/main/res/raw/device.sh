[ "$(id -u)" = 0 ] || exit 10
if [ "$#" = 0 ]; then
    module() {
        if [ ! -d "$1" ]; then echo absent
        elif [ -e "$1/disable" ] || [ -e "$1/remove" ]; then echo disabled
        else echo installed; fi
    }
    if [ -x /data/adb/ksud ] || [ -x /data/adb/ksu/bin/ksud ]; then ksu=found; else ksu=unknown; fi
    zygisk=$(module /data/adb/modules/zygisksu)
    vector=$(module /data/adb/modules/zygisk_vector)
    # The folder is there as soon as the zip is installed, and a temporary root doesn't start Zygisk Next by itself: only the daemons tell.
    [ "$zygisk" != installed ] || pidof zn-daemon zygiskd zygiskd64 >/dev/null || zygisk=waiting
    [ "$vector" != installed ] || pidof vectord >/dev/null || vector=waiting
    # Vector keeps a new module off. Asking it is slow, and a line in the log of this start already proves that Spectrum is on.
    if [ "$vector" = installed ] && ! grep -qs 'dev\.opd\.spectrum: ' /data/adb/lspd/log/modules_*.log &&
        sh /data/adb/modules/zygisk_vector/cli modules ls </dev/null 2>/dev/null | grep -q '^dev\.opd\.spectrum .*disabled'; then vector=off; fi
    echo "ROOT $ksu $zygisk $vector"
fi
# Any firmware of this Android. What needs the very same system file checks that file itself.
[ "$(getprop ro.build.version.sdk)" = 37 ] || exit 11
