#!/system/bin/sh
# 제거 직전: 서비스를 멈춘다. 앱과 앱 안의 로그는 NEMESIS 가 앱을 제거할 때 함께 지워진다.
export PATH=/data/nemesis/bin:/sbin:/vendor/bin:/system/sbin:/system/bin:/system/xbin
export LD_LIBRARY_PATH=/vendor/lib:/system/lib
am force-stop io.github.skystory.safedrivecarsender >/dev/null 2>&1
exit 0
