package io.github.skystory.safedrivecarsender;

import android.content.Context;
import android.os.Handler;
import android.os.HandlerThread;

/**
 * 달리는 동안 hscan 과 BCM 속도를 견줘 BCM 배율을 정하고, 결과를 event.log 에 한 번만 남긴다.
 * <p>
 * 두 서비스의 응답이 늦어도 0.2초 전송이 밀리지 않도록, 전송과 다른 스레드에서 따로 연결해 읽는다.
 * 결과가 나오면 스레드를 끝낸다.
 */
final class BcmScaleChecker {
    static final long CHECK_INTERVAL_MS = 2000L;
    /** 느리면 1 km/h 차이도 비율이 크게 달라져 견주지 않는다. */
    static final float MIN_COMPARE_SPEED_KMH = 20f;
    /** 두 값은 갱신되는 때가 달라서, 지난번 확인 때보다 이만큼 넘게 바뀌었으면 견주지 않는다. */
    static final float MAX_STEADY_CHANGE_KMH = 2f;
    /** 이만큼 견줘도 정하지 못하면 기본 배율로 끝낸다(약 10분). */
    static final int MAX_SAMPLES = 300;
    /** hscan 은 되는데 BCM 만 이만큼 못 읽으면 끝낸다(약 1분). */
    static final int MAX_UNREADABLE_COUNT = 30;

    private final VehicleSpeedReader sendingReader;
    private final VehicleSpeedReader comparisonReader;
    private final SenderLog senderLog;
    private final BcmScaleEstimator scaleEstimator = new BcmScaleEstimator();
    private Float previousHscanKmh;
    private int unreadableCount;
    private HandlerThread checkThread;

    /** @param sendingReader 폰으로 보낼 차속을 읽는 쪽. 정한 배율을 여기에 넣는다 */
    BcmScaleChecker(Context context, VehicleSpeedReader sendingReader, SenderLog senderLog) {
        this.sendingReader = sendingReader;
        this.comparisonReader = new VehicleSpeedReader(context);
        this.senderLog = senderLog;
    }

    void start() {
        checkThread = new HandlerThread("bcm-scale");   // 우선순위를 낮추면 로그 잠금을 쥔 채 밀려 전송이 기다릴 수 있다
        checkThread.start();
        final Handler checkHandler = new Handler(checkThread.getLooper());
        checkHandler.post(new Runnable() {
            @Override
            public void run() {
                if (isFinished()) checkThread.quit();
                else checkHandler.postDelayed(this, CHECK_INTERVAL_MS);
            }
        });
    }

    /** 비교는 보조 기능이라, 여기서 난 오류로 앱이 꺼져 전송까지 멈추면 안 된다. */
    private boolean isFinished() {
        try {
            return checkOnce();
        } catch (RuntimeException checkError) {
            senderLog.event("BCM 배율 확인 중단 — " + checkError);
            return true;
        }
    }

    void stop() {
        checkThread.quit();
    }

    /** 한 번 견준다. 더 할 일이 없으면 true. */
    boolean checkOnce() {
        Float hscanKmh = comparisonReader.readHscanKmh();
        boolean speedSteady = isSteady(previousHscanKmh, hscanKmh);
        previousHscanKmh = hscanKmh;
        if (!speedSteady || hscanKmh < MIN_COMPARE_SPEED_KMH) return false;

        Float bcmRawSpeed = comparisonReader.readBcmRawSpeed();
        if (bcmRawSpeed == null) {
            unreadableCount++;
            if (unreadableCount < MAX_UNREADABLE_COUNT) return false;
            senderLog.event("BCM 배율을 확인할 수 없어 1.0 사용 — " + comparisonReader.failureDetail());
            return true;
        }
        if (!isSteady(hscanKmh, comparisonReader.readHscanKmh())) return false;   // BCM 응답이 늦은 사이 속도가 바뀜

        scaleEstimator.addSample(hscanKmh, bcmRawSpeed);
        Float decidedScale = scaleEstimator.decidedScale();
        if (decidedScale != null) {
            sendingReader.setBcmScale(decidedScale);
            senderLog.event("BCM 배율 " + decidedScale + " 로 정함 — " + scaleEstimator.describeSamples());
            return true;
        }
        if (scaleEstimator.sampleCount() < MAX_SAMPLES) return false;
        senderLog.event("BCM 배율을 정하지 못해 1.0 사용 — " + scaleEstimator.describeSamples());
        return true;
    }

    private static boolean isSteady(Float earlierKmh, Float laterKmh) {
        return earlierKmh != null && laterKmh != null && Math.abs(laterKmh - earlierKmh) <= MAX_STEADY_CHANGE_KMH;
    }
}
