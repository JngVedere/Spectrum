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
# Every app can read which file a mount came from, so it must not name a root folder. A hard link is the same file.
shown=/data/format_unclear/.overlay/$1
file_digest() { sha256sum "$1" | cut -d' ' -f1; }
mounted() { awk -v file="$target" '$5==file {found=1} END {exit !found}' /proc/self/mountinfo; }
# The state, with the saved list.
if [ "$1" = lhdc ]; then say() { echo "$1"; tail -n 1 "$source"; }; else say() { echo "$1"; }; fi
owned() { [ -f "$source" ] && [ ! -L "$source" ] && [ "$target" -ef "$source" ]; }
[ -r /proc/self/mountinfo ] && [ -f "$target" ] && [ ! -L "$target" ] || exit 34
# After a soft reboot zygote maps the font, so a plain umount fails as busy.
detach() { umount -l "$target" && rm -f "$shown"; }
umask 077
if [ -e "$dir" ] || [ -L "$dir" ]; then
    [ -d "$dir" ] && [ ! -L "$dir" ] && [ "$(stat -c '%u:%a' "$dir")" = 0:700 ] || exit 34
fi
active=
if mounted; then
    owned || exit 35
    active=1
    case "$2" in
        status) say active; exit 0 ;;
        off) # The file stays for the next "on".
            detach || exit 36
            mounted && exit 36
            [ "$(file_digest "$target")" = "$expected" ] || exit 36
            say off; exit 0 ;;
        apply) ;;
        *) exit 35 ;;
    esac
fi
[ -n "$active" ] || [ "$(file_digest "$target")" = "$expected" ] || exit 34
saved=
if [ -f "$source" ] && [ ! -L "$source" ]; then saved=1; fi
put() {
    mkdir -p "${shown%/*}" && [ ! -L "${shown%/*}" ] && ln -f "$source" "$shown" &&
        mount --bind "$shown" "$target" && mounted && owned
}
case "$2" in
    status|off)
        if [ -z "$saved" ]; then echo stock; exit 0; fi
        say off; exit 0 ;;
    on)
        [ -n "$saved" ] || exit 74
        if ! put; then
            if owned; then detach || exit 36; fi
            mounted && exit 36
            exit 34
        fi
        say active; exit 0 ;;
    apply) ;;
    *) exit 34 ;;
esac
[ -d "$dir" ] || mkdir "$dir" || exit 34
tmp=$(mktemp "$dir/temp.XXXXXXXX") || exit 34
trap 'rm -f "$tmp"' EXIT
case "$1" in
    lhdc)
        # A new list replaces the active one: take Spectrum's section, the last one, out again.
        if [ -n "$active" ]; then sed '/^\[OplusA2dpEnableLhdcV3Codec\]$/,$d' "$target" | sed '$d' > "$tmp"
        else cat "$target" > "$tmp"; fi
        [ "$(file_digest "$tmp")" = "$expected" ] && ! grep -qF '[OplusA2dpEnableLhdcV3Codec]' "$tmp" || exit 35
        printf '\n[OplusA2dpEnableLhdcV3Codec]\nAddressBlacklist=%s\n' "$3" >> "$tmp" || exit 34 ;;
    font) cat > "$tmp" && [ "$(file_digest "$tmp")" = "$3" ] || exit 34 ;;
esac
chmod 0644 "$tmp" && /system/bin/toybox chcon u:object_r:system_file:s0 "$tmp" || exit 34
if [ -n "$active" ]; then
    # The new font is checked by now. Keep the old one until the new one is in place.
    detach || exit 36
    mounted && exit 36
    [ "$(file_digest "$target")" = "$expected" ] || exit 36
elif mounted; then exit 35
fi
[ -z "$saved" ] || mv -f "$source" "$source.old" || exit 36
if ! { mv -f "$tmp" "$source" && put; }; then
    if owned; then detach || exit 36; fi
    mounted && exit 36
    rm -f "$shown"
    if [ -n "$saved" ]; then mv -f "$source.old" "$source" || exit 36; else rm -f "$source"; fi
    [ -z "$active" ] || put || exit 36
    exit 34
fi
rm -f "$source.old"
say active
