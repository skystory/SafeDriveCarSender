package io.github.skystory.safedrivecarsender;

import java.util.Locale;

/**
 * BCM 속도에 곱할 배율이 1.0(이미 km/h)인지 0.5(1 km/h 가 2 로 옴)인지, hscan 속도와 여러 번 견줘 정한다.
 * <p>
 * 아래를 모두 채워야 정하고, 애매하면 {@link #DEFAULT_SCALE} 을 그대로 쓴다.
 * <ul>
 * <li>같은 판정이 {@link #MIN_AGREED_SAMPLES} 번 이상이고 전체의 {@link #MIN_AGREED_PERCENT} % 이상</li>
 * <li>그 판정이 나온 속도 중 가장 빠른 값이 가장 느린 값의 {@link #MIN_SPEED_SPREAD} 배 이상.
 *     BCM 값이 한 숫자에 멈춰 있으면 비율이 우연히 맞는 속도 범위가 이보다 좁아서 걸러진다</li>
 * </ul>
 */
final class BcmScaleEstimator {
    static final float DEFAULT_SCALE = 1.0f;
    static final float HALF_SCALE = 0.5f;
    static final int MIN_AGREED_SAMPLES = 10;
    static final int MIN_AGREED_PERCENT = 80;
    static final float MIN_SPEED_SPREAD = 1.25f;
    /** bcm × 배율이 hscan 과 이 비율 안에서 같으면 맞는 배율로 본다. */
    private static final float MATCH_TOLERANCE = 0.1f;

    private final ScaleCandidate kmhCandidate = new ScaleCandidate(DEFAULT_SCALE);
    private final ScaleCandidate halfCandidate = new ScaleCandidate(HALF_SCALE);
    private int sampleCount;
    private float lastHscanKmh;
    private float lastBcmRawSpeed;

    /** 같은 때에 읽은 두 값을 하나 더한다. hscanKmh 는 0 보다 커야 한다. */
    void addSample(float hscanKmh, float bcmRawSpeed) {
        sampleCount++;
        lastHscanKmh = hscanKmh;
        lastBcmRawSpeed = bcmRawSpeed;
        kmhCandidate.compare(hscanKmh, bcmRawSpeed);
        halfCandidate.compare(hscanKmh, bcmRawSpeed);
    }

    int sampleCount() {
        return sampleCount;
    }

    /** 정한 배율. 아직 정하지 못했으면 null. */
    Float decidedScale() {
        if (kmhCandidate.isConfirmed(sampleCount)) return kmhCandidate.scale;
        if (halfCandidate.isConfirmed(sampleCount)) return halfCandidate.scale;
        return null;
    }

    /** 로그용: 마지막으로 견준 두 원래 값과 판정 횟수. */
    String describeSamples() {
        return String.format(Locale.US, "hscan %.1f, bcm 원래 값 %.1f (%d번 비교: 1.0 %d번, 0.5 %d번)",
                lastHscanKmh, lastBcmRawSpeed, sampleCount, kmhCandidate.agreedCount, halfCandidate.agreedCount);
    }

    /** 배율 후보 하나와, 그 배율이 맞았던 기록. */
    private static final class ScaleCandidate {
        private final float scale;
        private int agreedCount;
        private float slowestAgreedKmh = Float.MAX_VALUE;
        private float fastestAgreedKmh;

        ScaleCandidate(float scale) {
            this.scale = scale;
        }

        void compare(float hscanKmh, float bcmRawSpeed) {
            if (Math.abs(bcmRawSpeed * scale - hscanKmh) > hscanKmh * MATCH_TOLERANCE) return;
            agreedCount++;
            slowestAgreedKmh = Math.min(slowestAgreedKmh, hscanKmh);
            fastestAgreedKmh = Math.max(fastestAgreedKmh, hscanKmh);
        }

        boolean isConfirmed(int sampleCount) {
            return agreedCount >= MIN_AGREED_SAMPLES
                    && agreedCount * 100 >= sampleCount * MIN_AGREED_PERCENT
                    && fastestAgreedKmh >= slowestAgreedKmh * MIN_SPEED_SPREAD;
        }
    }
}
