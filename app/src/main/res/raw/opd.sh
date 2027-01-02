# Table and key pairs come from OpdSetting; compatibility flags from OpdScale.
case "$1" in
    opdscale)
        dumpsys -t 5 platform_compat | grep -E 'name=DOWNSCALE(D|_)[^;]*;' || exit 95
        ;;
    opdscaleedit)
        shift
        timeout 6 am compat "$@" || exit 97
        ;;
    opd)
        shift
        while [ "$#" -ge 2 ]; do
            value=$(settings --user 0 get "$1" "$2") || value=unknown
            printf '%s\n' "$value"
            shift 2
        done
        echo end
        ;;
    opdset)
        old=$(settings --user 0 get "$2" "$3") || exit 95
        [ "$old" = "$4" ] || exit 96
        if [ "$5" = null ]; then
            settings --user 0 delete "$2" "$3" >/dev/null || exit 97
        else
            settings --user 0 put "$2" "$3" "$5" || exit 97
        fi
        saved=$(settings --user 0 get "$2" "$3") || exit 95
        [ "$saved" = "$5" ] || exit 97
        ;;
    *) exit 95 ;;
esac
