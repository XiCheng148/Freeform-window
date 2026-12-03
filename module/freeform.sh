#!/system/bin/sh
set -eu
umask 077
key=enable_freeform_support
uid="$(/system/bin/id -u)"
case "$uid" in
    0) state=/data/adb/freeform_window-state ;;
    2000) state=/data/local/tmp/freeform_window-state ;;
    *) echo '請以 Root 權限執行，或改在 Shizuku 的 rish 終端機執行。' >&2; exit 1 ;;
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
            echo '小窗設定已啟用。'
            exit 0
        fi
        case "$current" in null|0) ;; *) fail "無法辨識設定值：$current" ;; esac
        if [ ! -f "$state/original" ]; then
            mkdir -p "$state"
            (set -C; printf '%s\n' "$current" > "$state/original") ||
                fail '無法備份原本的設定。'
        fi
        settings put global "$key" 1
        [ "$(get)" = 1 ] || fail '寫入後讀不到啟用的設定。'
        echo '已啟用小窗設定。請用 launch 測試系統是否會開啟小窗。'
        ;;
    restore)
        [ -f "$state/original" ] || { echo '沒有需要還原的設定。'; exit 0; }
        read -r old < "$state/original"
        current="$(get)"
        case "$old" in null|0) ;; *) fail '備份內容無效，未變更設定。' ;; esac
        if [ "$current" = 1 ]; then
            case "$old" in
                null) settings delete global "$key" >/dev/null ;;
                0) settings put global "$key" 0 ;;
            esac
            [ "$(get)" = "$old" ] || fail '寫入後讀不到還原的設定。'
        fi
        rm "$state/original"
        echo '已清除備份；設定已還原，或先前已由其他方式變更。'
        ;;
    launch)
        [ "$#" = 2 ] || fail '用法：freeform.sh launch com.example.app'
        case "$2" in
            -*|.*|*.|*..*|*[!a-zA-Z0-9_.]*|'') fail '套件名稱無效。' ;;
            *.*) ;;
            *) fail '請輸入 Android 套件名稱。' ;;
        esac
        [ "$(get)" = 1 ] || fail '請先執行 enable。'
        exec /system/bin/am start -W --user current --windowingMode 5 \
            -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -p "$2"
        ;;
    *) fail '用法：freeform.sh {status|enable|restore|launch PACKAGE}' ;;
esac
