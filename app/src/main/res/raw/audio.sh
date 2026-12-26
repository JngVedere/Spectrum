# Only the ColorOS online copy is writable. Never touch the factory policy.
stock=/system_ext/etc/Multimedia_Daemon_List.xml
dir=/data/oplus/multimedia
file=$dir/Multimedia_Daemon_Online_List.xml
[ -d "$dir" ] && [ ! -L "$dir" ] && [ ! -L "$file" ] || exit 20
valid_metadata() {
    [ "$(stat -c '%u:%g:%a' "$1")" = 1000:1000:644 ] &&
    ls -Z "$1" | grep -q 'u:object_r:oplus_multimedia_file:s0'
}
if [ "$1" = read ]; then
    if [ -f "$file" ]; then echo online; source=$file
    elif [ ! -e "$file" ]; then echo stock; source=$stock
    else exit 20; fi
    head -c 1048577 "$source" || exit 20
    exit 0
fi
[ "$1" = save ] && [ "$#" = 3 ] || exit 20
file_digest() { sha256sum "$1" | cut -d' ' -f1; }
unchanged() {
    [ ! -L "$file" ] || return 1
    if [ "$1" = absent ]; then [ ! -e "$file" ]
    else [ -f "$file" ] && valid_metadata "$file" && [ "$(file_digest "$file")" = "$1" ]; fi
}
# audioserver reads the lists when it starts; init brings it back after the kill.
restart_audio() {
    old=$(pidof audioserver) && kill $old || exit 25
    for _ in $(seq 50); do
        sleep 0.2
        new=$(pidof audioserver) && [ "$new" != "$old" ] && exit 0
    done
    exit 25
}
unchanged "$2" || exit 21
umask 077
tmp=$(mktemp -d "$dir/.spectrum.XXXXXXXX") || exit 22
trap 'rm -f "$tmp/new" "$tmp/old"; rmdir "$tmp"' EXIT
if [ "$3" = absent ]; then
    [ "$2" != absent ] && unchanged "$2" || exit 21
    mv "$file" "$tmp/old" || exit 22
    if [ "$(file_digest "$tmp/old")" != "$2" ]; then
        mv "$tmp/old" "$file" || { trap - EXIT; exit 24; }
        exit 21
    fi
    restart_audio
fi
cat > "$tmp/new" && [ "$(file_digest "$tmp/new")" = "$3" ] || exit 22
chown 1000:1000 "$tmp/new" && chmod 0644 "$tmp/new" &&
/system/bin/toybox chcon u:object_r:oplus_multimedia_file:s0 "$tmp/new" && valid_metadata "$tmp/new" || exit 22
if [ "$2" != absent ]; then
    ln "$file" "$tmp/old" || exit 22
fi
unchanged "$2" || exit 21
mv -f "$tmp/new" "$file" || exit 22
[ "$(file_digest "$file")" = "$3" ] && restart_audio
if [ "$2" = absent ]; then rm -f "$file" || exit 24
else mv -f "$tmp/old" "$file" || { trap - EXIT; exit 24; }; fi
unchanged "$2" || exit 24
exit 23
