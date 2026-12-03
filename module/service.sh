#!/system/bin/sh
MODDIR=${0%/*}
i=0
while [ "$(/system/bin/getprop sys.boot_completed)" != 1 ]; do
    [ "$i" -lt 120 ] || exit 1
    sleep 2
    i=$((i + 1))
done
[ ! -e "$MODDIR/disable" ] && [ ! -e "$MODDIR/remove" ] || exit 0
/system/bin/sh "$MODDIR/freeform.sh" enable 2>&1 | /system/bin/log -t FreeformWindow
