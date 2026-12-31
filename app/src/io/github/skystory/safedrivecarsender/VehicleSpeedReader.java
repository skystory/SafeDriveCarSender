package io.github.skystory.safedrivecarsender;

import android.content.Context;
import android.os.IBinder;
import android.os.SystemClock;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/**
 * 차속(km/h)을 순정 시스템 서비스에서 직접 읽는다(읽기 전용, HMG-API 를 쓰지 않음).
 * <ol>
 * <li>tm_hscan_service 의 getCarSpeed((byte) 0) — 계기판 표시 속도, km/h</li>
 * <li>안 되면 BCMManager.getSpeed_KMHUnit() × 배율. 이미 km/h 로 오는 차와 1 km/h 가 2 로 오는 차가 있어
 *     배율은 BcmScaleChecker 가 달리는 동안 정한다</li>
 * </ol>
 * 함수는 번호가 아니라 이름으로 찾는다. 번호는 펌웨어마다 다를 수 있다.
 */
final class VehicleSpeedReader {
    static final String SOURCE_HSCAN = "hscan";
    private static final String SOURCE_BCM = "bcm";

    private static final String HSCAN_SERVICE_NAME = "tm_hscan_service";
    private static final String HSCAN_STUB_CLASS = "com.hkmc.telematics.hscan.tm_interface.ITM_HSCANService$Stub";
    private static final String BCM_MANAGER_CLASS = "com.hkmc.bcm.BCMManager";
    private static final byte UNIT_KMH = 0;
    /** 표시 속도는 0.5 단위 9비트라 255 이상은 "값 없음"으로 본다. */
    private static final float INVALID_SPEED_KMH = 255f;
    private static final long LOOKUP_RETRY_MS = 5000L;

    private final Context appContext;
    private Object hscanService;
    private Method hscanSpeedMethod;
    private Object bcmManager;
    private Method bcmSpeedMethod;
    private volatile float bcmScale = BcmScaleEstimator.DEFAULT_SCALE;   // 정하는 쪽은 다른 스레드
    private long nextHscanLookupAtMs;
    private long nextBcmLookupAtMs;
    private String lastSource = "";
    private String hscanFailure = "";
    private String bcmFailure = "";

    VehicleSpeedReader(Context context) {
        appContext = context.getApplicationContext();
    }

    /** 현재 차속. 읽지 못하면 null. */
    Float readSpeedKmh() {
        Float hscanSpeedKmh = readHscanKmh();
        if (hscanSpeedKmh != null) {
            lastSource = SOURCE_HSCAN;
            return hscanSpeedKmh;
        }
        Float bcmRawSpeed = readBcmRawSpeed();
        if (bcmRawSpeed != null && isPlausibleSpeed(bcmRawSpeed * bcmScale)) {
            lastSource = SOURCE_BCM;
            return bcmRawSpeed * bcmScale;
        }
        if (bcmRawSpeed != null) bcmFailure = "잘못된 값 " + bcmRawSpeed;
        lastSource = "";
        return null;
    }

    /** BCM 속도에 곱할 배율. 다른 스레드에서 불러도 된다. */
    void setBcmScale(float bcmScale) {
        this.bcmScale = bcmScale;
    }

    /** 계기판 표시 속도. 읽지 못하면 null. */
    Float readHscanKmh() {
        long nowMs = SystemClock.elapsedRealtime();
        if (hscanSpeedMethod == null && nowMs >= nextHscanLookupAtMs) {
            nextHscanLookupAtMs = nowMs + LOOKUP_RETRY_MS;
            connectHscan();
        }
        return readHscanSpeed();
    }

    /** 배율을 곱하지 않은 BCM 값. 읽지 못하면 null. */
    Float readBcmRawSpeed() {
        long nowMs = SystemClock.elapsedRealtime();
        if (bcmSpeedMethod == null && nowMs >= nextBcmLookupAtMs) {
            nextBcmLookupAtMs = nowMs + LOOKUP_RETRY_MS;
            connectBcm();
        }
        if (bcmSpeedMethod == null) return null;
        try {
            float bcmRawSpeed = ((Number) bcmSpeedMethod.invoke(bcmManager)).floatValue();
            if (bcmRawSpeed >= 0f && !Float.isInfinite(bcmRawSpeed)) {      // NaN 도 걸러진다
                bcmFailure = "";
                return bcmRawSpeed;
            }
            bcmFailure = "잘못된 값 " + bcmRawSpeed;
        } catch (Throwable readError) {
            bcmFailure = describe(readError);
            bcmSpeedMethod = null;
        }
        return null;
    }

    /** 마지막으로 읽은 출처. 읽지 못했으면 빈 문자열. */
    String lastSource() {
        return lastSource;
    }

    /** 로그용: 두 출처가 각각 왜 안 되는지. */
    String failureDetail() {
        return "hscan=" + (hscanFailure.isEmpty() ? "정상" : hscanFailure)
                + ", bcm=" + (bcmFailure.isEmpty() ? "정상" : bcmFailure);
    }

    private static boolean isPlausibleSpeed(float speedKmh) {
        return !Float.isNaN(speedKmh) && speedKmh >= 0f && speedKmh < INVALID_SPEED_KMH;
    }

    private void connectHscan() {
        try {
            IBinder hscanBinder = (IBinder) Class.forName("android.os.ServiceManager")
                    .getMethod("getService", String.class).invoke(null, HSCAN_SERVICE_NAME);
            if (hscanBinder == null) {
                hscanFailure = "서비스 없음";
                return;
            }
            Object connectedService = Class.forName(HSCAN_STUB_CLASS)
                    .getMethod("asInterface", IBinder.class).invoke(null, hscanBinder);
            hscanSpeedMethod = connectedService.getClass().getMethod("getCarSpeed", byte.class);
            hscanSpeedMethod.setAccessible(true);          // Stub$Proxy 는 공개 클래스가 아니다
            hscanService = connectedService;
            hscanFailure = "";
        } catch (Throwable connectError) {                 // 라이브러리가 없으면 NoClassDefFoundError 도 온다
            hscanSpeedMethod = null;
            hscanFailure = describe(connectError);
        }
    }

    private void connectBcm() {
        try {
            Class<?> bcmManagerClass = Class.forName(BCM_MANAGER_CLASS);
            Object connectedManager = bcmManagerClass.getConstructor(Context.class).newInstance(appContext);
            bcmSpeedMethod = bcmManagerClass.getMethod("getSpeed_KMHUnit");
            bcmManager = connectedManager;
            bcmFailure = "";
        } catch (Throwable connectError) {
            bcmSpeedMethod = null;
            bcmFailure = describe(connectError);
        }
    }

    private Float readHscanSpeed() {
        if (hscanSpeedMethod == null) return null;
        try {
            float speedKmh = ((Number) hscanSpeedMethod.invoke(hscanService, UNIT_KMH)).floatValue();
            if (isPlausibleSpeed(speedKmh)) {
                hscanFailure = "";
                return speedKmh;
            }
            hscanFailure = "잘못된 값 " + speedKmh;
        } catch (Throwable readError) {
            hscanFailure = describe(readError);
            hscanSpeedMethod = null;                       // 서비스가 다시 시작됐을 수 있어 새로 연결한다
        }
        return null;
    }

    private static String describe(Throwable error) {
        Throwable cause = error instanceof InvocationTargetException && error.getCause() != null ? error.getCause() : error;
        String message = cause.getMessage();
        return cause.getClass().getSimpleName() + (message == null ? "" : "(" + message + ")");
    }
}
