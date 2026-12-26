# Temporary file mounts only. No boot scripts, service restarts or writes to /system.
case "$1" in
    lhdc)
        target=/system/etc/bluetooth/bt_interop_iot_list.conf
        expected=3160822400759b023016ec8aa7eba0a99e72a00e28b2e28f66a2aa41da7d2b55 ;;
    font)
        target=/system/fonts/Roboto-Regular.ttf
        expected=d5633ff957d2ecb1ce7716e86e11057091c3526042efe16fe1f65dfc06a65551 ;;
    *) exit 34 ;;
esac
dir=/data/adb/spectrum-overlays
source=$dir/$1
file_digest() { sha256sum "$1" | cut -d' ' -f1; }
mounted() { awk -v file="$target" '$5==file {found=1} END {exit !found}' /proc/self/mountinfo; }
owned() { [ -f "$source" ] && [ ! -L "$source" ] && [ "$target" -ef "$source" ]; }
[ -r /proc/self/mountinfo ] && [ -f "$target" ] && [ ! -L "$target" ] || exit 34
umask 077
if [ -e "$dir" ] || [ -L "$dir" ]; then
    [ -d "$dir" ] && [ ! -L "$dir" ] && [ "$(stat -c '%u:%a' "$dir")" = 0:700 ] || exit 34
fi
active=
if mounted; then
    owned || exit 35
    active=1
    case "$2" in
        status) echo active; [ "$1" != lhdc ] || tail -n 1 "$source"; exit 0 ;;
        restore)
            umount "$target" || exit 36
            mounted && exit 36
            [ "$(file_digest "$target")" = "$expected" ] || exit 36
            rm -f "$source"; echo stock; exit 0 ;;
        apply) [ "$1" = font ] || exit 35 ;;
        *) exit 35 ;;
    esac
fi
[ -n "$active" ] || [ "$(file_digest "$target")" = "$expected" ] || exit 34
if [ "$2" = status ] || [ "$2" = restore ]; then echo stock; exit 0; fi
[ "$2" = apply ] || exit 34
[ -d "$dir" ] || mkdir "$dir" || exit 34
tmp=$(mktemp "$dir/temp.XXXXXXXX") || exit 34
trap 'rm -f "$tmp"' EXIT
case "$1" in
    lhdc)
        grep -qF '[OplusA2dpEnableLhdcV3Codec]' "$target" && exit 35
        cat "$target" > "$tmp" && printf '\n[OplusA2dpEnableLhdcV3Codec]\nAddressBlacklist=%s\n' "$3" >> "$tmp" || exit 34 ;;
    font) cat > "$tmp" && [ "$(file_digest "$tmp")" = "$3" ] || exit 34 ;;
esac
chmod 0644 "$tmp" && /system/bin/toybox chcon u:object_r:system_file:s0 "$tmp" || exit 34
put() { mount --bind "$source" "$target" && mounted && owned; }
if [ -n "$active" ]; then
    # The new font is checked by now. Keep the old one until the new one is in place.
    umount "$target" || exit 36
    mounted && exit 36
    [ "$(file_digest "$target")" = "$expected" ] && mv -f "$source" "$source.old" || exit 36
elif mounted; then exit 35
fi
if ! { mv -f "$tmp" "$source" && put; }; then
    if owned; then umount "$target" || exit 36; fi
    mounted && exit 36
    [ -z "$active" ] || { mv -f "$source.old" "$source" && put; } || exit 36
    exit 34
fi
rm -f "$source.old"
echo active
