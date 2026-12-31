package io.github.skystory.safedrivecarsender;

import android.content.Context;
import android.location.GpsSatellite;
import android.location.GpsStatus;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Looper;
import android.os.SystemClock;

/**
 * 헤드유닛의 위치를 안드로이드 LocationManager 의 "gps" 제공자에서 받는다.
 * start() 를 부른 스레드(Looper 가 있어야 함)에서 모든 콜백이 온다.
 */
final class CarLocationReader {
    /** GPS 는 보통 1초마다 온다. 이보다 오래된 위치는 유효하지 않은 것으로 본다. */
    static final long FRESH_FIX_MS = 3000L;
    private static final long UPDATE_INTERVAL_MS = 200L;
    private static final long REGISTER_RETRY_MS = 10000L;

    private final LocationManager locationManager;
    private final SenderLog senderLog;
    private Location latestLocation;
    private long latestFixAtMs;
    private int visibleSatelliteCount = -1;
    private int usedSatelliteCount = -1;
    private boolean registered;
    private long nextRegisterAtMs;
    private String lastRegisterError = "";

    private final LocationListener locationListener = new LocationListener() {
        @Override
        public void onLocationChanged(Location location) {
            if (location == null) return;
            latestLocation = location;
            latestFixAtMs = SystemClock.elapsedRealtime();
        }

        @Override
        public void onStatusChanged(String provider, int status, Bundle extras) { }

        @Override
        public void onProviderEnabled(String provider) {
            senderLog.event("GPS 제공자 켜짐");
        }

        @Override
        public void onProviderDisabled(String provider) {
            senderLog.event("GPS 제공자 꺼짐 — 헤드유닛의 위치 설정 확인 필요");
        }
    };

    private final GpsStatus.Listener satelliteListener = new GpsStatus.Listener() {
        @Override
        public void onGpsStatusChanged(int statusEvent) {
            if (statusEvent != GpsStatus.GPS_EVENT_SATELLITE_STATUS) return;
            GpsStatus gpsStatus = locationManager.getGpsStatus(null);
            if (gpsStatus == null) return;
            int visibleCount = 0;
            int usedCount = 0;
            for (GpsSatellite satellite : gpsStatus.getSatellites()) {
                visibleCount++;
                if (satellite.usedInFix()) usedCount++;
            }
            visibleSatelliteCount = visibleCount;
            usedSatelliteCount = usedCount;
        }
    };

    CarLocationReader(Context context, SenderLog senderLog) {
        this.locationManager = (LocationManager) context.getApplicationContext().getSystemService(Context.LOCATION_SERVICE);
        this.senderLog = senderLog;
    }

    /** 등록이 안 됐으면 등록한다. 주기 작업에서 계속 불러도 된다. */
    void ensureStarted() {
        if (registered) return;
        long nowMs = SystemClock.elapsedRealtime();
        if (nowMs < nextRegisterAtMs) return;
        nextRegisterAtMs = nowMs + REGISTER_RETRY_MS;
        try {
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, UPDATE_INTERVAL_MS, 0f,
                    locationListener, Looper.myLooper());
            registered = true;
            lastRegisterError = "";
            senderLog.event("GPS 수신 시작 — 제공자 목록 " + locationManager.getAllProviders()
                    + ", gps " + (isProviderEnabled() ? "켜짐" : "꺼짐"));
        } catch (RuntimeException registerError) {
            String registerErrorText = registerError.toString();
            if (!registerErrorText.equals(lastRegisterError)) {   // 10초마다 같은 줄로 로그를 채우지 않게
                lastRegisterError = registerErrorText;
                senderLog.event("GPS 수신 시작 실패(10초마다 다시 시도): " + registerErrorText);
            }
            return;
        }
        try {
            locationManager.addGpsStatusListener(satelliteListener);
        } catch (RuntimeException satelliteError) {
            senderLog.event("위성 수를 읽을 수 없음(위치 수신에는 영향 없음): " + satelliteError);
        }
    }

    void stop() {
        locationManager.removeUpdates(locationListener);
        locationManager.removeGpsStatusListener(satelliteListener);
        registered = false;
    }

    boolean isProviderEnabled() {
        try {
            return locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER);
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    /** 이번 실행에서 받은 마지막 위치. 아직 없으면 null. */
    Location latestLocation() {
        return latestLocation;
    }

    /** 마지막 위치를 받은 시각(부팅 후 지난 시간). */
    long latestFixAtMs() {
        return latestFixAtMs;
    }

    /** 마지막 위치를 받은 지 지난 시간. 받은 적이 없으면 -1. */
    long fixAgeMs() {
        return latestLocation == null ? -1L : SystemClock.elapsedRealtime() - latestFixAtMs;
    }

    int visibleSatelliteCount() {
        return visibleSatelliteCount;
    }

    int usedSatelliteCount() {
        return usedSatelliteCount;
    }
}
