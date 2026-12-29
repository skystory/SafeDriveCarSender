package io.github.skystory.safedrivecarsender;

/**
 * 위성이 부족하면 헤드유닛은 고도를 "없음" 대신 0 으로 준다. 그 0 을 없는 값(null)으로 바꾼다.
 * <p>
 * 위치와 위성 수는 따로 도착해 잠깐 어긋날 수 있다(터널에 들어가고 나올 때). 그래서 고도 0 은 위성이 충분한 상태로
 * {@link #ZERO_CONFIRM_MS} 동안 이어질 때만 실제 해수면 높이로 본다. 0 이 아닌 고도는 그대로 둔다.
 */
final class AltitudeFilter {
    /** 고도를 계산하려면 위치 계산에 쓰인 위성이 이만큼 있어야 한다. */
    private static final int MIN_SATELLITES_FOR_ALTITUDE = 4;
    /** 위치 유효 시간(CarLocationReader.FRESH_FIX_MS)보다 길어야 끊긴 위치의 0 을 실제 값으로 보지 않는다. */
    static final long ZERO_CONFIRM_MS = 5000L;
    private static final long NOT_STARTED = -1L;

    private long zeroStartedAtMs = NOT_STARTED;

    /**
     * @param reportedAltitudeM  헤드유닛이 준 고도. 없으면 null
     * @param usedSatelliteCount 위치 계산에 쓰인 위성 수. 모르면 -1
     * @param nowMs              부팅 후 지난 시간
     * @return 쓸 수 있는 고도. 없으면 null
     */
    Double filter(Double reportedAltitudeM, int usedSatelliteCount, long nowMs) {
        boolean zeroReported = reportedAltitudeM != null && reportedAltitudeM.doubleValue() == 0.0;
        if (!zeroReported) {
            zeroStartedAtMs = NOT_STARTED;
            return reportedAltitudeM;
        }
        if (usedSatelliteCount < MIN_SATELLITES_FOR_ALTITUDE) {
            zeroStartedAtMs = NOT_STARTED;
            return null;
        }
        if (zeroStartedAtMs == NOT_STARTED) zeroStartedAtMs = nowMs;
        return nowMs - zeroStartedAtMs >= ZERO_CONFIRM_MS ? reportedAltitudeM : null;
    }
}
