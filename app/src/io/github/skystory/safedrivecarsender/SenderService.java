package io.github.skystory.safedrivecarsender;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.location.Location;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.SystemClock;

import java.io.File;
import java.net.InetAddress;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * 0.2초마다 위치와 차속을 읽어 핫스팟에 붙은 폰으로 보내고 로그를 남긴다.
 * 모든 일은 작업 스레드 하나에서 차례로 한다. 화면은 latestSnapshot() 만 읽는다.
 */
public final class SenderService extends Service {
    static final String EXTRA_START_REASON = "start_reason";

    private static final int NOTIFICATION_ID = 7726;
    private static final String PREFERENCES_NAME = "sender";
    private static final String KEY_SENDING_ENABLED = "sending_enabled";
    private static final String KEY_BOOT_ID = "boot_id";
    private static final String KEY_SHUTDOWN_NOTICED = "shutdown_noticed";
    private static final long TICK_MS = 200L;
    private static final long HOTSPOT_SCAN_MS = 2000L;
    private static final long LOG_FLUSH_MS = 5000L;
    private static final long DRIVE_LOG_MOVING_MS = 1000L;
    private static final long DRIVE_LOG_STOPPED_MS = 10000L;
    private static final long SUMMARY_LOG_MS = 60000L;
    private static final long TICK_ERROR_LOG_MS = 60000L;
    private static final long CORRECTION_LOG_MS = 60000L;
    private static final float MOVING_SPEED_KMH = 1f;
    private static final long EVENT_LOG_LIMIT_BYTES = 512L * 1024L;
    private static final long DRIVE_LOG_LIMIT_BYTES = 4L * 1024L * 1024L;

    private static volatile CarSnapshot latestSnapshot;
    private static SenderLog sharedLog;

