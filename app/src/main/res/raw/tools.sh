# Only fixed actions on the build checked by device.sh. Do not return device addresses or SSIDs.
rates() { dumpsys oplusscreenmode | grep -m1 'mOifaceRequestedRates='; }
rate() {
    rates | awk -v wanted="$1" -F'[{},= ]+' '
        /mOifaceRequestedRates=\{[^}]*\}/ {
            for (i=1; i<NF; i++) if ($i==wanted) {print $(i+1); exit}
            print 0
        }'
}
# Saved rule first (the Vector hook reads it), then a request made only for this session.
rule() {
    case "$(getprop "persist.spectrum.rr.$1")" in
        [1-4]) getprop "persist.spectrum.rr.$1" ;;
        *) rate "$1" ;;
    esac
}
# The number of IOplusScreenMode.requestGameRefreshRate(String,int): 12 on OPD2515_17.0.1.201, elsewhere as RefreshHooks read it.
rate_call() {
    if [ "$(sha256sum /system/framework/oplus-framework.jar | cut -d' ' -f1)" = 823ce79962ef81ba2599fa48be97322e2f917a0c36a3735f85874cbdb685546a ]; then echo 12
    else logged system_server | sed -n 's/^Refresh request \([0-9][0-9]*\)$/\1/p' | tail -n 1; fi
}
set_rate() {
    key=persist.spectrum.rr.$1
    call=$(rate_call)
    if [ -z "$call" ]; then
        # The hook still follows a rate from before a system update, so that can be taken back on any build.
        [ "$2" = 0 ] || return 30
        setprop "$key" '' && [ -z "$(getprop "$key")" ] || return 32
        return 0
    fi
    old=$(getprop "$key")
    new=$2; [ "$new" = 0 ] && new=
    setprop "$key" "$new" && [ "$(getprop "$key")" = "$new" ] || return 32
    service call oplusscreenmode "$call" s16 "$1" i32 "$2" >/dev/null
    [ "$(rate "$1")" = "$2" ] || { setprop "$key" "$old"; return 32; }
}
# The process named $1. pidof also reads the kernel's file /proc/8350_reg as number 8350, which can be a thread of that process.
process() {
    for one in $(pidof "$1"); do
        case "$(sed -n 's/^Tgid:[^0-9]*//p' "/proc/$one/status" 2>/dev/null)" in "$one"|'') echo "$one"; return ;; esac
    done
    return 1
}
# Hook lines of the running process $1; older processes' lines don't count.
logged() {
    if [ "$overview" = 1 ] && [ "$1" = system_server ]; then printf '%s\n' "$system_ready"; return; fi
    pid=$(process "$1") || return 0
    cat /data/adb/lspd/log/modules_*.log 2>/dev/null | sed -n "s/^.*: *$pid: .*dev\.opd\.spectrum: Google: //p"
}
# Pen apps, as saved: 1, or 2 when Spectrum also chose 120 Hz for the app. 0 keeps the choice while the switch is off.
pens() { getprop | sed -n 's/^\[persist\.spectrum\.pen\.\([A-Za-z0-9_.]*\)\]: \[['"${1:-12}"']\]$/\1/p'; }
# Apps whose notifications get a capsule: "a.b:1" for all of them, "a.b:2" for the ones with progress.
capsules() { getprop | sed -n 's/^\[persist\.spectrum\.capsule\.\([A-Za-z0-9_.]*\)\]: \[\([12]\)\]$/\1:\2/p' | LC_ALL=C sort; }
# Apps whose landscape display cutout is hidden.
cutouts() { getprop | sed -n 's/^\[persist\.spectrum\.cutout\.\([A-Za-z0-9_.]*\)\]: \[1\]$/\1/p' | LC_ALL=C sort; }
# Apps outside ColorX's list, in Java's order.
frame_apps() { getprop | sed -n 's/^\[persist\.spectrum\.ofrc\.app\.\([A-Za-z0-9_.]*\)\]: \[1\]$/\1/p' | LC_ALL=C sort; }
# Only the updated ColorX app: the one in the read-only system stays untouched.
colorx() { pm path --user 0 com.oplus.colorx | sed -n '1s|^package:\(/data/app/.*\)/base\.apk$|\1|p'; }
# The read-only ColorX product APK on EX: only this exact path and hash are supported; the original is never changed.
product_colorx=/product/app/Colorx/Colorx.apk
product_colorx_sha=09d4b2bfa9983cd99848686a1ee5c77ece29bd3a7e2f4cd6814b71c1d9198a49
product_loader_size=85528
colorx_product() { [ "$(pm path --user 0 com.oplus.colorx 2>/dev/null)" = "package:$product_colorx" ]; }
# Spectrum's own /data/app code directory; only its dedicated lib/spectrum-colorx folder is written or removed.
spectrum_base() {
    path=$(pm path --user 0 dev.opd.spectrum 2>/dev/null) || return 1
    printf '%s\n' "$path" | grep -Eq '^package:/data/app/~~[A-Za-z0-9._=+-]+/dev\.opd\.spectrum-[A-Za-z0-9._=+-]+/base\.apk$' || return 1
    [ "$(printf '%s\n' "$path" | wc -l | tr -d ' ')" = 1 ] || return 1
    printf '%s\n' "${path#package:}"
}
# Spectrum base and every existing component down to the dedicated copy must be real, not symlinked.
product_base_ok() {
    [ -n "${1-}" ] || return 1
    pbase_check=$1
    [ -f "$pbase_check" ] && [ ! -L "$pbase_check" ] || return 1
    pdir_check=${pbase_check%/base.apk}
    [ -d "$pdir_check" ] && [ ! -L "$pdir_check" ] || return 1
    for part in lib lib/spectrum-colorx lib/spectrum-colorx/arm64-v8a lib/spectrum-colorx/.new lib/spectrum-colorx/.old; do
        checked=$pdir_check/$part
        if [ -e "$checked" ] || [ -L "$checked" ]; then [ -d "$checked" ] && [ ! -L "$checked" ] || return 1; fi
    done
}
product_cleanup_stage() {
    [ -n "${pstage-}" ] && [ -n "${proot-}" ] && [ -n "${pbase-}" ] && [ "$pstage" = "$proot/.new" ] &&
        [ "$proot" = "${pbase%/base.apk}/lib/spectrum-colorx" ] || return 0
    product_base_ok "$pbase" || return 0
    [ ! -L "$pstage" ] || return 0
    rm -rf "$pstage"
}
product_cleanup_root() {
    [ -n "${proot-}" ] && [ -n "${pbase-}" ] && [ "$proot" = "${pbase%/base.apk}/lib/spectrum-colorx" ] || return 0
    product_base_ok "$pbase" || return 0
    [ ! -L "$proot" ] || return 0
    rm -rf "$proot"
}
product_log() { [ -n "${1-}" ] && logged system_server | grep -Fxm1 "ColorX product ready $1" >/dev/null; }
product_sha_checked=0
product_sha_value=
product_source_ok() {
    if [ "$product_sha_checked" = 0 ]; then
        product_sha_checked=1
        product_sha_value=$(sha256sum "$product_colorx" 2>/dev/null | awk '{print $1}')
    fi
    [ "$product_sha_value" = "$product_colorx_sha" ]
}
product_libs() {
    pdir=$1
    [ -n "$pdir" ] && [ -d "$pdir" ] && [ ! -L "$pdir" ] || return 1
    for so in libcolorx.so libcolorx-loader.so libMotionEngine_colorx.so libMotionEngineVk_colorx.so libgisbridge.so libtensorflowlite_c.so; do
        [ -f "$pdir/$so" ] && [ ! -L "$pdir/$so" ] && [ -s "$pdir/$so" ] || return 1
    done
    [ "$(ls "$pdir"/*.so 2>/dev/null | wc -l | tr -d ' ')" = 6 ] || return 1
    [ "$(wc -c < "$pdir/libcolorx-loader.so" | tr -d ' ')" = "$product_loader_size" ]
}
product_copy_valid() {
    pdir=$1
    product_libs "$pdir" || return 1
    [ -f "$pdir/fingerprint" ] && [ ! -L "$pdir/fingerprint" ] && [ -s "$pdir/fingerprint" ] &&
        [ "$(cat "$pdir/fingerprint" 2>/dev/null)" = "$(getprop ro.build.fingerprint)" ] || return 1
    for app in $apps; do grep -qF "[$app]" "$pdir/libcolorx-loader.so" 2>/dev/null || return 1; done
}
# Builds the complete six-library copy under Spectrum's own code directory from the read-only product APK, swapping atomically.
product_copy() {
    product_base_ok "$pbase" || return 1
    pstage=$proot/.new
    product_cleanup_stage
    mkdir -p "$pstage" || { product_cleanup_stage; return 1; }
    cat > "$pstage/libcolorx-loader.so" || { product_cleanup_stage; return 1; }
    [ "$(wc -c < "$pstage/libcolorx-loader.so" 2>/dev/null | tr -d ' ')" = "$product_loader_size" ] || { product_cleanup_stage; return 1; }
    for app in $apps; do grep -qF "[$app]" "$pstage/libcolorx-loader.so" || { product_cleanup_stage; return 1; }; done
    full=0
    if ! product_libs "$pcopy" || [ ! -f "$pcopy/fingerprint" ] || [ -L "$pcopy/fingerprint" ] || [ ! -s "$pcopy/fingerprint" ] || [ "$(cat "$pcopy/fingerprint" 2>/dev/null)" != "$(getprop ro.build.fingerprint)" ]; then full=1; fi
    if [ "$full" = 1 ]; then
        unzip -qo "$product_colorx" 'lib/arm64-v8a/*' -x "lib/arm64-v8a/libcolorx-loader.so" -d "$pstage" || { product_cleanup_stage; return 1; }
        mv "$pstage/lib/arm64-v8a/"*.so "$pstage" || { product_cleanup_stage; return 1; }
        rm -r "$pstage/lib" || { product_cleanup_stage; return 1; }
        product_libs "$pstage" || { product_cleanup_stage; return 1; }
        patch_colorx_lib "$pstage/libcolorx.so" || { product_cleanup_stage; return 1; }
        fp=$(getprop ro.build.fingerprint) || { product_cleanup_stage; return 1; }
        [ -n "$fp" ] || { product_cleanup_stage; return 1; }
        printf '%s\n' "$fp" > "$pstage/fingerprint" || { product_cleanup_stage; return 1; }
        mkdir -p "$proot" || { product_cleanup_stage; return 1; }
        chown -R system:system "$pstage" && chmod 755 "$pstage" && chmod 644 "$pstage"/*.so "$pstage/fingerprint" &&
            chown system:system "$proot" && chmod 755 "$proot" &&
            chcon -R "$(stat -c %C "$pbase")" "$pstage" && chcon "$(stat -c %C "$pbase")" "$proot" ||
            { product_cleanup_stage; return 1; }
        pold=$proot/.old
        [ ! -L "$pold" ] && rm -rf "$pold" || { product_cleanup_stage; return 1; }
        if [ -d "$pcopy" ]; then
            [ ! -L "$pcopy" ] && mv "$pcopy" "$pold" || { product_cleanup_stage; return 1; }
        fi
        if ! mv "$pstage" "$pcopy"; then
            [ ! -d "$pold" ] || mv "$pold" "$pcopy"
            product_cleanup_stage
            return 1
        fi
        rm -rf "$pold"
    else
        chown system:system "$pstage/libcolorx-loader.so" && chmod 644 "$pstage/libcolorx-loader.so" &&
            chcon "$(stat -c %C "$pbase")" "$pstage/libcolorx-loader.so" || { product_cleanup_stage; return 1; }
        mv "$pstage/libcolorx-loader.so" "$pcopy/libcolorx-loader.so" || { product_cleanup_stage; return 1; }
        product_cleanup_stage
    fi
}
# Patch one engine's 300-byte Free Fire settings block in place.
patch_colorx_lib() {
    at=$(grep -abo '"version": "20250703"' "$1" | cut -d: -f1)
    case "$at" in ''|*[!0-9]*) return 1 ;; esac
    dd if="$1" bs=1 skip="$at" count=300 2>/dev/null | sed 's/"UnityGfx|UnityGfxDeviceW"/"^(?!RenderThread$).+"    /; s/"scenes"/"scenez"/' > "$1.text" || return 1
    if [ "$(wc -c < "$1.text")" -ne 300 ] || ! grep -qF '"^(?!RenderThread$).+"' "$1.text" || ! grep -qF '"scenez"' "$1.text"; then rm -f "$1.text"; return 1; fi
    dd if="$1.text" of="$1" bs=1 seek="$at" conv=notrunc 2>/dev/null && rm -f "$1.text" || { rm -f "$1.text"; return 1; }
}
# A copy of ColorX's libraries for $apps, moved in whole because a running app may have the old one open. The loader with their names arrives on
# stdin. In the engine only Free Fire's settings change: any thread may draw except Android's own, and the list of that game's scenes is ignored.
frame_copy() {
    stage=$engine/lib/.new; rm -rf "$stage"; mkdir "$stage" && cat > "$stage/libcolorx-loader.so" || return 1
    for app in $apps; do grep -qF "[$app]" "$stage/libcolorx-loader.so" || return 1; done
    if [ ! -d "$copy" ]; then
        unzip -qo "$engine/base.apk" 'lib/arm64-v8a/*' -x "lib/arm64-v8a/libcolorx-loader.so" -d "$stage" && mv "$stage/lib/arm64-v8a/"*.so "$stage" && rm -r "$stage/lib" || return 1
        patch_colorx_lib "$stage/libcolorx.so" || return 1
    fi
    chown -R system:system "$stage" && chmod 755 "$stage" && chmod 644 "$stage"/*.so && chcon -R "$(stat -c %C "$engine/base.apk")" "$stage" || return 1
    if [ -d "$copy" ]; then mv "$stage/libcolorx-loader.so" "$copy/libcolorx-loader.so" && rmdir "$stage"; else mv "$stage" "$copy"; fi
}
scene=/data/oplus/os/effecttouch/sys_touch_scene_config.xml
pen_reboot=/data/adb/spectrum-pen-reboot
proc_start() { sed 's/.*) //' "/proc/$1/stat" 2>/dev/null | awk '{print $20}'; }
# Identifies the running system_server instance across both hard and soft reboots (kernel boot_id alone survives soft reboot).
system_token() {
    pid=$(process system_server) || return 1
    boot=$(boot_id 2>/dev/null) || boot=
    printf '%s:%s:%s\n' "$boot" "$pid" "$(proc_start "$pid")"
}
pen_reboot_pending() {
    [ -f "$pen_reboot" ] || return 1
    now=$(system_token) || return 1
    IFS= read -r saved_token < "$pen_reboot" 2>/dev/null && [ "$saved_token" = "$now" ]
}
# 0=enabled, 1=absent, 2=query error/unexpected output, 3=disabled (never treated as absent).
pen_service() {
    out=$(pm query-services --user 0 --components -n "$1" 2>&1) || return 2
    case "$out" in
        "$1"|"$2") return 0 ;;
        'No services found')
            all=$(pm query-services --user 0 --components --query-flags 512 -n "$1" 2>&1) || return 2
            case "$all" in
                'No services found') return 1 ;;
                "$1"|"$2") return 3 ;;
                *) return 2 ;;
            esac ;;
        *) return 2 ;;
    esac
}
themes=com.heytap.themestore
finder=com.heytap.quicksearchbox
manual=com.coloros.operationManual
aisearch=com.oplus.dmp
updater=com.oplus.ota
stdsp=com.oplus.stdsp
stdsp_receiver=com.oplus.stdsp/com.oplus.cloud.cloudscan.stdspcore.PackageVerifyReceiver
frro=/data/resource-cache
# Android deletes the shell's own overlays when it starts, so these belong to "android" (KoreanOverlay.java).
spectrum_apk() { pm path dev.opd.spectrum | sed -n '1s/^package://p'; }
korean() {
    apk=$(spectrum_apk)
    CLASSPATH=$apk app_process /system/bin dev.opd.spectrum.KoreanOverlay "$@" >/dev/null 2>&1
}
koreans() { cmd overlay list | sed -n "s/^$1 android:spectrum\.ko\.//p"; }
vector_apk=/data/adb/modules/zygisk_vector/daemon.apk # A zip that waits for the restart has none yet.
vector() { [ -e "$vector_apk" ] && /system/bin/app_process -Djava.class.path=$vector_apk /system/bin --nice-name=VectorCli org.matrix.vector.daemon.Cli "$@" 2>/dev/null; }
targets='system com.android.systemui com.android.launcher com.google.android.googlequicksearchbox'
# Everything scopeadd may add: META-INF/xposed/scope.list.
addable='system com.android.bluetooth com.android.incallui com.android.contacts com.android.mms com.android.settings com.oplus.wirelesssettings com.android.systemui com.android.launcher com.google.android.googlequicksearchbox com.netflix.mediaclient com.coloros.assistantscreen com.heytap.mydevices com.heytap.themestore com.heytap.quicksearchbox com.oplus.dmp com.oplus.ovoicemanager.wakeup com.oplus.aimemory com.coloros.operationManual com.coloros.gallery3d com.coloros.smartsidebar com.oplus.cosa com.oplus.notificationmanager com.oplus.battery'
# Whether Vector answered: a table, or this line while Spectrum has no target at all.
answered() { case "$1" in *APP_PACKAGE*|*'No records found.'*) ;; *) return 1 ;; esac; }
# "unknown", or the hook targets Vector doesn't list for Spectrum.
missing_targets() {
    list=${1-$(vector scope ls dev.opd.spectrum)}
    answered "$list" || { echo unknown; return; }
    for target in $targets; do echo "$list" | grep -q "^$target " || echo "$target"; done
}
# ColorOS only hands a held power button to the assistant while its own switch is on.
wakeup() {
    current=$(settings get secure speech_assist_power_wakeup)
    old=$(getprop persist.spectrum.google.wakeup)
    if [ "$1" = 1 ]; then
        [ "$current" = 1 ] && return
        [ -n "$old" ] || setprop persist.spectrum.google.wakeup "$current"
        settings put secure speech_assist_power_wakeup 1
        [ "$(settings get secure speech_assist_power_wakeup)" = 1 ] || exit 37
    elif [ -n "$old" ]; then
        case "$old" in
            [0-9]) settings put secure speech_assist_power_wakeup "$old" ;;
            *) settings delete secure speech_assist_power_wakeup >/dev/null ;;
        esac
        setprop persist.spectrum.google.wakeup ''
    fi
}
# Android dims Google's touch-through scroll translation to 80% unless it may draw a system overlay.
opaque() {
    mode=default; [ "$1" = 1 ] && mode=allow
    cmd appops set --user 0 com.google.android.googlequicksearchbox SYSTEM_APPLICATION_OVERLAY "$mode" >/dev/null
}
# Whether SystemUI runs without hooks after repeated crashes, from its own folder (CrashGuard.java).
# Android hides the folders of other apps from an app, and its root shell too. Those of init's view are all there.
device_data=/proc/1/root/data/user_de/0
guard=$device_data/com.android.systemui/spectrum_guard
guards() {
    sed -nE '1s#^/[^ ]+ [0-9]+$#paused=systemui#p; 1s#^retry [0-9]+$#retry=systemui#p' "$guard" 2>/dev/null || :
}
netflix=com.netflix.mediaclient
panel=com.coloros.assistantscreen
devices=com.heytap.mydevices
voice=com.oplus.ovoicemanager.wakeup
wireless=com.oplus.wirelesssettings # Also a target of the codec hooks, so it is never removed.
# Vector's list, asked for once per action at most: "require" keeps it, and the app gives it along during many changes.
listed() { if [ -n "$known_list" ]; then printf '%s\n' "$known_list"; else vector scope ls dev.opd.spectrum; fi; }
vector_target() {
    if [ "$overview" = 1 ]; then
        [ -n "$scope_list" ] || exit 38
        printf '%s\n' "$scope_list" | grep -q "^$1 "
    else
        listed | grep -q "^$1 "
    fi
}
# Vector says it is no target, or isn't there. No answer isn't a no.
untargeted() {
    [ -e "$vector_apk" ] || return 0
    if [ "$overview" = 1 ]; then list=$scope_list; else list=$(vector scope ls dev.opd.spectrum) || list=; fi
    answered "$list" && ! printf '%s\n' "$list" | grep -q "^$1 "
}
# Refuses an action before it changes anything while an installed app from $need (HookTargets.java) is no target;
# the user has to agree to those first. Only "system", the basic target, is added without asking.
require() {
    list=$(listed) || list=
    # Saved now, an option would look on without doing anything. Only the Korean texts and a refresh rate work without a hook.
    answered "$list" || case "$1" in koreanset|rate) return 0 ;; *) exit 89 ;; esac
    known_list=$list
    base=; missing=
    for target in $need; do
        if printf '%s\n' "$list" | grep -q "^$target "; then continue; fi
        if [ "$target" = system ]; then base=1
        elif pm path "$target" >/dev/null 2>&1; then missing="$missing $target"; fi
    done
    if [ -n "$missing" ]; then echo "missing${base:+ system}$missing"; exit 38; fi
    # A mere check changes nothing.
    [ -z "$base" ] || [ "$1" = scopecheck ] || vector scope add dev.opd.spectrum system/0 >/dev/null || :
}
# Whether Google's app has the Discover page.
discover() {
    cmd package query-services --components --user 0 -a com.android.launcher3.WINDOW_OVERLAY -d app://com.android.launcher \
        -p com.google.android.googlequicksearchbox | grep -q '^com.google.android.googlequicksearchbox/'
}
# The page left of home, as LeftPage.java reads it: which one, then ColorOS's own switch. The property is from older versions.
left_choice() {
    page=$(settings --user 0 get secure spectrum_left_page) || exit 63
    case "$page" in
        google) ;;
        null) page=$(getprop persist.spectrum.leftpage); case "$page" in google|none) ;; *) page=stock ;; esac ;;
        *) page=stock ;;
    esac
}
# On another ROM than the Chinese one, whose launcher has a choice of its own: 0 none, 1 Shelf, 2 Discover. Shelf also needs $shelf.
global() { case "$(getprop ro.build.display.id)" in ''|*'(CN'*) return 1 ;; esac; }
# EX already binds the panel: read its existing grant or the system BIND_APPWIDGET grant without changing anything.
panel_bind() {
    dumpsys appwidget 2>/dev/null | tr -d '\r' | awk -v pkg="package=$panel" '$2 == "user=0" && $3 == pkg { found = 1 } END { exit !found }' && return 0
    dumpsys package "$panel" 2>/dev/null | tr -d '\r' | grep -Eq '^[[:space:]]*android\.permission\.BIND_APPWIDGET: granted=true[[:space:]]*$'
}
# On the global ROM ColorOS keeps the gesture-bar switch in Settings (on when unset).
global_cts() {
    case "$(settings --user 0 get secure circle_to_search_enable_navi)" in 0) echo 0 ;; *) echo 1 ;; esac
}
shelf=assistant_screen_type_left_enable
global_page() {
    page=$(settings --user 0 get secure assistant_screen_type) || exit 63
    case "$page" in
        1) if [ "$(settings --user 0 get secure $shelf)" = 1 ]; then page=stock; else page=none; fi ;;
        2|null|'') page=google ;;
        *) page=none ;;
    esac
}
left_page() {
    if global; then global_page; else left_choice; fi
    switch=$(settings --user 0 get secure disable_assistant_screen) || exit 63
    case "$switch" in 0|null|'') ;; *) page=none ;; esac
}
# Larger home screens need the hook. Without it, as after a normal restart, the launcher squeezes them into 6x4 for good and deletes what
# has no room. So a copy of both is kept, "big" and "stock" (6x4), and the one that fits is put in place while the launcher is frozen.
homes=/data/adb/spectrum-home
home=$device_data/com.android.launcher
switches=com.android.launcher_unique_shared_prefs.xml
home_files='databases/launcher.db databases/launcher.db-journal shared_prefs/com.android.launcher_unique_shared_prefs.xml shared_prefs/com.android.launcher3.prefs.xml'
boot_id() { cat /proc/sys/kernel/random/boot_id; }
home_size() { echo "$(settings get system layout_cellcount_x) $(settings get system layout_cellcount_y)"; }
big_home() { case "$(home_size)" in '6 4'|'4 6'|' '|*null*) return 1 ;; esac; }
freeze() { for pid in $(pidof com.android.launcher); do kill -"${1:-STOP}" "$pid"; done; }
# Keeps the home as it is now. The launcher goes on.
home_copy() { freeze; copied=; home_save "$1" || copied=no; freeze CONT; [ -z "$copied" ]; }
# Puts home $2 in place of the present one, which is kept as $1. The launcher only ends if there was something to change.
home_swap() {
    freeze
    if ! home_save "$1"; then freeze CONT; return 1; fi
    swapped=; home_load "$2" "$1" || { swapped=no; home_load "$1" "$1"; }
    am force-stop com.android.launcher
    [ -z "$swapped" ]
}
# settings itself may not write to a file in /data/adb.
home_save() {
    rm -rf "${homes:?}/new"; mkdir -p "$homes/new" && chmod 700 "$homes" || return 1
    for file in $home_files; do
        if [ -f "$home/$file" ]; then cat "$home/$file"; fi > "$homes/new/${file##*/}" || return 1
    done
    [ -s "$homes/new/launcher.db" ] && echo "$(settings get secure launcher_layout_parameter)" > "$homes/new/layout" && home_size > "$homes/new/size" &&
        boot_id > "$homes/new/boot" && rm -rf "${homes:?}/$1" && mv "$homes/new" "$homes/$1"
}
restore_setting() { if [ "$3" = null ]; then settings delete "$1" "$2" >/dev/null; else settings put "$1" "$2" "$3"; fi; }
# The launcher keeps its switches in the same file as the layout. Home $1 gets those of home $2, which was in use last.
home_prefs() {
    awk '/^ *<boolean name="(is|enable)_/ { split($0, part, "\""); name=part[2] } !/^ *<boolean name="(is|enable)_/ { name="" }
        NR == FNR { if (name != "") now[name]=$0; next }
        name in now { print now[name]; delete now[name]; next }
        /^<\/map>/ { for (name in now) print now[name] }
        { print }' "$homes/$2/$switches" "$homes/$1/$switches" > "$homes/switches" && grep -q '^</map>' "$homes/switches" &&
        cat "$homes/switches" > "$homes/$1/$switches"
    rm -f "$homes/switches"
}
home_load() {
    [ -s "$homes/$1/launcher.db" ] && read -r x y < "$homes/$1/size" || return 1
    home_prefs "$1" "$2"
    for file in $home_files; do
        [ ! -f "$home/$file" ] || cat "$homes/$1/${file##*/}" > "$home/$file" || return 1
    done
    restore_setting system layout_cellcount_x "$x" && restore_setting system layout_cellcount_y "$y" &&
        restore_setting secure launcher_layout_parameter "$(cat "$homes/$1/layout")" && boot_id > "$homes/$1/boot"
}
# A small home since this very start is the user's choice, so an older big one must not come back.
drop_big() { [ ! -d "$homes/big" ] || [ "$(cat "$homes/big/boot")" != "$(boot_id)" ] || rm -rf "${homes:?}/big"; }
home_out() {
    if ! big_home; then drop_big; return; fi
    # Without a 6x4 copy the launcher makes one from the big home, as it always did.
    if [ -d "$homes/stock" ]; then home_swap big stock; else home_copy big; fi || return 1
    echo out > "$homes/big/boot"
}
# Without the hook of the global edition Google switches its Quick Share tile off, and quick settings drop it.
share=com.google.android.gms/.nearby.sharing.SharingTileService
tiles() { settings get secure sysui_qs_tiles; }
tiles_save() { # "wait" while the tile is still to come back.
    now=$(tiles)
    case "$now" in *"custom($share)"*) mkdir -p "$homes" && chmod 700 "$homes" && { boot_id; echo "$now"; } > "$homes/tiles"; return ;; esac
    [ -f "$homes/tiles" ] || return 0
    if [ "$(sed -n 1p "$homes/tiles")" = "$(boot_id)" ]; then rm -f "$homes/tiles"; return; fi # Removed by the user.
    echo wait
}
tiles_back() {
    [ "$(tiles_save)" = wait ] && [ "$(getprop persist.spectrum.google.global)" = 1 ] || return 0
    cmd package query-services --components --user 0 -a android.service.quicksettings.action.QS_TILE -p com.google.android.gms |
        grep -q 'SharingTileService$' || { echo wait; return; }
    old=$(sed -n 2p "$homes/tiles")
    if [ "$(echo "$old" | sed "s|,custom($share)||; s|^custom($share),||")" = "$(tiles)" ]; then
        cmd statusbar set-tiles "$old" >/dev/null || : # In its old place.
        sleep 1
    fi
    case "$(tiles)" in *"custom($share)"*) ;; *) cmd statusbar add-tile "$share" >/dev/null; sleep 1 ;; esac
    tiles_save
}
# Sets property $1 to $2 and confirms the readback matches.
set_prop() { setprop "$1" "$2" && [ "$(getprop "$1")" = "$2" ]; }
# Toggles a 0/1 property (0 clears, 1 sets "1"), exiting $3 on invalid input or failed write.
bool_set() {
    case "$2" in 0) new= ;; 1) new=1 ;; *) exit "$3" ;; esac
    set_prop "$1" "$new" || exit "$3"
}
# Prints "on"/"off" for property $1 and the matching hook ready line $3 from process $2.
# When $4 is set, exits $4 if getprop fails.
hook_toggle_status() {
    if [ -n "${4-}" ]; then val=$(getprop "$1") || exit "$4"
    else val=$(getprop "$1") || val=; fi
    if [ "$val" = 1 ]; then echo on; else echo off; fi
    logged "$2" | grep -xm1 "$3" || :
}
# Validates 1..($2+1) unique 12-hex tokens in $1 (max extra commas $2).
hex_tokens() {
    printf '%s\n' "$1" | grep -Eq "^[0-9a-f]{12}(,[0-9a-f]{12}){0,$2}\$" || return 1
    [ "$(printf '%s\n' "$1" | tr ',' '\n' | sort -u | wc -l)" -eq "$(printf '%s\n' "$1" | tr ',' '\n' | wc -l)" ]
}
tool() {
case "$1" in
    # --- Backup, Scope & Diagnostics ---
    saved)
        # For the settings file. The trusted Wi-Fi list, BT phone hashes and the enrolled voice stay on the device.
        # getprop is sorted, so reaching ro.* proves the list is whole; the app refuses a report without "end".
        left_page
        printf '[persist.spectrum.leftpage]: [%s]\n' "$page"
        skip=
        if global; then
            skip='/^\[persist\.spectrum\.google\.cts\]/d; '
            printf '[persist.spectrum.google.cts]: [%s]\n' "$(global_cts)"
        fi
        if untargeted com.android.bluetooth; then # See codecs.
            skip="$skip"'/^\[persist\.spectrum\.bt\.ssc\]/d; /^\[persist\.spectrum\.bt\.l2hc\]/d; '
            printf '[persist.spectrum.bt.%s]: [0]\n' ssc l2hc
        fi
        getprop | sed -n "$skip"'/^\[persist\.spectrum\.leftpage\]/d; /^\[persist\.spectrum\.wifi\.unlock\]/d; /^\[persist\.spectrum\.bt\.phone\]/d; /^\[persist\.spectrum\.wakeword\]/d; /^\[persist\.spectrum\./p; s/^\[ro\.build\.display\.id\].*/end/p'
        ;;
    diagnose)
        # For a report on GitHub, which is public: versions, and what this start's hook log says. An exception's own text could
        # quote a search or a file, so it only stays where it names code. The app takes no other lines.
        for ksud in /data/adb/ksud /data/adb/ksu/bin/ksud; do [ ! -x "$ksud" ] || break; done
        echo "KernelSU: $("$ksud" -V 2>/dev/null | head -n 1)"
        for part in 'Zygisk Next:zygisksu' 'Vector:zygisk_vector'; do
            module=/data/adb/modules/${part#*:}
            echo "${part%%:*}: $(sed -n 's/^version=//p' "$module/module.prop" 2>/dev/null | head -n 1)$([ ! -e "$module/disable" ] || echo ' (off)')"
        done
        cat /data/adb/lspd/log/modules_*.log 2>/dev/null | awk '
            function flush() { if (failed != "") print "failed " failed; failed="" }
            /^\[ / { flush() }
            /^\[ [^]]*\] dev\.opd\.spectrum: / {
                line=$0; sub(/^[^]]*\] dev\.opd\.spectrum: /, "", line); sub(/^Google: /, "", line)
                if ($0 ~ /^\[ [^]]* [EW]\// || line ~ /^[^:]*(not found|unavailable|missing|could not |no hooks in system)/) failed=line
                else if (line ~ /^([A-Za-z0-9 -]+ ready|(Bluetooth|Background|Theme Store): ready:.*|(Background|Theme Store) ready:.*|ready in system: [a-z ]*)$/) print "ready " line
                next
            }
            failed != "" && !/^\[ / && match($0, /^[A-Za-z0-9_.$]+(Exception|Error)/) && failed !~ / \(/ {
                name=substr($0, 1, RLENGTH); sub(/.*\./, "", name)
                failed=failed " (" (name ~ /^(NoSuch|ClassNotFound|NoClassDef)/ ? $0 : name) ")"
            }
            END { flush() }' | sed 's/\([0-9A-Fa-f][0-9A-Fa-f]:\)\{5\}[0-9A-Fa-f][0-9A-Fa-f]/(address)/g' | cut -c1-240 | awk '!seen[$0]++'
        ;;
    scopecheck) ;; # Only for require.
    scopelist) vector scope ls dev.opd.spectrum || : ;; # No answer: each change asks for itself.
    scopeadd)
        # The user agreed to these. Vector reports success even when it saved nothing, so they are read back.
        shift
        [ $# -gt 0 ] || exit 38
        for target; do
            case "$target" in ''|*[!A-Za-z0-9_.]*) exit 38 ;; esac
            case " $addable " in *" $target "*) ;; *) exit 38 ;; esac
            [ "$target" = system ] || pm path "$target" >/dev/null 2>&1 || exit 38
        done
        codecs=; case " $* " in *' com.android.bluetooth '*) if untargeted com.android.bluetooth; then codecs='ssc l2hc'; fi ;; esac
        for target; do set -- "$@" "$target/0"; shift; done
        vector scope add dev.opd.spectrum "$@" >/dev/null || exit 38
        vector modules enable dev.opd.spectrum >/dev/null || exit 38
        list=$(vector scope ls dev.opd.spectrum) || exit 38
        for target; do printf '%s\n' "$list" | grep -q "^${target%/0} " || exit 38; done
        # Unset would now start codecs that were shown as off.
        for key in $codecs; do [ -n "$(getprop persist.spectrum.bt.$key)" ] || setprop persist.spectrum.bt.$key 0; done
        ;;
    guardretry)
        [ "$(guards)" = paused=systemui ] || exit 0
        # Written in place, so SystemUI still owns it.
        [ ! -L "$guard" ] && echo "retry $(date +%s)000" > "$guard" && grep -q '^retry ' "$guard" || exit 69
        ;;
    uninstall)
        rm -f "$pen_reboot"
        # Later and on its own, because Android waits for the app's own thread (RemovalHooks.java) and ends the app.
        (sleep 1; pm uninstall dev.opd.spectrum) >/dev/null 2>&1 &
        ;;

    # --- Google & Global Integration ---
    google)
        if holders=$(cmd role get-role-holders --user 0 android.app.role.ASSISTANT); then
            printf '%s\n' "$holders" | grep -Fxq com.google.android.googlequicksearchbox && echo google || echo other
        elif [ "$overview" = 1 ]; then echo unknown
        else echo other; fi
        settings get global power_button_long_press
        echo "assistant=$(settings get secure assistant)"
        # Only the Google page needs these extra queries, not the dashboard.
        if [ "$2" = services ]; then
            for key in autofill_service credential_service_primary credential_service; do
                echo "$key=$(settings --user 0 get secure "$key" 2>/dev/null)"
            done
            # What bmgr says, without the second it takes to start each time.
            dumpsys backup 2>/dev/null | awk '
                /^Backup Manager is (enabled|disabled) / && !state { state=1; print "backup=Backup Manager currently " $4 }
                /^Available transports:/ { list=1 }
                list && $1=="*" { list=0; print "transport=" $2 }'
        fi
        for key in cts cornerassist hotword powerkey indicator guard global homepage hold delay area; do
            if [ "$key" = cts ] && global; then
                value=$(global_cts) || exit 37
            else
                value=$(getprop persist.spectrum.google.$key) || exit 37
            fi
            echo "[persist.spectrum.google.$key]: [$value]"
            case "$key" in hold|delay|area|homepage) continue ;; esac
            if [ "$(getprop persist.ember.google.$key)" = 1 ]; then echo "ember=$key"; fi
        done
        if [ "$overview" = 0 ]; then scope_list=$(vector scope ls dev.opd.spectrum) || scope_list=; fi
        echo "$scope_list" | grep -q '^com\.android\.settings ' || echo homepage=missing
        echo "missing=$(missing_targets "$scope_list" | tr '\n' ' ')"
        if global; then
            if ! answered "$scope_list"; then echo cts=unknown
            elif ! printf '%s\n' "$scope_list" | grep -q '^com\.android\.systemui ' || ! printf '%s\n' "$scope_list" | grep -q '^com\.android\.launcher '; then echo cts=missing
            elif logged com.android.systemui | grep -Fxq 'Circle to Search tuning ready' && logged com.android.launcher | grep -Fxq 'Circle to Search tuning ready'; then echo cts=ready
            else echo cts=reboot; fi
        fi
        guards
        # Which switches the hooks picked up when this boot's system_server started.
        if [ "$overview" = 1 ]; then
            printf '%s\n' "$system_ready" | sed -n 's/^ready in system: \([a-z ]*\)$/loaded=\1/p' | tail -n 1
        else
            cat /data/adb/lspd/log/modules_*.log 2>/dev/null | sed -n 's/.*dev\.opd\.spectrum: Google: ready in system: \([a-z ]*\)$/loaded=\1/p' | tail -n 1
        fi
        ;;
    gset)
        # codecLab Vector module switches; the hooks read them when each process starts.
        case "$2:$3" in
            cts:[01]|cornerassist:[01]|hotword:[01]|powerkey:[01]|indicator:[01]|guard:[01]|global:[01]) ;;
            homepage:1) vector_target com.android.settings || exit 38 ;;
            homepage:0) ;;
            hold:0|hold:1[5-9]0|hold:[2-9][0-9]0|hold:1000|delay:0|delay:[1-9]0|delay:[1-4][0-9]0|delay:500|area:[0-9]|area:1[0-6]) ;;
            *) exit 37 ;;
        esac
        key=persist.spectrum.google.$2
        if [ "$2" = cts ] && global; then
            settings --user 0 put secure circle_to_search_enable_navi "$3" >/dev/null || exit 37
            [ "$(global_cts)" = "$3" ] || exit 37
            exit 0
        fi
        if [ "$2" = cts ]; then old=$(getprop "$key") || exit 37; fi
        set_prop "$key" "$3" || exit 37
        case "$2" in
            powerkey) wakeup "$3" ;;
            cts)
                # Uninstall already cleared the app op. Never require a missing app to turn the gesture off.
                if [ "$3" = 0 ] && ! pm path --user 0 com.google.android.googlequicksearchbox >/dev/null 2>&1; then exit 0; fi
                if ! opaque "$3"; then
                    set_prop "$key" "$old" || exit 15
                    exit 37
                fi ;;
            homepage) am kill com.android.settings ;;
        esac
        ;;
    globalsearch)
        settings --user 0 get secure search_global_search_activity || exit 95
        ;;
    globalsearchset)
        case "$2" in
            default)
                settings --user 0 delete secure search_global_search_activity >/dev/null || exit 97
                [ "$(settings --user 0 get secure search_global_search_activity)" = null ] || exit 97
                ;;
            */*)
                settings --user 0 put secure search_global_search_activity "$2" || exit 97
                [ "$(settings --user 0 get secure search_global_search_activity)" = "$2" ] || exit 97
                ;;
            *) exit 95 ;;
        esac
        ;;
    localeregion)
        apk=$(spectrum_apk)
        [ -n "$apk" ] || exit 95
        tags=$(timeout 8 env CLASSPATH="$apk" app_process /system/bin dev.opd.spectrum.LocaleRegion read 2>/dev/null) || exit 95
        [ -n "$tags" ] || exit 95
        printf '%s\n%s\n' "$tags" "$(getprop persist.spectrum.locale)"
        ;;
    localeregionset)
        apk=$(spectrum_apk)
        [ -n "$apk" ] || exit 95
        prev_region=$(getprop persist.sys.oplus.region)
        case "$2" in
            set)
                [ -n "$3" ] && [ -n "$4" ] || exit 95
                # Keep ColorOS's region property aligned so opening Settings > Language & region does not revert the locale.
                set_prop persist.sys.oplus.region "$4" || exit 97
                after=$(timeout 8 env CLASSPATH="$apk" app_process /system/bin dev.opd.spectrum.LocaleRegion set "$3" 2>/dev/null)
                if [ $? -ne 0 ] || [ "$after" != "$3" ]; then
                    [ -z "$prev_region" ] || setprop persist.sys.oplus.region "$prev_region" 2>/dev/null
                    exit 97
                fi
                if [ -n "$5" ]; then
                    setprop persist.spectrum.locale "$5" || exit 97
                fi
                if [ -z "$(getprop persist.spectrum.locale.region)" ] && [ -n "$prev_region" ]; then
                    setprop persist.spectrum.locale.region "$prev_region" || exit 97
                fi
                ;;
            restore)
                [ -n "$3" ] || exit 95
                orig_region=$(getprop persist.spectrum.locale.region)
                [ -n "$orig_region" ] || orig_region="$4"
                if [ -n "$orig_region" ]; then
                    set_prop persist.sys.oplus.region "$orig_region" || exit 97
                fi
                after=$(timeout 8 env CLASSPATH="$apk" app_process /system/bin dev.opd.spectrum.LocaleRegion set "$3" 2>/dev/null)
                if [ $? -ne 0 ] || [ "$after" != "$3" ]; then
                    [ -z "$prev_region" ] || setprop persist.sys.oplus.region "$prev_region" 2>/dev/null
                    exit 97
                fi
                setprop persist.spectrum.locale '' || exit 97
                setprop persist.spectrum.locale.region '' || exit 97
                ;;
            *) exit 95 ;;
        esac
        ;;
    korean)
        overlays=$(cmd overlay list) || exit 58
        if printf '%s\n' "$overlays" | grep -q '^\[x\] android:spectrum\.ko\.'; then echo on; else echo off; fi
        case "$(getprop persist.spectrum.searchbox)" in
            1*s*) echo search ;; # Left out by the user, so nothing is missing.
            1*) { [ "$overview" = 1 ] && [ -z "$scope_list" ]; } || ! vector_target "$finder" || echo search ;;
        esac
        ;;
    koreanset)
        failed=
        case "$2" in
            0) ;;
            1|1s|1w|1sw) # The list of the chosen apps arrives on stdin; the letters are the hooks left out (KoreanApps).
                list=$(mktemp) && cat > "$list" || exit 58 # Too long for an argument: printf isn't built into the pad's shell.
                chosen=$(sed -n 's/^@//p' "$list")
                [ -n "$chosen" ] && korean on $(pm list packages | sed 's/^package://') < "$list" && [ -n "$(koreans '\[x\]')" ] || failed=1
                rm -f "${list:?}"
                [ -n "$chosen" ] || exit 58 # Without a list every app would count as left out.
                left=
                for name in $(koreans '...'); do printf '%s\n' "$chosen" | grep -Fxq "${name%.part[0-9]*}" || left="$left $name"; done
                if [ -n "$left" ]; then
                    korean off $left || failed=1
                    for name in $left; do rm -f "${frro:?}"/*android-spectrum.ko."${name:?}"-*; done
                fi
                [ "$(koreans '\[x\]')" = "$(koreans '...')" ] || failed=1
                ;;
            *) exit 58 ;;
        esac
        if [ "$2" = 0 ] || [ -n "$failed" ]; then
            korean off $(koreans '...') && [ -z "$(koreans '...')" ] || failed=1
            # Android leaves their files behind.
            rm -f "$frro"/*android-spectrum.ko.*
        fi
        # The search app also has Chinese outside its resources; a hook replaces that when the app starts.
        new=
        if [ "$2" != 0 ] && [ -z "$failed" ]; then new=$2; fi
        setprop persist.spectrum.searchbox "$new" || failed=1
        # These keep running with the old text.
        am kill com.android.settings # Not while it is on screen: its own Spectrum page reopens what is open.
        for app in com.android.launcher "$panel" "$finder" "$aisearch" "$manual" com.oppo.quicksearchbox; do am force-stop "$app"; done
        [ -z "$failed" ] || exit 58
        ;;
    wakeword)
        val=$(getprop persist.spectrum.wakeword) || exit 62
        case "$val" in
            1) printf 'on\nlearned\n' ;;
            0) printf 'off\nlearned\n' ;;
            *) echo off ;;
        esac
        ;;
    wakewordset)
        # OPPO's own screen-off wake word, opened as Google by WakeWordHooks.java. The voice stays in OPPO's app.
        # 1 = learned and on, 0 = learned and off (do nothing), empty = nothing learned (stock).
        case "$2" in
            train|stop|forget) ;;
            on) # Spectrum asks for this once a lesson has succeeded.
                set_prop persist.spectrum.wakeword 1 || exit 62
                exit 0
                ;;
            enable)
                case "$(getprop persist.spectrum.wakeword)" in 0|1) ;; *) exit 73 ;; esac
                vector_target "$voice" || exit 38
                set_prop persist.spectrum.wakeword 1 || exit 62
                exit 0
                ;;
            disable)
                case "$(getprop persist.spectrum.wakeword)" in
                    0|1) set_prop persist.spectrum.wakeword 0 || exit 62 ;;
                esac
                exit 0
                ;;
            clear) # A lesson has begun, so the old voice is gone. Only "on" brings one back.
                set_prop persist.spectrum.wakeword '' || exit 62
                exit 0
                ;;
            *) exit 62 ;;
        esac
        vector_target "$voice" || exit 38
        logged "$voice" | grep -q '^Wake word ready$' || am force-stop "$voice"
        am start-foreground-service -n "$voice/.train.OVoiceTrainService" -a dev.opd.spectrum.WAKE_WORD --es do "$2" >/dev/null || exit 62
        if [ "$2" = forget ]; then
            set_prop persist.spectrum.wakeword '' || exit 62
        fi
        [ "$2" = train ] || exit 0
        # Google's own listener hears the lesson too and would open Gemini over it, so it is muted until the lesson ends.
        # shortcut: a soft reboot within the lesson leaves it muted; the next lesson restores it.
        op="com.google.android.googlequicksearchbox RECORD_AUDIO_HOTWORD"
        cmd appops get $op | grep -qE 'HOTWORD: (allow|ignore)' || exit 0
        cmd appops set $op ignore
        (
            n=0
            while [ $n -lt 65 ] && sleep 2 && dumpsys activity services "$voice" | grep -q OVoiceTrainService; do n=$((n + 1)); done
            cmd appops set $op allow
        ) </dev/null >/dev/null 2>&1 &
        ;;

    # --- Default Links ---
    picker) hook_toggle_status persist.spectrum.filepicker system_server 'File picker ready' ;;
    pickerset) bool_set persist.spectrum.filepicker "$2" 55 ;;
    browser) hook_toggle_status persist.spectrum.browser system_server 'Browser links ready' 60 ;;
    browserset) bool_set persist.spectrum.browser "$2" 60 ;;
    market) hook_toggle_status persist.spectrum.market system_server 'Play links ready' 61 ;;
    marketset) bool_set persist.spectrum.market "$2" 61 ;;

    # --- Launcher & Home ---
    leftpage)
        left_page
        echo "$page"
        [ "$page" = google ] || exit 0
        if global; then exit 0; fi # No hook in between.
        if vector_target com.android.launcher; then
            logged com.android.launcher | grep -E '^Left page (google|attached|stock)$' | tail -n 1
        else
            echo missing
        fi
        ;;
    leftset)
        left_choice
        old=$page; new=$2; off=0
        case "$2" in
            stock) ;;
            google)
                discover || exit 64
                vector_target com.android.launcher || exit 38 ;;
            none) off=1; new=$old; [ "$new" = google ] || new=stock ;; # The choice stays for when the page is on again.
            *) exit 63 ;;
        esac
        # The choice first: the launcher acts on the switch at once.
        settings --user 0 put secure spectrum_left_page "$new" && settings --user 0 put secure disable_assistant_screen "$off" || exit 63
        setprop persist.spectrum.leftpage ''
        left_page
        [ "$page" = "$2" ] || exit 63
        # The launcher can only change the page's owner when it starts. On and off apply at once.
        [ "$off" = 1 ] || [ "$old" = "$new" ] || am force-stop --user 0 com.android.launcher || exit 63
        ;;
    shelfset) # The same for the global launcher, which shows the page at once.
        global || exit 63
        case "$2" in stock) new=1 ;; google) discover || exit 64; new=2 ;; none) new=0 ;; *) exit 63 ;; esac
        old=$(getprop persist.spectrum.shelf)
        if [ "$new" = 1 ]; then
            enabled=$(settings --user 0 get secure $shelf) || exit 63
            [ "$enabled" = 1 ] || { setprop persist.spectrum.shelf "$enabled" && settings --user 0 put secure $shelf 1; } || exit 63
        elif [ -n "$old" ]; then
            restore_setting secure $shelf "$old" && setprop persist.spectrum.shelf '' || exit 63
        fi
        settings --user 0 put secure assistant_screen_type "$new" && settings --user 0 put secure disable_assistant_screen 0 || exit 63
        left_page
        [ "$page" = "$2" ] || exit 63
        ;;
    panel)
        val=$(getprop persist.spectrum.widgets) || exit 49
        if [ "$val" = 1 ] && vector_target "$panel"; then echo on; else echo off; fi
        ;;
    panelset)
        case "$2" in
            0) new= ;;
            1)
                pm path "$panel" >/dev/null || exit 49
                vector_target "$panel" || exit 38
                case "$(getprop ro.build.display.id)" in
                    *'(CN'*) appwidget grantbind --package "$panel" --user 0 >/dev/null || exit 49 ;;
                    *) panel_bind || exit 49 ;; # Empty or non-CN ROMs must already have the grant/permission.
                esac
                new=1
                ;;
            *) exit 49 ;;
        esac
        set_prop persist.spectrum.widgets "$new" || exit 49
        if [ -z "$new" ]; then
            case "$(getprop ro.build.display.id)" in
                *'(CN'*)
                    # The Korean switch has a hook there too.
                    case "$(getprop persist.spectrum.searchbox)" in 1|1s) ;; *) vector scope rm dev.opd.spectrum "$panel/0" >/dev/null ;; esac
                    appwidget revokebind --package "$panel" --user 0 >/dev/null
                    ;;
            esac
        fi
        am force-stop "$panel" # The card list is read when the panel starts.
        ;;
    grid)
        if [ "$(getprop persist.spectrum.grid)" = 1 ] && vector_target com.android.launcher; then echo on; else echo off; fi
        logged com.android.launcher | grep -Em1 '^Tablet grid (ready|missing)$' || : # Switched off, nothing is logged.
        ;;
    gridset)
        case "$2" in
            0) new= ;;
            1)
                vector_target com.android.launcher || exit 38
                new=1
                ;;
            *) exit 56 ;;
        esac
        old=$(getprop persist.spectrum.grid)
        set_prop persist.spectrum.grid "$new" || exit 56
        # The other home is a bonus: the switch works without it.
        case "$old:$new" in
            1:) home_out || : ;;
            :1) if [ -d "$homes/big" ]; then home_swap stock big; else home_copy stock; fi || : ;;
        esac
        am force-stop com.android.launcher # It reads the tablet grid flag when it starts.
        ;;
    away) # Android is about to restart or turn off for real (RestartHooks.java).
        tiles_save >/dev/null || :
        [ "$(getprop persist.spectrum.grid)" = 1 ] || exit 0
        home_out || exit 56
        ;;
    back) # After each start with hooks. Prints "wait" while something can't come back yet.
        tiles_back
        [ "$(getprop persist.spectrum.grid)" = 1 ] || exit 0
        if big_home; then home_copy big || exit 56; exit 0; fi # Also for a restart that nobody announces.
        drop_big
        if [ ! -d "$homes/big" ]; then home_copy stock || exit 56
        elif logged com.android.launcher | grep -q '^Tablet grid ready$'; then home_swap stock big || exit 56
        else echo wait; fi
        ;;
    dock)
        # ColorOS shows the icon until the setting says otherwise.
        if [ "$(settings get system enable_launcher_tools_allapps_entry)" = 0 ]; then echo off; else echo on; fi
        ;;
    dockset)
        # Hidden, it stays hidden with Circle to Search on only through the launcher hook.
        case "$2" in 0) vector_target com.android.launcher || exit 38 ;; 1) ;; *) exit 54 ;; esac
        settings put system enable_launcher_tools_allapps_entry "$2" || exit 54
        am force-stop com.android.launcher # It reads the dock when it starts.
        ;;

    # --- Display & Theme ---
    rates)
        rates || exit 30
        getprop | sed -n 's/^\[persist\.spectrum\.rr\.\([A-Za-z0-9_.]*\)\]: \[\([1-4]\)\]$/\1=\2/p'
        ;;
    rate)
        [ "$(rule "$2")" = "$3" ] || exit 31
        set_rate "$2" "$4" || exit $?
        ;;
    ofrc)
        saved=$(getprop persist.spectrum.ofrc) || exit 82
        apps=$(frame_apps)
        printf 'saved=%s' "$saved"; for app in $apps; do printf ',%s' "$app"; done; echo
        # A ColorX update takes the copy away. Product support is checked cheaply before the APK hash.
        engine=$(colorx)
        copy=$engine/lib/arm64-v8a
        have=0 pbase=
        [ -n "$engine" ] && have=1
        if [ -z "$engine" ] && colorx_product; then
            pbase=$(spectrum_base) || pbase=
            [ -n "$pbase" ] && product_base_ok "$pbase" || pbase=
            if [ -n "$pbase" ] && product_log "$pbase" && product_source_ok; then
                have=1
                copy=${pbase%/base.apk}/lib/spectrum-colorx/arm64-v8a
            fi
        fi
        if [ "$have" = 1 ]; then
            if [ -n "$engine" ]; then
                for app in $apps; do grep -qF "[$app]" "$copy/libcolorx-loader.so" 2>/dev/null || { echo stale; break; }; done
            else
                product_copy_valid "$copy" || { [ -z "$apps" ] || echo stale; }
            fi
        else
            for app in $apps; do [ -n "$engine" ] && grep -qF "[$app]" "$copy/libcolorx-loader.so" 2>/dev/null || { echo stale; break; }; done
            echo 'ColorX apps unavailable'
            # The running hook still has the path of the previous Spectrum install.
            if [ -n "${pbase-}" ] && ! product_log "$pbase" && logged system_server | grep '^ColorX product ready ' >/dev/null; then echo 'ColorX apps reboot'; fi
        fi
        logged system_server | grep -xm1 'ColorX ready' || :
        ;;
    ofrcset)
        # Letters of ColorX's games, then other apps: AD,com.example.app
        new=${2%%,*}; apps=$(printf %s "${2#"$new"}" | tr ',' ' ')
        for app in $apps; do case "$app" in *[!A-Za-z0-9_.]*) exit 82 ;; *.*) ;; *) exit 82 ;; esac; done
        case "$new" in
            clear) [ -z "$apps" ] || exit 82; new='' ;;
            *[!A-X]*) exit 82 ;;
            '') [ -n "$apps" ] || exit 82 ;;
            *) LC_ALL=C awk -v ids="$new" 'BEGIN { for (i=2; i<=length(ids); i++) if (substr(ids,i,1)<=substr(ids,i-1,1)) exit 1 }' || exit 82 ;;
        esac
        old=$(frame_apps | tr '\n' ' ')
        added=; removed=
        for app in $apps; do case " $old " in *" $app "*) ;; *) added="$added $app" ;; esac; done
        for app in $old; do case " $apps " in *" $app "*) ;; *) removed="$removed $app" ;; esac; done
        engine=$(colorx); copy=$engine/lib/arm64-v8a
        product=0
        if [ -z "$engine" ] && colorx_product; then
            product=1
            pbase=$(spectrum_base) || pbase=
            [ -n "$pbase" ] && product_base_ok "$pbase" || pbase=
            if [ -n "$pbase" ]; then
                proot=${pbase%/base.apk}/lib/spectrum-colorx
                pcopy=$proot/arm64-v8a
                pstage=$proot/.new
            else
                proot=; pcopy=; pstage=
            fi
        fi
        if [ -n "$apps" ]; then
            if [ -n "$engine" ]; then
                frame_copy || { rm -rf "$engine/lib/.new"; exit 85; }
            elif [ "$product" = 1 ]; then
                if [ -n "$added" ] || [ -z "$removed" ]; then
                    if [ -n "$added" ] || ! product_copy_valid "$pcopy"; then
                        if [ -z "$pbase" ] || ! product_log "$pbase" || ! product_source_ok || [ -z "$(getprop ro.build.fingerprint)" ]; then exit 85; fi
                        product_copy || { product_cleanup_stage; exit 85; }
                    fi
                elif [ -n "$pcopy" ] && product_libs "$pcopy" && [ -f "$pcopy/fingerprint" ] &&
                    [ "$(cat "$pcopy/fingerprint" 2>/dev/null)" = "$(getprop ro.build.fingerprint)" ]; then
                    # Removal-only: refresh the loader when possible, but never block clearing saved apps.
                    product_copy >/dev/null 2>&1 || product_cleanup_stage
                fi
            else
                [ -z "$added" ] || exit 85
            fi
        fi
        set_prop persist.spectrum.ofrc "$new" || exit 82
        for app in $old; do case " $apps " in *" $app "*) ;; *) setprop "persist.spectrum.ofrc.app.$app" '' ;; esac; done
        for app in $added; do setprop "persist.spectrum.ofrc.app.$app" 1; done
        [ "$(frame_apps | tr '\n' ' ')" = "${apps# }${apps:+ }" ] || exit 82
        if [ -z "$apps" ]; then
            if [ -n "$engine" ]; then
                rm -rf "$copy"
            elif [ "$product" = 1 ]; then
                product_cleanup_root
            fi
        fi
        ;;
    netflix)
        # On only when Vector also loads Spectrum into Netflix.
        val=$(getprop persist.spectrum.netflix) || exit 46
        case "$val" in
            1|oppo_find_n3|lenovo_p12_pro|galaxy_tab_s9_ultra|xiaomi_pad_6|oneplus_12|pixel_9_pro)
                if vector_target "$netflix"; then echo "on $val"; else echo off; fi ;;
            *) echo off ;;
        esac
        case "$(getprop persist.ember.display.netflix_hdr)" in ''|off) ;; *) echo ember ;; esac
        ;;
    nfset)
        case "$2" in
            0) new= ;;
            1|oppo_find_n3|lenovo_p12_pro|galaxy_tab_s9_ultra|xiaomi_pad_6|oneplus_12|pixel_9_pro)
                pm path "$netflix" >/dev/null || exit 46
                vector_target "$netflix" || exit 38
                new=$2; [ "$new" = 1 ] && new=oneplus_12
                ;;
            *) exit 46 ;;
        esac
        set_prop persist.spectrum.netflix "$new" || exit 46
        # Switched off, Netflix runs without the module at all.
        [ -n "$new" ] || vector scope rm dev.opd.spectrum "$netflix/0" >/dev/null
        am force-stop "$netflix" # The identity is set when Netflix starts.
        ;;
    nfclear) [ "$(pm clear --user 0 "$netflix" 2>/dev/null)" = Success ] || exit 75 ;;
    theme)
        vector_target "$themes" || exit 0
        for key in english region local trial update; do
            [ "$(getprop persist.spectrum.theme.$key)" != 1 ] || echo "on $key"
        done
        cat /data/adb/lspd/log/modules_*.log 2>/dev/null |
            sed -n 's/^.*dev\.opd\.spectrum: Google: Theme Store ready:/ready/p' | tail -n 1
        ;;
    themeset)
        case "$2:$3" in english:[01]|region:[01]|local:[01]|trial:[01]|update:[01]) ;; *) exit 52 ;; esac
        new=$3; [ "$new" = 0 ] && new=
        if [ -n "$new" ]; then
            pm path "$themes" >/dev/null || exit 52
            vector_target "$themes" || exit 38
        fi
        set_prop "persist.spectrum.theme.$2" "$new" || exit 52
        am force-stop "$themes" # Its code is searched when it starts.
        ;;
    awake) # 86400000 is ColorOS's own value for "never", which its settings hide.
        if [ "$(settings --user 0 get system screen_off_timeout)" = 86400000 ]; then echo on; else echo off; fi
        ;;
    awakeset)
        now=$(settings --user 0 get system screen_off_timeout) || exit 92
        case "$2" in
            1)
                [ "$now" = 86400000 ] || setprop persist.spectrum.timeout "$now" || exit 92
                new=86400000
                ;;
            0)
                new=$now # Another time was chosen in Settings since.
                [ "$now" != 86400000 ] || new=$(getprop persist.spectrum.timeout)
                case "$new" in ''|*[!0-9]*) new=120000 ;; esac
                ;;
            *) exit 92 ;;
        esac
        settings --user 0 put system screen_off_timeout "$new" && [ "$(settings --user 0 get system screen_off_timeout)" = "$new" ] || exit 92
        [ "$2" = 1 ] || setprop persist.spectrum.timeout ''
        ;;
    cutout)
        printf 'saved=%s\n' "$(cutouts | paste -sd, -)"
        logged system_server | grep -xm1 'Cutout ready' || :
        ;;
    cutoutset)
        apps=$2; [ "$apps" = clear ] && apps=
        case "$apps" in *[!A-Za-z0-9_.,]*) exit 76 ;; esac
        for app in $(cutouts); do
            case ",$apps," in *",$app,"*) ;; *) setprop "persist.spectrum.cutout.$app" '' || exit 76 ;; esac
        done
        for app in $(printf %s "$apps" | tr , ' '); do setprop "persist.spectrum.cutout.$app" 1 || exit 76; done
        [ "$(cutouts)" = "$(printf %s "$apps" | tr , '\n' | LC_ALL=C sort)" ] || exit 76
        ;;

    # --- Status Bar & Notifications ---
    bar)
        getprop | sed -n 's/^\[persist\.spectrum\.bar\.\([a-z.]*\)\]: \[\([0-9A-N]\{1,14\}\)\]$/\1=\2/p'
        logged com.android.systemui | grep -xm1 'Status bar ready' || : # Only hooked when something is on as SystemUI starts.
        ;;
    barset)
        case "$2" in ''|*[!a-z.]*) exit 76 ;; esac
        case "$3" in 0) new= ;; ''|*[!0-9A-N]*) exit 76 ;; *) new=$3; vector_target com.android.systemui || exit 38 ;; esac
        set_prop "persist.spectrum.bar.$2" "$new" || exit 76
        am broadcast --user 0 -a dev.opd.spectrum.BAR -p com.android.systemui >/dev/null || : # Draws it again at once.
        ;;
    capsule)
        printf 'saved=%s\n' "$(capsules | paste -sd, -)"
        logged com.android.systemui | grep -xm1 'Status bar ready' || :
        ;;
    capsuleset)
        # App names ("a.b:1") each in a property of its own: one property is too short for the list.
        apps=$2; [ "$apps" = clear ] && apps=
        case "$apps" in *[!A-Za-z0-9_.:,]*) exit 76 ;; esac
        [ -z "$apps" ] || vector_target com.android.systemui || exit 38
        for app in $(capsules); do
            case ",$apps," in *",$app,"*) ;; *) setprop "persist.spectrum.capsule.${app%:*}" '' || exit 76 ;; esac
        done
        for app in $(printf %s "$apps" | tr , ' '); do setprop "persist.spectrum.capsule.${app%:*}" "${app##*:}" || exit 76; done
        setprop persist.spectrum.capsules "${apps:+1}" # Says whether SystemUI needs the hooks.
        [ "$(capsules)" = "$(printf %s "$apps" | tr , '\n' | LC_ALL=C sort)" ] || exit 76
        ;;
    notices)
        # Settings of one app that can hold back its notifications. Changes nothing (NotificationCheck.java).
        case "$2" in ''|*[!A-Za-z0-9_.]*|[!A-Za-z]*|*.|*..*) exit 66 ;; *.*) ;; *) exit 66 ;; esac
        case "$3" in ''|*[!0-9]*) exit 66 ;; esac
        apk=$(spectrum_apk)
        CLASSPATH=$apk app_process /system/bin dev.opd.spectrum.NotificationCheck "$2" "$3" 2>/dev/null
        ;;
    popups|popupset)
        # ColorOS's own pop-up switch of each app (AppPopups.java). Prints the apps that are on.
        case "${2-}" in *[!A-Za-z0-9_.:,]*) exit 68 ;; esac
        apk=$(spectrum_apk)
        pm list packages -U --user 0 | CLASSPATH=$apk app_process /system/bin dev.opd.spectrum.AppPopups "${2-}" 2>/dev/null || exit 68
        ;;

    # --- Audio & Bluetooth ---
    codecs)
        dumpsys bluetooth_manager | awk '
            function value(field, text) {
                if (!match(text, field ":0x[0-9a-fA-F]+\\([0-9]+\\)")) return ""
                text=substr(text,RSTART,RLENGTH-1); sub(/^.*\(/,"",text); return text
            }
            { sub(/^[[:space:]]+/, "") }
            /^mA2dpConnectedDeviceNum: [0-9]+$/ { kind=""; print "devices " $2; next }
            /^codecConfigPriorities:/ { kind="priority"; next }
            kind=="priority" && /: [0-9]+[[:space:]]*$/ { sub(/: [0-9]+[[:space:]]*$/, ""); print "local " $0; next }
            !/^\{codecName:/ { kind="" }
            /^codecConfigOffloading:/ { kind="offload"; next }
            /^=== A2dpStateMachine for / { inactive=($0 !~ /\(Active\) ===/); next }
            /^mCodecConfig: *\{codecName:/ && !inactive {
                name=$0; sub(/^mCodecConfig: *\{codecName:/,"",name); sub(/[,}].*/,"",name)
                print "current " name "\t" value("mSampleRate",$0) "\t" value("mBitsPerSample",$0); next
            }
            /^mCodecsSelectableCapabilities:/ && !inactive { kind="pair" }
            /^mCodecsLocalCapabilities:/ { kind="local" }
            kind=="offload" && /,mCodecType:[0-9]+,/ {
                split($0, fields, ","); sub(/^\{codecName:/,"",fields[1]); sub(/^mCodecType:/,"",fields[2])
                print "offload " fields[2] " " fields[1]; next
            }
            kind=="pair" || kind=="local" {
                while (match($0, /codecName:[^,}]+/)) {print kind " " substr($0,RSTART+10,RLENGTH-10); $0=substr($0,RSTART+RLENGTH)}
            }'
        # Unset means on, but nothing runs while Bluetooth is no target.
        idle=; if untargeted com.android.bluetooth; then idle=1; fi
        for key in ssc l2hc; do
            if [ -n "$idle" ] || [ "$(getprop persist.spectrum.bt.$key)" = 0 ]; then echo "saved $key 0"; else echo "saved $key 1"; fi
        done
        echo "slots $(getprop persist.spectrum.bt.slots)"
        # What the running Bluetooth process registered; older processes' lines don't count.
        pid=$(process com.android.bluetooth) || exit 0
        cat /data/adb/lspd/log/modules_*.log 2>/dev/null |
            sed -n "s/^.*: *$pid: .*dev\.opd\.spectrum: Bluetooth: ready:/loaded/p" | tail -n 1
        ;;
    btset)
        case "$2:$3" in ssc:[01]|l2hc:[01]) ;; *) exit 40 ;; esac
        set_prop "persist.spectrum.bt.$2" "$3" || exit 40
        [ "$3" = 0 ] || rm -f "$device_data/com.android.bluetooth/spectrum_guard" # Switched on again after crashes: one more try.
        ;;
    btslots) # Places of SSC and L2HC, see CodecSlots.
        [ "${2%,*}" != "${2#*,}" ] || exit 40
        for slot in "${2%,*}" "${2#*,}"; do case "$slot" in [89]|1[0-5]) ;; *) exit 40 ;; esac; done
        set_prop persist.spectrum.bt.slots "$2" || exit 40
        ;;
    btphone)
        echo "saved=$(getprop persist.spectrum.bt.phone)"
        logged com.android.bluetooth | grep -xm1 'Phone link ready' || :
        ;;
    btphoneset)
        case "$2" in
            clear) new= ;;
            *)
                new=$2
                hex_tokens "$new" 3 || exit 70
                # Without its hook a linked phone's texts crash SystemUI.
                vector_target com.android.bluetooth && vector_target com.android.systemui && vector_target com.android.incallui &&
                    vector_target com.android.contacts && vector_target com.android.mms || exit 38
                pm grant com.android.mms android.permission.BLUETOOTH_CONNECT >/dev/null 2>&1 || :
                pm grant com.android.contacts android.permission.BLUETOOTH_CONNECT >/dev/null 2>&1 || :
                ;;
        esac
        old=$(getprop persist.spectrum.bt.phone)
        set_prop persist.spectrum.bt.phone "$new" || exit 70
        # These get or lose their hooks when they start. The call screen is only ended while nothing uses it.
        case "$old:$new" in
            :|?*:?*) ;;
            *)
                am force-stop com.android.mms
                am force-stop com.android.contacts
                am kill com.android.incallui ;;
        esac
        ;;
    btoptions)
        # The Bluetooth page inside the developer options, which only root may open. While they are off, their own page.
        [ "$(settings get global development_settings_enabled)" = 1 ] &&
            am start -n com.android.settings/.SubSettings --es :settings:show_fragment \
                com.oplus.settings.feature.othersettings.development.OplusBluetoothDevelopmentSettingsFragment >/dev/null 2>&1 ||
            am start -a android.settings.APPLICATION_DEVELOPMENT_SETTINGS >/dev/null
        ;;
    btrestart)
        # The codecs register when the Bluetooth process starts, so it has to be a new one.
        [ "$(settings get global bluetooth_on)" = 1 ] || exit 41
        pid=$(pidof com.android.bluetooth)
        cmd bluetooth_manager disable >/dev/null
        timeout 8 cmd bluetooth_manager wait-for-state:STATE_OFF >/dev/null
        for i in 1 2 3; do [ "$(pidof com.android.bluetooth)" = "$pid" ] || break; sleep 1; done
        cmd bluetooth_manager enable >/dev/null
        timeout 8 cmd bluetooth_manager wait-for-state:STATE_ON >/dev/null
        [ "$(settings get global bluetooth_on)" = 1 ] || exit 42
        [ "$(pidof com.android.bluetooth)" != "$pid" ] || exit 43
        ;;
    earbuds)
        if [ "$(getprop persist.spectrum.earbuds)" = 1 ] && vector_target "$devices"; then echo on; else echo off; fi
        ;;
    earbudsset)
        case "$2" in
            0) new= ;;
            1)
                vector_target "$devices" && vector_target "$wireless" || exit 38
                new=1
                ;;
            *) exit 50 ;;
        esac
        set_prop persist.spectrum.earbuds "$new" || exit 50
        [ -n "$new" ] || vector scope rm dev.opd.spectrum "$devices/0" >/dev/null
        pkill -f "^$devices" # Not force-stop: the app also watches for headsets.
        am force-stop "$panel"
        ;;
    volume)
        steps=$(getprop persist.spectrum.volume.steps)
        case "$steps" in 20|50|100|160) ;; *) steps=0 ;; esac
        if [ "$(getprop persist.spectrum.volume.block)" = 1 ]; then block=1; else block=0; fi
        echo "steps=$steps"
        echo "block=$block"
        logged system_server | grep -xm1 'Volume keys ready' || : # Not hooked yet is no failure.
        ;;
    volumeset)
        case "$2:$3" in
            steps:0) key=steps; new= ;;
            steps:20|steps:50|steps:100|steps:160) key=steps; new=$3 ;;
            block:0) key=block; new= ;;
            block:1) key=block; new=1 ;;
            *) exit 98 ;;
        esac
        set_prop "persist.spectrum.volume.$key" "$new" || exit 98
        ;;

    # --- Buttons & Input ---
    double)
        val=$(getprop persist.spectrum.power.double) || exit 48
        app=$(getprop persist.spectrum.power.app) || exit 48
        if [ "$val" = 1 ]; then echo on; else echo off; fi
        echo "app=$app"
        if [ "$overview" = 1 ]; then
            printf '%s\n' "$system_ready" | grep -Fxq 'Power double press ready' && echo ready
            return 0
        fi
        pid=$(process system_server) || exit 48
        cat /data/adb/lspd/log/modules_*.log 2>/dev/null |
            sed -n "s/^.*: *$pid: .*dev\.opd\.spectrum: Google: Power double press ready$/ready/p" | tail -n 1
        ;;
    doubleset)
        # A package picks the app and switches it on.
        new=1
        case "$2" in
            0) new= ;;
            1) pm path "$(getprop persist.spectrum.power.app)" >/dev/null 2>&1 || exit 47 ;;
            *.*)
                pm path "$2" >/dev/null 2>&1 || exit 47
                set_prop persist.spectrum.power.app "$2" || exit 48
                ;;
            *) exit 48 ;;
        esac
        set_prop persist.spectrum.power.double "$new" || exit 48
        ;;
    powermenu) hook_toggle_status persist.spectrum.power.menu com.android.systemui 'Power menu ready' ;;
    powermenuset)
        [ "$2" != 1 ] || vector_target com.android.systemui || exit 38
        bool_set persist.spectrum.power.menu "$2" 71
        ;;
    holdmenu) hook_toggle_status persist.spectrum.power.hold system_server 'Power hold ready' ;;
    holdmenuset) bool_set persist.spectrum.power.hold "$2" 91 ;;
    split) hook_toggle_status persist.spectrum.split system_server 'Split gesture ready' ;;
    splitset) bool_set persist.spectrum.split "$2" 90 ;;
    pen)
        pens | sed 's/^/pen /'
        pens 0 | sed 's/^/off /'
        [ "$(getprop persist.spectrum.penboost)" != 1 ] || echo boost
        logged system_server | grep -xm1 'Pen ready' || :
        # ColorOS may replace the touch file when it updates its settings.
        [ "$(pens | sort)" = "$(sed -n '/SPECTRUM_PEN_BEGIN/,/SPECTRUM_PEN_END/s/.*<item name="\([^"]*\)".*/\1/p' "$scene" | sort)" ] || echo stale
        ! pen_reboot_pending || echo touch_reboot
        ;;
    penboost) bool_set persist.spectrum.penboost "$2" 51 ;;
    penset|penswitch)
        left=
        case "$*" in
            'penswitch 0') left=0; set -- penset ;;
            'penswitch 1') set -- penset $(pens 012); [ $# -gt 1 ] || exit 80 ;;
            penswitch*) exit 51 ;;
        esac
        # The whole list of chosen apps. They get a block of their own in ColorOS's touch file, with the
        # values it has for its Notes app, so taking the block out gives back the original file.
        shift
        for app; do case "$app" in *[!A-Za-z0-9_.]*) exit 51 ;; *.*) ;; *) exit 51 ;; esac; done
        gesture=com.oplus.gesture
        if ! pm list packages -e --user 0 "$gesture" | grep -Fxq "package:$gesture"; then
            [ $# -eq 0 ] || exit 83
            gesture= # Removing the settings must still work without the service.
        fi
        [ -f "$scene" ] && [ ! -L "$scene" ] && [ "$(grep -c '</device>' "$scene")" = 1 ] || exit 51
        scene_changed=0
        cp -a "$scene" "$scene.spectrum" && awk -v apps="$*" '
            /SPECTRUM_PEN_BEGIN/ { skip=1 }
            /<\/device>/ && apps != "" {
                n=split(apps, list, " ")
                printf "\t\t\t<!-- SPECTRUM_PEN_BEGIN -->\r\n\t\t\t<packages>\r\n\t\t\t\t<pkg_list>\r\n"
                for (i=1; i<=n; i++) printf "\t\t\t\t\t<item name=\"%s\" />\r\n", list[i]
                printf "\t\t\t\t</pkg_list>\r\n\t\t\t\t<default>\r\n"
                printf "\t\t\t\t\t<command name=\"set_package_type\" value=\"mod para_effect set_package_type:40960\"/>\r\n"
                printf "\t\t\t\t\t<command name=\"pen_sensitive_level\" value=\"mod para_effect pen_sensitive_level:3\"/>\r\n"
                printf "\t\t\t\t</default>\r\n\t\t\t</packages>\r\n\t\t\t<!-- SPECTRUM_PEN_END -->\r\n"
            }
            !skip { print }
            /SPECTRUM_PEN_END/ { skip=0 }' "$scene" > "$scene.spectrum" &&
            [ "$(grep -c '</filter-conf>' "$scene.spectrum")" = 1 ] &&
            { cmp -s "$scene" "$scene.spectrum" 2>/dev/null || scene_changed=1; } &&
            chcon "$(stat -c %C "$scene")" "$scene.spectrum" && mv "$scene.spectrum" "$scene" ||
            { rm -f "$scene.spectrum"; exit 51; }
        for app in $(pens 012); do
            case " $* " in *" $app "*) continue ;; esac
            if [ "$(getprop "persist.spectrum.pen.$app")" = 2 ] && [ "$(rule "$app")" = 3 ]; then set_rate "$app" 0; fi
            setprop "persist.spectrum.pen.$app" "$left"
        done
        for app; do
            case "$(getprop "persist.spectrum.pen.$app")" in [12]) continue ;; esac
            # The pen follows the screen's rate. A rate the user chose stays.
            value=1; if [ "$(rule "$app")" = 0 ] && set_rate "$app" 3; then value=2; fi
            setprop "persist.spectrum.pen.$app" $value
        done
        [ "$(pens | wc -l)" -eq $# ] || exit 51
        # Reads the touch file when it starts. ColorOS 17 moved EffectTouch/EdgeTouch into system_server.
        [ -n "$gesture" ] || exit 0
        present=0; absent=0; bad=0
        for service in effecttouch.EffectTouchService edgetouch.EdgeTouchService; do
            rc=0
            pen_service "$gesture/.$service" "$gesture/$gesture.$service" || rc=$?
            case "$rc" in
                0) present=$((present + 1)) ;;
                1) absent=$((absent + 1)) ;;
                *) bad=1 ;;
            esac
        done
        if [ "$bad" = 0 ] && [ "$present" = 2 ]; then
            am force-stop --user 0 "$gesture" || exit 84
            failed=
            for service in effecttouch.EffectTouchService edgetouch.EdgeTouchService; do
                result=$(am start-service --user 0 -n "$gesture/.$service" 2>&1) || failed=1
                case "$result" in *Error:*|*Exception:*) failed=1 ;; esac
            done
            [ -z "$failed" ] || exit 84
            rm -f "$pen_reboot"
        elif [ "$bad" = 0 ] && [ "$absent" = 2 ]; then
            if [ "$scene_changed" = 1 ]; then
                token=$(system_token) && printf '%s\n' "$token" > "$pen_reboot" || :
                echo touch_reboot
            elif pen_reboot_pending; then
                echo touch_reboot
            fi
        else
            exit 84
        fi
        ;;
    backtap)
        val=$(getprop persist.spectrum.backtap); echo "${val:-0}"
        logged system_server | grep -xm1 'Back tap ready' || : # Not hooked yet is no failure.
        ;;
    backtapset)
        case "$2" in
            0) new= ;;
            shot|media) new=$2 ;;
            *.*) pm path "$2" >/dev/null 2>&1 || exit 87; new=$2 ;;
            *) exit 86 ;;
        esac
        set_prop persist.spectrum.backtap "$new" || exit 86
        am broadcast -a dev.opd.spectrum.BACK_TAP -p android >/dev/null 2>&1 || : # The hook reads the choice again; it also does when the screen turns on.
        ;;

    # --- Performance & Background ---
    keep)
        getprop | sed -n 's/^\[persist\.spectrum\.keep\.\([A-Za-z0-9_.]*\)\]: \[1\]$/keep \1/p; s/^\[persist\.spectrum\.bg\.\([a-z]*\)\]: \[1\]$/on \1/p'
        # Which hooks the running system_server has; older boots' lines don't count.
        pid=$(process system_server) || exit 44
        cat /data/adb/lspd/log/modules_*.log 2>/dev/null |
            sed -n "s/^.*: *$pid: .*dev\.opd\.spectrum: Google: Background ready:/ready/p" | sort -u
        ;;
    keepset)
        case "$2:$3" in
            push:[01]|relax:[01]|services:[01]) key=persist.spectrum.bg.$2 ;;
            *.*:[01]) key=persist.spectrum.keep.$2 ;;
            *) exit 44 ;;
        esac
        new=$3; [ "$new" = 0 ] && new=
        set_prop "$key" "$new" || exit 44
        ;;
    bgapps)
        # Which apps the background switches change (BackgroundApps.java). Changes nothing.
        apk=$(spectrum_apk)
        pm list packages -3 --user 0 | CLASSPATH=$apk app_process /system/bin dev.opd.spectrum.BackgroundApps 2>/dev/null || exit 88
        ;;
    wifi)
        if [ "$2" != status ]; then
            cmd wifi help 2>&1 | grep -q 'force-low-latency-mode' || exit 33
            reply=$(cmd wifi force-low-latency-mode "$2" 2>&1) || exit 33
            [ -z "$reply" ] || exit 33
            # Lost with every restart of Android; reboot.sh asks for it again. Gone after a full reboot.
            if [ "$2" = enabled ]; then setprop debug.spectrum.wifi 1; else setprop debug.spectrum.wifi ''; fi
        fi
        dumpsys wifi 2>/dev/null | awk '/^Dump of WifiLockManager/ {seen=1} seen && /^Current operation mode: [0-9]+$/ {print $4; exit}'
        ;;
    battery)
        for file in battery_soh battery_cc battery_fcc design_capacity; do
            value=$(cat "/sys/class/oplus_chg/battery/$file" 2>/dev/null) && echo "$file $value"
        done | grep . || exit 93
        ;;
    aibattery)
        if [ "$(getprop persist.spectrum.battery.ai)" = 1 ] && vector_target com.oplus.battery; then echo on; else echo off; fi
        ;;
    aibatteryset)
        case "$2" in 0) new= ;; 1) vector_target com.oplus.battery || exit 38; new=1 ;; *) exit 94 ;; esac
        old=$(getprop persist.spectrum.battery.ai)
        set_prop persist.spectrum.battery.ai "$new" || exit 94
        # Only the pages' own process: it asks once whether the assistant is there. The one that watches the battery goes on.
        [ "$old" = "$new" ] || ! page=$(process com.oplus.battery:ui) || kill "$page"
        ;;

    # --- System & Security ---
    hideroot)
        # Global root hiding and per-app overrides (RootHideHooks.java).
        if [ "$(getprop persist.spectrum.hideroot)" = 1 ]; then echo on; else echo off; fi
        if logged system_server | grep -Fxq 'Root hiding ready' && logged system_server | grep -Fxq 'Root hiding settings ready'; then
            echo 'Root hiding ready'
        fi
        getprop | sed -n 's/^\[persist\.spectrum\.hide\.\([A-Za-z0-9_.]*\)\]: \[\([01]\)\]$/hide \1 \2/p'
        ;;
    hiderootset)
        [ $# -eq 2 ] || exit 72
        bool_set persist.spectrum.hideroot "$2" 72
        ;;
    hideset)
        [ $# -eq 3 ] || exit 72
        case "$2" in ''|*[!A-Za-z0-9_.]*|[!A-Za-z]*|*.|*..*|*.[!A-Za-z]*) exit 72 ;; *.*) ;; *) exit 72 ;; esac
        case "$3" in 0|1) new=$3 ;; clear) new= ;; *) exit 72 ;; esac
        set_prop "persist.spectrum.hide.$2" "$new" || exit 72
        ;;
    ota)
        disabled=$(pm list packages -d) || exit 59
        if printf '%s\n' "$disabled" | grep -Fxq "package:$updater"; then echo on; else echo off; fi
        ;;
    otaset)
        # Android keeps this over reboots, without root or hooks.
        case "$2" in 0) pm default-state --user 0 "$updater" ;; 1) pm disable-user --user 0 "$updater" ;; *) exit 59 ;; esac >/dev/null 2>&1 || exit 59
        now=0; pm list packages -d | grep -qx "package:$updater" && now=1
        [ "$now" = "$2" ] || exit 59
        case "$(getprop ro.build.display.id 2>/dev/null)" in
            ''|*'(CN'*)
                am kill com.android.settings # Lists the update entry when it starts; on screen, its Spectrum page reopens what is open.
                ;;
            *)
                # Global ROM: also set ColorOS's uncached enterprise OTA flag and force-stop background Settings
                # so OtaUpdateController does not keep a cached mIsOtaEnabled=true across am kill.
                if [ "$2" = 1 ]; then
                    settings put secure ota_enable_config_custom 0 >/dev/null 2>&1 || :
                else
                    settings delete secure ota_enable_config_custom >/dev/null 2>&1 || :
                fi
                if dumpsys activity activities 2>/dev/null | grep -q 'ResumedActivity:.* com\.android\.settings/'; then
                    am kill com.android.settings
                else
                    am force-stop com.android.settings
                fi
                ;;
        esac
        ;;
    installscan)
        pm path "$stdsp" >/dev/null 2>&1 || { echo off; exit 0; }
        if pm list packages -d 2>/dev/null | grep -Fxq "package:$stdsp" ||
            dumpsys package "$stdsp" 2>/dev/null | awk '/disabledComponents:/{f=1;next} f && (/^      [^ ]/ || /^$/){exit} f{print}' | grep -Fq 'PackageVerifyReceiver'; then
            state=on
        else
            state=off
        fi
        echo "$state"
        verifiers=$(dumpsys package verifiers 2>/dev/null || :)
        if [ -n "$verifiers" ]; then
            in_list=0; printf '%s\n' "$verifiers" | grep -Fq "$stdsp" && in_list=1
            if [ "$state" = on ] && [ "$in_list" = 1 ]; then echo reboot
            elif [ "$state" = off ] && [ "$in_list" = 0 ]; then echo reboot; fi
        fi
        ;;
    installscanset)
        pm path "$stdsp" >/dev/null 2>&1 || exit 77
        case "$2" in
            0) pm default-state "$stdsp_receiver" >/dev/null 2>&1 || exit 77 ;;
            1) pm disable "$stdsp_receiver" >/dev/null 2>&1 || exit 77 ;;
            *) exit 77 ;;
        esac
        now=0
        dumpsys package "$stdsp" 2>/dev/null | awk '/disabledComponents:/{f=1;next} f && (/^      [^ ]/ || /^$/){exit} f{print}' | grep -Fq 'PackageVerifyReceiver' && now=1
        [ "$now" = "$2" ] || exit 77
        ;;
    entry|exmenu)
        if [ "$(getprop "persist.spectrum.$1")" = 1 ] && vector_target com.android.settings && { [ "$1" = entry ] || { vector_target com.oplus.notificationmanager && vector_target com.android.systemui; }; }; then echo on; else echo off; fi
        ;;
    entryset|exmenuset)
        key=persist.spectrum.${1%set}; ready=entry; [ "$1" = entryset ] || ready=menus
        case "$2" in
            0) new= ;;
            1)
                vector_target com.android.settings || exit 38
                [ "$1" = entryset ] || { vector_target com.oplus.notificationmanager && vector_target com.android.systemui; } || exit 38
                new=1
                ;;
            *) exit 65 ;;
        esac
        set_prop "$key" "$new" || exit 65
        # The pages check the switch each time they open; only a Settings without the hook has to restart.
        [ -z "$new" ] || logged com.android.settings | grep -q "^Settings $ready ready\$" || am force-stop com.android.settings
        # Only its pages: the other process of this app looks after the notifications.
        if [ "$1$new" = exmenuset1 ] && pid=$(process com.oplus.notificationmanager:ui) && ! logged com.oplus.notificationmanager:ui | grep -q '^Settings notices ready$'; then kill "$pid"; fi
        ;;
    wifiunlock)
        echo "saved=$(getprop persist.spectrum.wifi.unlock)"
        vector_target com.android.systemui && echo scope=ok || echo scope=missing
        logged system_server | grep -q '^Wifi unlock ready$' && echo system=ready || :
        logged com.android.systemui | grep -q '^Wifi unlock SystemUI ready$' && echo systemui=ready || :
        guards
        if [ -n "${2-}" ]; then
            apk=$(spectrum_apk)
            case "$2" in
                probe) CLASSPATH=$apk app_process /system/bin dev.opd.spectrum.WifiUnlockRead 2>/dev/null || printf 'reason unavailable\nend\n' ;;
                names) cmd wifi list-scan-results 2>/dev/null | CLASSPATH=$apk app_process /system/bin dev.opd.spectrum.WifiUnlockRead "$3" 2>/dev/null || : ;;
            esac
        fi
        ;;
    wifiunlockset)
        case "$2" in
            clear) new= ;;
            *)
                new=$2
                hex_tokens "$new" 5 || exit 67
                vector_target com.android.systemui || exit 38
                ;;
        esac
        set_prop persist.spectrum.wifi.unlock "$new" || exit 67
        # Android's "properties changed" call (_SPR): without it system_server keeps the old trust.
        service call activity 1599295570 >/dev/null
        ;;

    *) exit 30 ;;
esac
}

overview=0
known_list=${given_list-}
if [ "$1" = dashboard ]; then
    # One scope and current system_server log snapshot per refresh, for the named actions. Never batch writes.
    scope_list=$(vector scope ls dev.opd.spectrum) || scope_list=
    answered "$scope_list" || scope_list=
    system_ready=$(logged system_server | grep -E '( ready|^ColorX product ready .*/base\.apk|^ready in system: [a-z ]*)$' || :)
    overview=1
    shift
    for action; do
        # Each action gets a subshell: its exit must not discard other cards. Values may span lines.
        report=$(tool "$action" '') || continue
        printf '%s\000%s\000' "$action" "${report:-off}" # theme, pen and keep print nothing while all is off.
    done
else
    [ -z "${need-}" ] || require "$1"
    tool "$@"
fi
