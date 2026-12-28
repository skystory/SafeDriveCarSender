#!/system/bin/sh
# 로그를 꽂혀 있는 USB 에 복사한다. 앱이 NEMESIS root 명령으로 부른다.
#   사용: save-usb.sh <로그 폴더> <저장 시각 yyyyMMdd-HHmmss>
#   결과 한 줄: @saved <USB 안의 폴더> | @no-usb | @no-log | @failed
# 이 헤드유닛에 있는 명령만 쓴다(grep·sed·printf·basename 등이 없음).
# 아래 두 경로는 PC 시험에서만 바꾼다.
MOUNTS_FILE=${MOUNTS_FILE:-/proc/mounts}
USB_ROOTS=${USB_ROOTS:-/storage/usb0 /storage/usb1 /storage/usb2 /storage/usb3}
log_directory=$1
saved_at=$2
folder_name=SafeDriveCarSender

has_log=0
for log_name in event.log event.log.old drive.csv drive.csv.old; do
    [ -s "$log_directory/$log_name" ] && has_log=1
done
if [ $has_log -eq 0 ]; then echo "@no-log"; exit 1; fi

usb_found=0
for usb_root in $USB_ROOTS; do
    usb_mounted=0
    while read -r mount_device mount_point mount_rest; do
        [ "$mount_point" = "$usb_root" ] && { usb_mounted=1; break; }
    done < "$MOUNTS_FILE"
    [ $usb_mounted -eq 1 ] || continue
    usb_found=1

    target_folder=$folder_name/$saved_at
    mkdir -p "$usb_root/$target_folder" 2>/dev/null || continue
    copy_failed=0
    for log_name in event.log event.log.old drive.csv drive.csv.old; do
        [ -s "$log_directory/$log_name" ] || continue
        cat "$log_directory/$log_name" > "$usb_root/$target_folder/$log_name" 2>/dev/null || { copy_failed=1; break; }
    done
    sync
    if [ $copy_failed -eq 0 ]; then echo "@saved $target_folder"; exit 0; fi
done
if [ $usb_found -eq 1 ]; then echo "@failed"; else echo "@no-usb"; fi
exit 1
