# Clock and inter-frame power collapse are independent controls.
gpu=/sys/class/kgsl/kgsl-3d0
floor=$gpu/gmu/dcvs_tunables/min_freq_mhz
boot=$(cat /proc/sys/kernel/random/boot_id) || exit 12
ifpc=$(cat "$gpu/ifpc" 2>/dev/null) || ifpc=unknown
case "$ifpc" in 0|1) ;; *) ifpc=unknown ;; esac
if [ "$1" = ifpc ]; then
    [ "$boot" = "$2" ] && [ "$ifpc" = "$3" ] || exit 13
    case "$3:$4" in 0:1|1:0) ;; *) exit 12 ;; esac
    [ -w "$gpu/ifpc" ] || exit 12
    if printf '%s\n' "$4" > "$gpu/ifpc" && [ "$(cat "$gpu/ifpc")" = "$4" ]; then exit 0; fi
    printf '%s\n' "$3" > "$gpu/ifpc" && [ "$(cat "$gpu/ifpc")" = "$3" ] || exit 15
    exit 14
fi
rates=$(cat "$gpu/freq_table_mhz") || exit 12
before=$(cat "$floor") || exit 12
if [ "$#" = 0 ]; then
    reset=$(getprop persist.spectrum.gpu.reset)
    echo "GPU $boot $before $ifpc ${reset:-0} $rates"
    exit 0
fi

[ "$#" = 3 ] && [ "$boot" = "$1" ] && [ "$before" = "$2" ] || exit 13
supported() {
    [ "$1" = -1 ] && return 0
    for rate in $rates; do [ "$rate" = "$1" ] && return 0; done
    return 1
}
supported "$before" && supported "$3" && [ -w "$floor" ] || exit 12
# Restore the previous floor if the driver rejects or clamps the request.
if printf '%s\n' "$3" > "$floor" && [ "$(cat "$floor")" = "$3" ]; then
    exit 0
fi
printf '%s\n' "$before" > "$floor" && [ "$(cat "$floor")" = "$before" ] || exit 15
exit 14
