#!/system/bin/sh
set -eu
umask 077
key=enable_freeform_support
uid="$(/system/bin/id -u)"
case "$uid" in
    0) state=/data/adb/freeform_window-state ;;
    2000) state=/data/local/tmp/freeform_window-state ;;
    *) echo 'Run as root or in the Shizuku (rish) shell.' >&2; exit 1 ;;
esac
settings() { /system/bin/settings "$@"; }
get() { settings get global "$key"; }
fail() { echo "$*" >&2; exit 1; }

case "${1:-}" in
    status)
        current="$(get)"
        printf '%s=%s\n' "$key" "$current"
        ;;
    enable)
        current="$(get)"
        if [ "$current" = 1 ]; then
            echo 'Freeform setting already enabled.'
            exit 0
        fi
        case "$current" in null|0) ;; *) fail "Unexpected setting value: $current" ;; esac
        if [ ! -f "$state/original" ]; then
            mkdir -p "$state"
            (set -C; printf '%s\n' "$current" > "$state/original") ||
                fail 'Could not save the previous setting.'
        fi
        settings put global "$key" 1
        [ "$(get)" = 1 ] || fail 'Activation did not persist.'
        echo 'Freeform setting enabled. Use launch to test whether the ROM opens a small window.'
        ;;
    restore)
        [ -f "$state/original" ] || { echo 'Nothing to restore.'; exit 0; }
        read -r old < "$state/original"
        current="$(get)"
        case "$old" in null|0) ;; *) fail 'Invalid backup; setting left unchanged.' ;; esac
        if [ "$current" = 1 ]; then
            case "$old" in
                null) settings delete global "$key" >/dev/null ;;
                0) settings put global "$key" 0 ;;
            esac
            [ "$(get)" = "$old" ] || fail 'Restore did not persist.'
        fi
        rm "$state/original"
        echo 'Backup cleared; setting restored or already changed externally.'
        ;;
    launch)
        [ "$#" = 2 ] || fail 'Usage: freeform.sh launch com.example.app'
        case "$2" in
            -*|.*|*.|*..*|*[!a-zA-Z0-9_.]*|'') fail 'Invalid package name.' ;;
            *.*) ;;
            *) fail 'Expected an Android package name.' ;;
        esac
        [ "$(get)" = 1 ] || fail 'Run enable first.'
        exec /system/bin/am start -W --user current --windowingMode 5 \
            -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -p "$2"
        ;;
    *) fail 'Usage: freeform.sh {status|enable|restore|launch PACKAGE}' ;;
esac
