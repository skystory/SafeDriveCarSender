package io.github.skystory.safedrivecarsender;

/**
 * 헤드유닛이 준 위치를 믿어도 되는지 판단한다.
 * <p>
 * 헤드유닛은 위성이 없어도 바퀴 회전 등으로 추정한 위치를 오차 3 m 로 알려 준다. 터널처럼 짧은 구간에서는 잘 맞지만,
 * 지하에서 출발하면 수백 m 틀린 채로 가다가 위성이 잡힌 뒤 한 번에 바로잡힌다(실차 기록 329 m, 519 m).
 * 그래서 시작한 뒤에는 아래 둘 중 하나가 {@link #CONFIRM_MS} 동안 이어져야 믿는다.
 * <ul>
 * <li>위치 계산에 쓰인 위성이 {@link #MIN_SATELLITES_TO_CONFIRM} 개 이상</li>
 * <li>위치가 한 번에 바로잡힌 뒤 위성이 {@link #MIN_SATELLITES_FOR_FIX} 개 이상</li>
 * </ul>
 * 한 번 믿으면 위성이 부족해도 {@link #LOST_AFTER_MS} 까지는 그대로 믿는다(터널).
 */
final class PositionTrust {
    /** 위치와 고도를 계산하려면 위성이 이만큼 있어야 한다. */
    static final int MIN_SATELLITES_FOR_FIX = 4;
    static final int MIN_SATELLITES_TO_CONFIRM = 6;
    static final long CONFIRM_MS = 5000L;
    static final long LOST_AFTER_MS = 180000L;
    /** 달린 거리보다 이만큼 더 움직였으면 위치가 바로잡힌 것으로 본다. */
    static final double CORRECTION_DISTANCE_M = 100.0;
    private static final double METERS_PER_DEGREE = 111195.0;
    private static final long NOT_STARTED = -1L;

    private boolean trusted;
    private boolean corrected;
    private long confirmingSinceMs = NOT_STARTED;
    private long fewSatellitesSinceMs = NOT_STARTED;
    private boolean hasPreviousFix;
    private long previousFixAtMs;
    private double previousLatitude;
    private double previousLongitude;
    /** 지난 위치를 받은 뒤 가장 빨랐던 속도. 위치가 끊긴 동안 달린 거리를 가늠한다. */
    private double fastestSpeedKmh;

    /** 주기마다, 새 위치를 넣기 전에 부른다. speedKmh 는 차속과 GPS 속도 중 큰 값. */
    void noteSpeed(double speedKmh) {
        fastestSpeedKmh = Math.max(fastestSpeedKmh, speedKmh);
    }

    /**
     * 새 위치를 받을 때마다 부른다.
     *
     * @return 위치가 한 번에 바로잡힌 거리(m). 바로잡힌 것이 아니면 0
     */
    double onNewFix(double latitude, double longitude, long fixAtMs) {
        double correctionM = 0.0;
        if (hasPreviousFix) {
            double movedM = distanceM(previousLatitude, previousLongitude, latitude, longitude);
            double drivableM = fastestSpeedKmh / 3.6 * (fixAtMs - previousFixAtMs) / 1000.0;
            if (movedM > drivableM + CORRECTION_DISTANCE_M) correctionM = movedM;
        }
        hasPreviousFix = true;
        previousFixAtMs = fixAtMs;
        previousLatitude = latitude;
        previousLongitude = longitude;
        fastestSpeedKmh = 0.0;
        if (correctionM > 0.0) {
            trusted = false;
            corrected = true;
            confirmingSinceMs = NOT_STARTED;
        }
        return correctionM;
    }

    /**
     * 주기마다 부른다.
     *
     * @param usedSatelliteCount 위치 계산에 쓰인 위성 수. 모르거나 위치가 끊겼으면 -1
     * @return 위치를 믿어도 되는지
     */
    boolean update(int usedSatelliteCount, long nowMs) {
        if (usedSatelliteCount < MIN_SATELLITES_FOR_FIX) {
            corrected = false;
            confirmingSinceMs = NOT_STARTED;
            if (fewSatellitesSinceMs == NOT_STARTED) fewSatellitesSinceMs = nowMs;
            if (nowMs - fewSatellitesSinceMs >= LOST_AFTER_MS) trusted = false;
            return trusted;
        }
        fewSatellitesSinceMs = NOT_STARTED;
        if (corrected || usedSatelliteCount >= MIN_SATELLITES_TO_CONFIRM) {
            if (confirmingSinceMs == NOT_STARTED) confirmingSinceMs = nowMs;
            if (nowMs - confirmingSinceMs >= CONFIRM_MS) trusted = true;
        } else {
            confirmingSinceMs = NOT_STARTED;
        }
        return trusted;
    }

    /** 수백 m 를 가리는 데 쓰므로 평면으로 계산해도 충분하다. */
    private static double distanceM(double fromLatitude, double fromLongitude, double toLatitude, double toLongitude) {
        double northM = (toLatitude - fromLatitude) * METERS_PER_DEGREE;
        double eastM = (toLongitude - fromLongitude) * METERS_PER_DEGREE * Math.cos(Math.toRadians(fromLatitude));
        return Math.sqrt(northM * northM + eastM * eastM);
    }
}
