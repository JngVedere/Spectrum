# Table and key pairs come from OpdSetting; compatibility flags from OpdScale.
case "$1" in
    opdscale)
        dumpsys -t 5 platform_compat | grep -E 'name=DOWNSCALE(D|_)[^;]*;' || exit 95
        ;;
    opdscaleedit)
        shift
        timeout 6 am compat "$@" || exit 97
        ;;
    opdall)
        for table in global secure system; do
            echo "= $table"
            settings --user 0 list "$table" || exit 95
        done
        echo end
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
    opdtrigger)
        case "$2" in search|assist) ;; *) exit 95 ;; esac
        apk=$(pm path dev.opd.spectrum | sed -n '1s/^package://p')
        [ -n "$apk" ] || exit 99
        timeout 8 env CLASSPATH="$apk" app_process /system/bin dev.opd.spectrum.OpdTrigger "$2" >/dev/null 2>&1 || exit 99
        echo ok
        ;;
    opdrate)
        value=$(settings --user 0 get secure oplus_customize_screen_refresh_rate) || value=unknown
        printf '%s\nend\n' "$value"
        ;;
    opdrateset)
        case "$2" in 0|1|2|3|4|null|release) ;; *) exit 95 ;; esac
        apk=$(pm path dev.opd.spectrum | sed -n '1s/^package://p')
        if [ "$2" = release ]; then
            [ -n "$apk" ] && timeout 6 env CLASSPATH="$apk" app_process /system/bin dev.opd.spectrum.OpdTrigger rate 0 2>/dev/null || echo coloros_only
            exit 0
        fi
        if [ "$2" = null ]; then
            settings --user 0 delete secure oplus_customize_screen_refresh_rate >/dev/null || exit 97
        else
            settings --user 0 put secure oplus_customize_screen_refresh_rate "$2" || exit 97
        fi
        saved=$(settings --user 0 get secure oplus_customize_screen_refresh_rate) || exit 95
        [ "$saved" = "$2" ] || exit 97
        if [ "$2" = null ]; then
            echo coloros_only
        elif [ -n "$apk" ]; then
            result=$(timeout 6 env CLASSPATH="$apk" app_process /system/bin dev.opd.spectrum.OpdTrigger rate "$2" 2>/dev/null) || result=coloros_only
            case "$result" in applied) echo applied ;; *) echo coloros_only ;; esac
        else
            echo coloros_only
        fi
        ;;
    *) exit 95 ;;
esac