    private final String sessionId = UUID.randomUUID().toString().substring(0, 8);
    private final StateChangeLogger stateChangeLogger = new StateChangeLogger();
    private final AltitudeFilter altitudeFilter = new AltitudeFilter();
    private final PositionTrust positionTrust = new PositionTrust();
    private HandlerThread workerThread;
    private Handler workerHandler;
    private SenderLog senderLog;
    private CarLocationReader locationReader;
    private VehicleSpeedReader speedReader;
    private BcmScaleChecker bcmScaleChecker;
    private HotspotNetwork hotspotNetwork;
    private PhoneSender phoneSender;
    private HotspotNetwork.ScanResult hotspotScan = new HotspotNetwork.ScanResult();
    private long checkedFixAtMs;
    private long nextCorrectionLogAtMs;
    private long packetSequence;
    private long nextTickAtUptimeMs;
    private long nextHotspotScanAtMs;
    private long lastDriveLogAtMs;
    private long nextFlushAtMs;
    private long nextSummaryAtMs;
    private long summaryStartPacketCount;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            try {
                runTick();
            } catch (RuntimeException tickError) {
                stateChangeLogger.tickFailed(tickError);
            }
            nextTickAtUptimeMs = Math.max(nextTickAtUptimeMs + TICK_MS, SystemClock.uptimeMillis() + 20L);
            workerHandler.postAtTime(this, nextTickAtUptimeMs);
        }
    };

    /** 헤드유닛이 정상 순서로 꺼질 때 온다. 다음에 켜졌을 때 갑자기 꺼진 것인지 구분하는 데 쓴다. */
    private final BroadcastReceiver shutdownReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            preferences(context).edit().putBoolean(KEY_SHUTDOWN_NOTICED, true).commit();   // 곧 꺼지므로 바로 저장한다
            senderLog.event("헤드유닛 종료 신호 받음");
            senderLog.flush();
        }
    };

    /** 가장 최근 상태. 서비스가 아직 한 번도 돌지 않았으면 null. */
    static CarSnapshot latestSnapshot() {
        return latestSnapshot;
    }

    /** 화면과 서비스가 같은 로그를 쓴다(같은 파일을 두 곳에서 따로 열지 않게). */
    static synchronized SenderLog log(Context context) {
        if (sharedLog == null) {
            File logDirectory = new File(context.getApplicationContext().getFilesDir(), "logs");
            sharedLog = new SenderLog(logDirectory, EVENT_LOG_LIMIT_BYTES, DRIVE_LOG_LIMIT_BYTES);
        }
        return sharedLog;
    }

    static boolean isSendingEnabled(Context context) {
        return preferences(context).getBoolean(KEY_SENDING_ENABLED, true);
    }

    static void setSendingEnabled(Context context, boolean sendingEnabled) {
        preferences(context).edit().putBoolean(KEY_SENDING_ENABLED, sendingEnabled).apply();
        log(context).event(sendingEnabled ? "화면에서 전송 켬" : "화면에서 전송 끔");
    }

    private static SharedPreferences preferences(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFERENCES_NAME, MODE_PRIVATE);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        senderLog = log(this);
        String restartReport = takeRestartReport();         // 새 로그를 쓰기 전에 지난 기록의 시각을 본다
        locationReader = new CarLocationReader(this, senderLog);
        speedReader = new VehicleSpeedReader(this);
        hotspotNetwork = new HotspotNetwork(this);
        phoneSender = new PhoneSender(PhoneSender.PHONE_PORT);
        startForeground(NOTIFICATION_ID, buildNotification());
        senderLog.event("서비스 시작 v" + versionName() + " (" + Build.PRODUCT + ", Android " + Build.VERSION.RELEASE
                + ", session " + sessionId + ")");
        senderLog.event(restartReport);
        registerReceiver(shutdownReceiver, new IntentFilter(Intent.ACTION_SHUTDOWN));
        workerThread = new HandlerThread("sender-worker");
        workerThread.start();
        workerHandler = new Handler(workerThread.getLooper());
        nextSummaryAtMs = SystemClock.elapsedRealtime() + SUMMARY_LOG_MS;
        nextTickAtUptimeMs = SystemClock.uptimeMillis();
        workerHandler.post(tick);
        bcmScaleChecker = new BcmScaleChecker(this, speedReader, senderLog);
        bcmScaleChecker.start();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String startReason = intent == null ? "시스템이 다시 켬" : intent.getStringExtra(EXTRA_START_REASON);
        if (startReason != null) senderLog.event("시작 요청: " + startReason);
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        unregisterReceiver(shutdownReceiver);
        bcmScaleChecker.stop();
        workerHandler.post(new Runnable() {
            @Override
            public void run() {
                workerHandler.removeCallbacks(tick);
                locationReader.stop();
                phoneSender.close();
                senderLog.event("서비스 종료");
                senderLog.flush();
                workerThread.quit();
            }
        });
        super.onDestroy();
    }

    private String takeRestartReport() {
        SharedPreferences preferences = preferences(this);
        String currentBootId = RestartReport.readBootId();
        String restartReport = RestartReport.describe(preferences.getString(KEY_BOOT_ID, ""), currentBootId,
                SystemClock.elapsedRealtime(), senderLog.lastRecordAtMs(), System.currentTimeMillis(),
                preferences.getBoolean(KEY_SHUTDOWN_NOTICED, false));
        preferences.edit().putString(KEY_BOOT_ID, currentBootId).putBoolean(KEY_SHUTDOWN_NOTICED, false).apply();
        return restartReport;
    }

    private void runTick() {
        long nowMs = SystemClock.elapsedRealtime();
        locationReader.ensureStarted();
        if (nowMs >= nextHotspotScanAtMs) {
            nextHotspotScanAtMs = nowMs + HOTSPOT_SCAN_MS;
            hotspotScan = hotspotNetwork.scan();
        }
        CarSnapshot snapshot = readVehicle(nowMs);
        sendToPhones(snapshot, nowMs);
        snapshot.logWriteFailed = senderLog.hasWriteFailed();
        latestSnapshot = snapshot;

        stateChangeLogger.compare(snapshot, hotspotScan.phoneAddresses, nowMs);
        writeDriveLog(snapshot, nowMs);
    }

    private CarSnapshot readVehicle(long nowMs) {
        CarSnapshot snapshot = new CarSnapshot();
        snapshot.createdAtElapsedMs = nowMs;
        snapshot.createdAtWallMs = System.currentTimeMillis();
        snapshot.gpsProviderEnabled = locationReader.isProviderEnabled();
        snapshot.gpsAgeMs = locationReader.fixAgeMs();
        snapshot.visibleSatelliteCount = locationReader.visibleSatelliteCount();
        snapshot.usedSatelliteCount = locationReader.usedSatelliteCount();
        Location location = locationReader.latestLocation();
        if (location != null) {
            snapshot.hasLocation = true;
            snapshot.gpsValid = snapshot.gpsAgeMs <= CarLocationReader.FRESH_FIX_MS;
            snapshot.latitude = location.getLatitude();
            snapshot.longitude = location.getLongitude();
            Double reportedAltitudeM = location.hasAltitude() ? location.getAltitude() : null;
            snapshot.altitudeM = altitudeFilter.filter(reportedAltitudeM, snapshot.usedSatelliteCount, nowMs);
            snapshot.accuracyM = location.hasAccuracy() ? location.getAccuracy() : null;
            snapshot.bearingDeg = location.hasBearing() ? location.getBearing() : null;
            snapshot.gpsSpeedKmh = location.hasSpeed() ? location.getSpeed() * 3.6f : null;
            snapshot.gpsFixTimeMs = location.getTime();
        }
        snapshot.vehicleSpeedKmh = speedReader.readSpeedKmh();
        snapshot.vehicleSpeedSource = speedReader.lastSource();
        checkPosition(snapshot, nowMs);
        return snapshot;
    }

    private void checkPosition(CarSnapshot snapshot, long nowMs) {
        float gpsSpeedKmh = snapshot.gpsSpeedKmh == null ? 0f : snapshot.gpsSpeedKmh;
        float vehicleSpeedKmh = snapshot.vehicleSpeedKmh == null ? 0f : snapshot.vehicleSpeedKmh;
        positionTrust.noteSpeed(Math.max(gpsSpeedKmh, vehicleSpeedKmh));
        if (snapshot.hasLocation && locationReader.latestFixAtMs() != checkedFixAtMs) {
            checkedFixAtMs = locationReader.latestFixAtMs();
            double correctionM = positionTrust.onNewFix(snapshot.latitude, snapshot.longitude, checkedFixAtMs);
            if (correctionM > 0.0 && nowMs >= nextCorrectionLogAtMs) {
                nextCorrectionLogAtMs = nowMs + CORRECTION_LOG_MS;
                senderLog.event(String.format(Locale.US, "위치가 한 번에 %.0f m 옮겨짐 — 그 전 위치는 실제와 달랐을 수 있음", correctionM));
            }
        }
        snapshot.positionTrusted = positionTrust.update(snapshot.gpsValid ? snapshot.usedSatelliteCount : -1, nowMs);
    }

    private void sendToPhones(CarSnapshot snapshot, long nowMs) {
        snapshot.sendingEnabled = isSendingEnabled(this);
        snapshot.hotspotState = hotspotScan.hotspotState;
        snapshot.hotspotAddress = hotspotScan.hotspotAddress == null ? "" : hotspotScan.hotspotAddress.getHostAddress();
        snapshot.connectedPhoneCount = hotspotScan.phoneAddresses.size();
        if (snapshot.sendingEnabled && hotspotScan.hotspotState == CarSnapshot.HOTSPOT_ON) {
            String packetJson = CarPacket.toJson(snapshot, sessionId, ++packetSequence);
            phoneSender.send(packetJson, hotspotScan.hotspotAddress, hotspotScan.broadcastAddress,
                    hotspotScan.phoneAddresses, nowMs);
            snapshot.sendError = phoneSender.lastError();
        } else {
            phoneSender.close();
        }
        snapshot.acknowledgedPhoneCount = phoneSender.collectAcknowledgements(nowMs);
        snapshot.sentPacketCount = phoneSender.sentPacketCount();
    }

    private void writeDriveLog(CarSnapshot snapshot, long nowMs) {
        boolean vehicleMoving = snapshot.vehicleSpeedKmh != null && snapshot.vehicleSpeedKmh >= MOVING_SPEED_KMH;
        boolean gpsMoving = snapshot.gpsValid && snapshot.gpsSpeedKmh != null && snapshot.gpsSpeedKmh >= MOVING_SPEED_KMH;
        long driveLogInterval = vehicleMoving || gpsMoving ? DRIVE_LOG_MOVING_MS : DRIVE_LOG_STOPPED_MS;
        if (nowMs - lastDriveLogAtMs >= driveLogInterval) {
            lastDriveLogAtMs = nowMs;
            senderLog.drive(snapshot);
        }
        if (nowMs >= nextFlushAtMs) {
            nextFlushAtMs = nowMs + LOG_FLUSH_MS;
            senderLog.flush();
        }
        if (nowMs >= nextSummaryAtMs) {
            long sentInPeriod = snapshot.sentPacketCount - summaryStartPacketCount;
            if (sentInPeriod > 0) {
                senderLog.event(String.format(Locale.US, "최근 1분: 전송 %d건, 폰 %d대(수신 확인 %d대), GPS %s, 차속 %s",
                        sentInPeriod, snapshot.connectedPhoneCount, snapshot.acknowledgedPhoneCount,
                        gpsSummary(snapshot),
                        snapshot.vehicleSpeedKmh == null ? "없음" : "정상(" + snapshot.vehicleSpeedSource + ")"));
            }
            summaryStartPacketCount = snapshot.sentPacketCount;
            nextSummaryAtMs = nowMs + SUMMARY_LOG_MS;
        }
    }

    private static String gpsSummary(CarSnapshot snapshot) {
        if (!snapshot.gpsValid) return "없음";
        String positionLabel = snapshot.isPositionEstimated() ? "추정" : snapshot.positionTrusted ? "정상" : "확인 중";
        return positionLabel + "(위성 " + (snapshot.usedSatelliteCount < 0 ? "?" : snapshot.usedSatelliteCount + "개") + ")";
    }

    private Notification buildNotification() {
        Intent openScreen = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return new Notification.Builder(this)
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle(getString(R.string.app_name))
                .setContentText("GPS·차속을 핫스팟에 연결된 휴대폰으로 보냅니다")
                .setContentIntent(PendingIntent.getActivity(this, 0, openScreen, PendingIntent.FLAG_UPDATE_CURRENT))
                .setPriority(Notification.PRIORITY_MIN)
                .setOngoing(true)
                .build();
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception unknown) {
            return "?";
        }
    }

    /** 값이 바뀔 때만 이벤트 로그를 남긴다. 순간적인 끊김으로 로그가 넘치지 않게 3초 유지된 변화만 적는다. */
    private final class StateChangeLogger {
        private static final long SETTLE_MS = 3000L;
        private final SettledText gpsText = new SettledText();
        private final SettledText speedText = new SettledText();
        private final SettledText hotspotText = new SettledText();
        private final SettledText phoneText = new SettledText();
        private final SettledText acknowledgedText = new SettledText();
        private final SettledText sendErrorText = new SettledText();
        private long nextTickErrorLogAtMs;

        void compare(CarSnapshot snapshot, List<InetAddress> phoneAddresses, long nowMs) {
            logIfSettled(gpsText, gpsState(snapshot), nowMs);
            // 실패 이유에는 계속 바뀌는 값이 들어갈 수 있어, 바뀌었는지는 출처로만 본다
            if (speedText.update("출처 " + snapshot.vehicleSpeedSource, nowMs, SETTLE_MS)) {
                senderLog.event(snapshot.vehicleSpeedKmh != null ? "차속 읽는 중 — 출처 " + snapshot.vehicleSpeedSource
                        : "차속을 읽을 수 없음 — " + speedReader.failureDetail());
            }
            logIfSettled(hotspotText, hotspotLabel(snapshot), nowMs);
            StringBuilder phoneList = new StringBuilder("핫스팟에 붙은 폰 " + phoneAddresses.size() + "대");
            for (InetAddress phoneAddress : phoneAddresses) phoneList.append(' ').append(phoneAddress.getHostAddress());
            logIfSettled(phoneText, phoneList.toString(), nowMs);
            logIfSettled(acknowledgedText, "수신 확인을 보내는 폰 " + snapshot.acknowledgedPhoneCount + "대", nowMs);
            logIfSettled(sendErrorText, snapshot.sendError.isEmpty() ? "전송 오류 없음" : snapshot.sendError, nowMs);
        }

        private String gpsState(CarSnapshot snapshot) {
            if (!snapshot.gpsValid) return snapshot.gpsProviderEnabled ? "GPS 위치 없음(신호 대기)" : "GPS 위치 없음(위치 설정 꺼짐)";
            if (snapshot.isPositionEstimated()) return "GPS 추정 위치(위성 부족)";
            return snapshot.positionTrusted ? "GPS 위치 수신 중" : "GPS 위치 확인 중(실제와 다를 수 있음)";
        }

        void tickFailed(RuntimeException tickError) {
            long nowMs = SystemClock.elapsedRealtime();
            if (nowMs < nextTickErrorLogAtMs) return;       // 0.2초마다 반복돼도 로그는 1분에 한 줄
            nextTickErrorLogAtMs = nowMs + TICK_ERROR_LOG_MS;
            StackTraceElement[] stackTrace = tickError.getStackTrace();
            senderLog.event("주기 작업 오류: " + tickError + (stackTrace.length > 0 ? " @ " + stackTrace[0] : ""));
        }

        private void logIfSettled(SettledText settledText, String currentText, long nowMs) {
            if (settledText.update(currentText, nowMs, SETTLE_MS)) senderLog.event(currentText);
        }
    }

    static String hotspotLabel(CarSnapshot snapshot) {
        switch (snapshot.hotspotState) {
            case CarSnapshot.HOTSPOT_ON: return "핫스팟 켜짐 " + snapshot.hotspotAddress;
            case CarSnapshot.HOTSPOT_CLIENT_MODE: return "핫스팟 아님(차가 다른 Wi-Fi 에 연결됨) — 전송 안 함";
            default: return "핫스팟 꺼짐";
        }
    }
}
