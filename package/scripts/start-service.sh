#!/system/bin/sh
# 설치 직후: 재부팅이나 화면 열기 없이 바로 전송을 시작한다.
# 한 번도 실행되지 않은 앱은 부팅 알림을 받지 못하므로, 다음 부팅의 자동 시작을 위해서도 필요하다.
export PATH=/data/nemesis/bin:/sbin:/vendor/bin:/system/sbin:/system/bin:/system/xbin
export LD_LIBRARY_PATH=/vendor/lib:/system/lib
app_id=io.github.skystory.safedrivecarsender
am startservice -n $app_id/.SenderService --es start_reason install >/dev/null 2>&1
exit 0
