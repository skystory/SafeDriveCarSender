package io.github.skystory.safedrivecarsender;

import android.content.Context;
import android.net.wifi.WifiManager;
import android.os.IBinder;
import android.os.ServiceManager;
import android.os.SystemClock;

import com.hkmc.bcm.BCMManager;
import com.hkmc.telematics.hscan.tm_interface.ITM_HSCANService;

import java.io.File;
import java.lang.reflect.Proxy;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** 안드로이드 없이 PC 에서 돌리는 시험. 실행: bash tests/run.sh */
public final class SenderTests {
    private static int checkedCount;

    public static void main(String[] arguments) throws Exception {
        testPacket();
        testMissingAltitude();
        testPositionTrust();
        testRestartReport();
        testArpParsing();
        testSenderAndAcknowledgement();
        testSpeedReader();
        testBcmScaleEstimator();
        testBcmScaleChecker();
        testLogRotationAndClear();
        testLogAfterPowerLoss();
        testLogOnFullStorage();
        testLogFromOldVersion();
        testMissingWifiService();
        testSettledText();
        testUsbResultMessages();
        System.out.println("모두 통과: " + checkedCount + "개 확인");
    }

    private static void check(boolean condition, String description) {
        checkedCount++;
        if (!condition) throw new AssertionError(description);
    }

    private static CarSnapshot sampleSnapshot() {
        CarSnapshot snapshot = new CarSnapshot();
        snapshot.createdAtWallMs = 1798432200000L;
        snapshot.hasLocation = true;
        snapshot.gpsValid = true;
        snapshot.latitude = 37.5665351;
        snapshot.longitude = 126.9779692;
        snapshot.altitudeM = 38.25;
        snapshot.accuracyM = 4.0f;
        snapshot.gpsSpeedKmh = 61.24f;
        snapshot.gpsFixTimeMs = 1798432199500L;
        snapshot.gpsAgeMs = 500L;
        snapshot.vehicleSpeedKmh = 62.5f;
        snapshot.vehicleSpeedSource = VehicleSpeedReader.SOURCE_HSCAN;
        return snapshot;
    }

    private static void testPacket() {
        Locale.setDefault(Locale.GERMANY);                 // 소수점이 쉼표인 언어에서도 JSON 이 깨지지 않아야 한다
        CarSnapshot snapshot = sampleSnapshot();
        String validJson = CarPacket.toJson(snapshot, "abcd1234", 7);
        check(validJson.contains("\"latitude\":37.5665351,\"longitude\":126.9779692"), "위치 값 " + validJson);
        check(validJson.contains("\"speedKmh\":62.5,\"speedSource\":\"hscan\"}"), "차속 값 " + validJson);
        check(validJson.contains("\"bearingDeg\":null"), "없는 값은 null");
        check(validJson.contains("\"satellitesUsed\":null,\"positionTrusted\":false,\"speedValid\":true"), "위성 수를 모르면 null " + validJson);
        snapshot.usedSatelliteCount = 8;
        snapshot.positionTrusted = true;
        check(CarPacket.toJson(snapshot, "abcd1234", 7).contains("\"satellitesUsed\":8,\"positionTrusted\":true"), "위치 신뢰도");
        snapshot.gpsValid = false;
        snapshot.vehicleSpeedKmh = null;
        String invalidJson = CarPacket.toJson(snapshot, "abcd1234", 8);
        check(invalidJson.contains("\"positionTrusted\":false"), "위치가 끊기면 믿지 않음");
        check(!invalidJson.contains("37.56") && invalidJson.contains("\"latitude\":null"), "오래된 위치는 보내지 않음");
        check(invalidJson.contains("\"speedValid\":false,\"speedKmh\":null,\"speedSource\":null}"), "차속 없음");
        Locale.setDefault(Locale.KOREA);
    }

    private static void testMissingAltitude() {
        for (int usedSatelliteCount : new int[] { -1, 0, 3 }) {
            AltitudeFilter fewSatelliteFilter = new AltitudeFilter();
            for (long nowMs = 0L; nowMs <= 20000L; nowMs += 200L) {
                check(fewSatelliteFilter.filter(0.0, usedSatelliteCount, nowMs) == null, "위성 부족한 고도 0 은 계속 없는 값: " + usedSatelliteCount);
            }
        }
        AltitudeFilter altitudeFilter = new AltitudeFilter();
        check(altitudeFilter.filter(null, 8, 0L) == null, "고도가 없으면 null");
        for (int usedSatelliteCount : new int[] { -1, 0, 2, 3 }) {
            check(altitudeFilter.filter(-16.0, usedSatelliteCount, 0L) == null, "위성이 부족하면 0 이 아닌 고도도 없는 값: " + usedSatelliteCount);
        }
        check(altitudeFilter.filter(38.0, 4, 0L) == 38.0, "위성이 충분하면 고도 그대로");
        check(altitudeFilter.filter(-3.0, 8, 0L) == -3.0, "해수면보다 낮은 고도도 그대로");

        // 터널: 고도 0 이 위성 수보다 먼저 오고(들어갈 때), 위성 수가 고도보다 먼저 온다(나올 때)
        check(altitudeFilter.filter(0.0, 8, 1000L) == null, "들어갈 때 어긋난 0");
        check(altitudeFilter.filter(0.0, 8, 1800L) == null, "들어갈 때 어긋난 0 이 이어짐");
        check(altitudeFilter.filter(0.0, 0, 2000L) == null, "터널 안");
        check(altitudeFilter.filter(0.0, 8, 60000L) == null, "나올 때 어긋난 0 (터널에 있던 시간은 세지 않음)");
        check(altitudeFilter.filter(35.0, 8, 60200L) == 35.0, "나온 뒤 고도");

        // 바닷가: 위성이 충분한 상태로 0 이 이어지면 실제 고도
        check(altitudeFilter.filter(0.0, 8, 70000L) == null, "0 이 막 시작됨");
        check(altitudeFilter.filter(0.0, 8, 70000L + AltitudeFilter.ZERO_CONFIRM_MS - 1L) == null, "확인 시간 직전");
        check(altitudeFilter.filter(0.0, 8, 70000L + AltitudeFilter.ZERO_CONFIRM_MS) == 0.0, "확인 시간이 지나면 실제 0m");
        check(AltitudeFilter.ZERO_CONFIRM_MS > CarLocationReader.FRESH_FIX_MS, "끊긴 위치의 0 이 확인되기 전에 위치가 무효가 됨");

        CarSnapshot snapshot = sampleSnapshot();
        snapshot.altitudeM = null;
        String packetJson = CarPacket.toJson(snapshot, "abcd1234", 9);
        check(packetJson.contains("\"gpsValid\":true") && packetJson.contains("\"altitudeM\":null"), "위치는 보내고 고도만 null " + packetJson);
    }

    /** 1초마다 위치를 넣으며 secondCount 초 동안 달린다. 마지막 판단을 돌려준다. */
    private static boolean drive(PositionTrust positionTrust, double latitude, int usedSatelliteCount, long fromMs, int secondCount) {
        boolean trusted = false;
        for (long nowMs = fromMs; nowMs <= fromMs + secondCount * 1000L; nowMs += 1000L) {
            check(positionTrust.onNewFix(latitude, 127.0, nowMs) == 0.0, "제자리 위치는 바로잡힌 것이 아님");
            trusted = positionTrust.update(usedSatelliteCount, nowMs);
        }
        return trusted;
    }

    private static void testPositionTrust() {
        PositionTrust undergroundTrust = new PositionTrust();
        check(!drive(undergroundTrust, 37.0, 0, 0L, 60), "지하: 위성 없음");
        check(!drive(undergroundTrust, 37.0, 5, 61000L, 60), "위성 4~5개만으로는 믿지 않음");
        undergroundTrust.noteSpeed(20.0);
        double correctionM = undergroundTrust.onNewFix(37.003, 127.0, 122000L);
        check(correctionM > 330.0 && correctionM < 337.0, "바로잡힌 거리 " + correctionM);
        check(!undergroundTrust.update(5, 122000L) && !undergroundTrust.update(5, 126900L), "바로잡힌 직후에는 아직 확인 중");
        check(undergroundTrust.update(5, 127000L), "바로잡힌 뒤 위성 4개 이상이 5초 이어지면 믿음");

        PositionTrust tunnelTrust = new PositionTrust();
        check(!drive(tunnelTrust, 37.0, 9, 0L, 4), "시작 직후");
        check(drive(tunnelTrust, 37.0, 9, 5000L, 1), "위성 6개 이상이 5초 이어지면 믿음");
        check(drive(tunnelTrust, 37.0, 0, 7000L, 179), "터널에서는 3분까지 믿음");
        check(!drive(tunnelTrust, 37.0, 0, 187000L, 1), "위성 없이 3분이 지나면 믿지 않음");
        check(!drive(tunnelTrust, 37.0, 5, 189000L, 60), "다시 확인될 때까지 믿지 않음");

        PositionTrust flickerTrust = new PositionTrust();
        for (int second = 0; second < 60; second++) {
            check(!flickerTrust.update(second % 4 == 0 ? 5 : 7, second * 1000L), "위성 수가 오르내리면 이어진 것이 아님");
        }
        PositionTrust highwayTrust = new PositionTrust();
        highwayTrust.onNewFix(37.0, 127.0, 0L);
        highwayTrust.noteSpeed(110.0);
        highwayTrust.noteSpeed(20.0);
        check(highwayTrust.onNewFix(37.0025, 127.0, 10000L) == 0.0, "10초 끊긴 동안 빨리 달리다 감속해도 바로잡힌 것이 아님");
        highwayTrust.noteSpeed(20.0);
        check(highwayTrust.onNewFix(37.0025, 127.004, 11000L) > 300.0, "동서 방향으로 튄 것도 앎");
        check(!highwayTrust.update(9, 11000L) && highwayTrust.update(9, 16000L), "튄 뒤에는 다시 확인");
    }

    private static void testRestartReport() {
        long nowWallMs = 1798432266000L;
        String rebooted = RestartReport.describe("boot-a", "boot-b", 52300L, nowWallMs - 66000L, nowWallMs, false);
        check(rebooted.startsWith("헤드유닛이 다시 켜짐 — 부팅 후 52초, 직전 기록 ") && rebooted.contains("(66초 전)")
                && rebooted.endsWith("종료 신호 없었음(강제 재부팅이나 전원 차단)"), rebooted);
        check(RestartReport.describe("boot-a", "boot-b", 52300L, nowWallMs, nowWallMs, true).endsWith("종료 신호 있었음"), "정상 종료");
        String appRestarted = RestartReport.describe("boot-a", "boot-a", 900000L, nowWallMs - 1000L, nowWallMs, false);
        check(appRestarted.startsWith("앱만 다시 시작됨") && !appRestarted.contains("종료 신호"), appRestarted);
        check("시작 상태 — 부팅 후 60초".equals(RestartReport.describe("", "boot-a", 60000L, 0L, nowWallMs, false)), "첫 설치");
        check(!RestartReport.describe("boot-a", "boot-b", 9000L, nowWallMs + 5000L, nowWallMs, false).contains("초 전"), "시계가 뒤로 간 경우");
    }

    private static void testArpParsing() throws Exception {
        InetAddress hotspotAddress = InetAddress.getByName("192.168.43.1");
        List<String> arpLines = Arrays.asList(
                "IP address       HW type     Flags       HW address            Mask     Device",
                "192.168.43.25    0x1         0x2         a2:11:22:33:44:55     *        wlan0",
                "192.168.43.26    0x1         0x0         a2:11:22:33:44:56     *        wlan0",
                "192.168.43.27    0x1         0x2         00:00:00:00:00:00     *        wlan0",
                "192.168.0.2      0x1         0x2         a2:11:22:33:44:58     *        eth0",
                "10.0.0.9         0x1         0x2         a2:11:22:33:44:59     *        wlan0",
                "garbage line");
        List<InetAddress> phones = HotspotNetwork.parseConnectedPhones(arpLines, "wlan0", hotspotAddress, 24);
        check(phones.equals(Collections.singletonList(InetAddress.getByName("192.168.43.25"))), "붙은 폰만 고름 " + phones);
        check("192.168.43.255".equals(HotspotNetwork.broadcastAddressOf(hotspotAddress, 24).getHostAddress()), "브로드캐스트 주소");
        check(HotspotNetwork.isHotspotInterfaceName("wlan0") && !HotspotNetwork.isHotspotInterfaceName("eth0")
                && !HotspotNetwork.isHotspotInterfaceName("rmnet0"), "핫스팟 인터페이스 이름");
    }

    private static void testSenderAndAcknowledgement() throws Exception {
        InetAddress hotspotAddress = InetAddress.getByName("127.0.0.1");
        InetAddress phoneAddress = InetAddress.getByName("127.0.0.2");
        InetAddress broadcastAddress = InetAddress.getByName("127.255.255.255");
        try (DatagramSocket phoneSocket = new DatagramSocket(0, phoneAddress)) {
            phoneSocket.setSoTimeout(500);
            PhoneSender phoneSender = new PhoneSender(phoneSocket.getLocalPort());
            check(phoneSender.send("{\"seq\":1}", hotspotAddress, broadcastAddress, Collections.singletonList(phoneAddress), 1000L), "전송");
            DatagramPacket receivedPacket = new DatagramPacket(new byte[2048], 2048);
            phoneSocket.receive(receivedPacket);
            check("{\"seq\":1}".equals(new String(receivedPacket.getData(), 0, receivedPacket.getLength(), StandardCharsets.UTF_8)), "받은 내용");
            check(phoneSender.collectAcknowledgements(1000L) == 0, "확인 전에는 0대");
            byte[] ackBytes = "SAFEDRIVE_ACK 1".getBytes(StandardCharsets.UTF_8);
            phoneSocket.send(new DatagramPacket(ackBytes, ackBytes.length, receivedPacket.getSocketAddress()));
            Thread.sleep(50);
            check(phoneSender.collectAcknowledgements(1100L) == 1, "수신 확인 1대");
            check(phoneSender.collectAcknowledgements(1100L + PhoneSender.ACK_FRESH_MS + 1) == 0, "오래된 확인은 세지 않음");
            check(phoneSender.sentPacketCount() == 1, "보낸 건수");
            phoneSender.send("{\"seq\":2}", InetAddress.getByName("192.0.2.1"), broadcastAddress, Collections.singletonList(phoneAddress), 1200L);
            check(!phoneSender.lastError().isEmpty(), "없는 핫스팟 주소는 오류로 알림");
            check(phoneSender.send("{\"seq\":3}", hotspotAddress, broadcastAddress, Collections.singletonList(phoneAddress), 1400L), "핫스팟이 돌아오면 다시 전송");
            phoneSender.close();
        } catch (SocketTimeoutException notReceived) {
            throw new AssertionError("폰이 받지 못함");
        }
    }

    private static void testSpeedReader() {
        VehicleSpeedReader speedReader = new VehicleSpeedReader(new Context());
        BCMManager.rawSpeed = 60f;
        check(Float.valueOf(60f).equals(speedReader.readSpeedKmh()) && "bcm".equals(speedReader.lastSource()), "hscan 이 없으면 bcm x 1.0");

        ServiceManager.hscanBinder = (IBinder) Proxy.newProxyInstance(SenderTests.class.getClassLoader(),
                new Class<?>[] { IBinder.class }, (proxy, method, methodArguments) -> null);
        ITM_HSCANService.Stub.speedKmh = 88.5f;
        check(Float.valueOf(60f).equals(speedReader.readSpeedKmh()), "5초 전에는 다시 찾지 않음");
        SystemClock.nowMs += 5001L;
        check(Float.valueOf(88.5f).equals(speedReader.readSpeedKmh()) && "hscan".equals(speedReader.lastSource()), "hscan 우선");
        check(ITM_HSCANService.Stub.lastUnit == 0, "단위 0 = km/h");
        check(BCMManager.createdCount == 1, "BCM 은 한 번만 만듦");

        ITM_HSCANService.Stub.speedKmh = 255.5f;
        BCMManager.rawSpeed = 1022f;
        check(speedReader.readSpeedKmh() == null && speedReader.lastSource().isEmpty(), "값 없음 표시는 차속으로 쓰지 않음");
        ITM_HSCANService.Stub.serviceDead = true;
        BCMManager.rawSpeed = 40f;
        check(Float.valueOf(40f).equals(speedReader.readSpeedKmh()), "hscan 이 죽으면 바로 bcm");
        speedReader.setBcmScale(0.5f);
        check(Float.valueOf(20f).equals(speedReader.readSpeedKmh()), "정한 배율을 곱함");
        BCMManager.rawSpeed = Float.NaN;
        check(speedReader.readSpeedKmh() == null && speedReader.failureDetail().contains("잘못된 값"), "NaN 은 차속으로 쓰지 않음");
        ITM_HSCANService.Stub.serviceDead = false;
        ITM_HSCANService.Stub.speedKmh = 21f;
        SystemClock.nowMs += 5001L;
        check(Float.valueOf(21f).equals(speedReader.readSpeedKmh()), "hscan 이 살아나면 복귀");
    }

    private static void testBcmScaleEstimator() {
        // 실차(DN8 HEV) 기록
        BcmScaleEstimator carEstimator = new BcmScaleEstimator();
        float[][] carSamples = { { 66.5f, 66f }, { 59f, 59f }, { 36.5f, 38f }, { 78f, 76f } };
        for (int sampleIndex = 0; sampleIndex < 9; sampleIndex++) {
            carEstimator.addSample(carSamples[sampleIndex % 4][0], carSamples[sampleIndex % 4][1]);
            check(carEstimator.decidedScale() == null, "10번이 되기 전에는 정하지 않음");
        }
        carEstimator.addSample(59f, 59f);
        check(Float.valueOf(1f).equals(carEstimator.decidedScale()), "실차 값은 배율 1.0");

        BcmScaleEstimator stuckEstimator = new BcmScaleEstimator();
        for (float hscanKmh = 20f; hscanKmh <= 120f; hscanKmh += 0.5f) {
            stuckEstimator.addSample(hscanKmh, 120f);
            check(stuckEstimator.decidedScale() == null, "BCM 값이 멈춰 있으면 정하지 않음 " + stuckEstimator.describeSamples());
        }
        BcmScaleEstimator sameSpeedEstimator = new BcmScaleEstimator();
        for (int sampleIndex = 0; sampleIndex < 100; sampleIndex++) sameSpeedEstimator.addSample(60f, 120f);
        check(sameSpeedEstimator.decidedScale() == null, "한 가지 속도만으로는 정하지 않음");

        BcmScaleEstimator mixedEstimator = new BcmScaleEstimator();
        for (int sampleIndex = 0; sampleIndex < 100; sampleIndex++) {
            float hscanKmh = 30f + sampleIndex % 40;
            mixedEstimator.addSample(hscanKmh, sampleIndex % 3 == 0 ? hscanKmh : hscanKmh * 2f);
        }
        check(mixedEstimator.decidedScale() == null, "판정이 섞이면 정하지 않음");
        BcmScaleEstimator otherUnitEstimator = new BcmScaleEstimator();
        for (int sampleIndex = 0; sampleIndex < 100; sampleIndex++) otherUnitEstimator.addSample(30f + sampleIndex, (30f + sampleIndex) * 0.621f);
        check(otherUnitEstimator.decidedScale() == null, "1.0 도 0.5 도 아니면(마일 등) 정하지 않음");
    }

    /** hscan 으로 30~60 km/h 를 천천히 오가며 최대 checkLimit 번 견준다. 끝났을 때까지의 횟수를 돌려준다. */
    private static int driveWithBcmRatio(BcmScaleChecker scaleChecker, float bcmRatio, int checkLimit) {
        for (int checkIndex = 1; checkIndex <= checkLimit; checkIndex++) {
            ITM_HSCANService.Stub.speedKmh = 45f + 15f * (float) Math.sin(checkIndex / 12.0);
            BCMManager.rawSpeed = Math.round(ITM_HSCANService.Stub.speedKmh * bcmRatio);
            SystemClock.nowMs += BcmScaleChecker.CHECK_INTERVAL_MS;
            if (scaleChecker.checkOnce()) return checkIndex;
        }
        return checkLimit + 1;
    }

    private static SenderLog newTemporaryLog() throws Exception {
        return new SenderLog(Files.createTempDirectory("sender-log").toFile(), 99999L, 99999L);
    }

    private static void testBcmScaleChecker() throws Exception {
        IBinder workingHscanBinder = ServiceManager.hscanBinder;
        for (float bcmRatio : new float[] { 1f, 2f }) {
            VehicleSpeedReader sendingReader = new VehicleSpeedReader(new Context());
            SenderLog senderLog = newTemporaryLog();
            BcmScaleChecker scaleChecker = new BcmScaleChecker(new Context(), sendingReader, senderLog);
            check(driveWithBcmRatio(scaleChecker, bcmRatio, 100) <= 100, "배율을 정하고 끝남 " + bcmRatio);
            String expectedLabel = "BCM 배율 " + (bcmRatio == 1f ? "1.0" : "0.5") + " 로 정함 — hscan ";
            check(senderLog.recentEvents().size() == 1 && senderLog.recentEvents().get(0).contains(expectedLabel)
                    && senderLog.recentEvents().get(0).contains("bcm 원래 값 "), "로그 한 줄 " + senderLog.recentEvents());

            // 도중에 hscan 이 끊기면 정한 배율로 이어진다
            ITM_HSCANService.Stub.speedKmh = 60f;
            BCMManager.rawSpeed = 60f * bcmRatio;
            check(Float.valueOf(60f).equals(sendingReader.readSpeedKmh()) && "hscan".equals(sendingReader.lastSource()), "끊기기 전 hscan");
            ITM_HSCANService.Stub.serviceDead = true;
            check(Float.valueOf(60f).equals(sendingReader.readSpeedKmh()) && "bcm".equals(sendingReader.lastSource()), "끊긴 뒤에도 60 km/h " + bcmRatio);
            ITM_HSCANService.Stub.serviceDead = false;
        }

        // hscan 이 처음부터 없으면 견줄 수 없어 1.0 을 쓴다
        ServiceManager.hscanBinder = null;
        VehicleSpeedReader bcmOnlyReader = new VehicleSpeedReader(new Context());
        SenderLog bcmOnlyLog = newTemporaryLog();
        check(driveWithBcmRatio(new BcmScaleChecker(new Context(), bcmOnlyReader, bcmOnlyLog), 1f, 500) > 500, "견줄 값이 없으면 계속 기다림");
        BCMManager.rawSpeed = 60f;
        check(Float.valueOf(60f).equals(bcmOnlyReader.readSpeedKmh()) && bcmOnlyLog.recentEvents().isEmpty(), "hscan 없이 배율 1.0");
        ServiceManager.hscanBinder = workingHscanBinder;

        // 견주는 도중 hscan 이 끊겼다 돌아오면 이어서 정한다
        VehicleSpeedReader reconnectedReader = new VehicleSpeedReader(new Context());
        BcmScaleChecker reconnectedChecker = new BcmScaleChecker(new Context(), reconnectedReader, newTemporaryLog());
        check(driveWithBcmRatio(reconnectedChecker, 2f, 5) > 5, "아직 정하기 전");
        ITM_HSCANService.Stub.serviceDead = true;
        check(driveWithBcmRatio(reconnectedChecker, 2f, 20) > 20, "끊긴 동안에는 견주지 않음");
        BCMManager.rawSpeed = 60f;
        check(Float.valueOf(60f).equals(reconnectedReader.readSpeedKmh()), "정하기 전에 끊기면 1.0");
        ITM_HSCANService.Stub.serviceDead = false;
        check(driveWithBcmRatio(reconnectedChecker, 2f, 100) <= 100, "돌아온 뒤 정함");

        // 속도가 빨리 바뀌거나 20 km/h 보다 느리면 견주지 않는다
        BcmScaleChecker skippedChecker = new BcmScaleChecker(new Context(), new VehicleSpeedReader(new Context()), newTemporaryLog());
        int createdBefore = BCMManager.createdCount;
        for (int checkIndex = 0; checkIndex < 100; checkIndex++) {
            ITM_HSCANService.Stub.speedKmh = checkIndex < 50 ? 25f + checkIndex % 2 * 5f : 19.5f;
            check(!skippedChecker.checkOnce(), "견주지 않음");
        }
        check(BCMManager.createdCount == createdBefore, "BCM 을 읽지도 않음");

        // BCM 을 못 읽거나 값이 엉뚱하면 한 번 알리고 1.0 으로 끝낸다
        BCMManager.rawSpeed = 0f;
        SenderLog undecidedLog = newTemporaryLog();
        check(driveWithBcmRatio(new BcmScaleChecker(new Context(), new VehicleSpeedReader(new Context()), undecidedLog), 0f, 400) <= 400
                && undecidedLog.recentEvents().get(0).contains("정하지 못해 1.0 사용 — hscan"), "BCM 이 늘 0 " + undecidedLog.recentEvents());
        SenderLog unreadableLog = newTemporaryLog();
        check(driveWithBcmRatio(new BcmScaleChecker(new Context(), new VehicleSpeedReader(new Context()), unreadableLog), -1f, 100) <= 100
                && unreadableLog.recentEvents().get(0).contains("확인할 수 없어 1.0 사용"), "BCM 을 못 읽음 " + unreadableLog.recentEvents());
    }

    private static void testLogRotationAndClear() throws Exception {
        File logDirectory = new File(Files.createTempDirectory("sender-log").toFile(), "logs");
        SenderLog senderLog = new SenderLog(logDirectory, 2000L, 2000L);
        for (int lineNumber = 0; lineNumber < 100; lineNumber++) {
            senderLog.event("한글 이벤트 " + lineNumber);
            senderLog.drive(sampleSnapshot());
        }
        senderLog.flush();
        for (String logFileName : new String[] { "event.log", "event.log.old", "drive.csv", "drive.csv.old" }) {
            long fileSize = new File(logDirectory, logFileName).length();
            check(fileSize > 0 && fileSize < 2300L, logFileName + " 크기 " + fileSize);
        }
        List<String> driveLines = Files.readAllLines(new File(logDirectory, "drive.csv").toPath(), StandardCharsets.UTF_8);
        check(SenderLog.DRIVE_HEADER.equals(driveLines.get(0)), "새 파일마다 머리글");
        check(driveLines.get(1).split(",", -1).length == SenderLog.DRIVE_HEADER.split(",").length, "칸 수 일치 " + driveLines.get(1));
        check(senderLog.recentEvents().size() == 60 && senderLog.recentEvents().get(59).endsWith("한글 이벤트 99"), "최근 이벤트 60줄");
        senderLog.close();
        SenderLog reopenedLog = new SenderLog(logDirectory, 2000L, 2000L);
        check(!reopenedLog.recentEvents().isEmpty(), "다시 켜도 지난 이벤트가 보임");
        check(reopenedLog.clear() && logDirectory.list().length == 0, "로그 삭제");
        reopenedLog.event("삭제 뒤 기록");
        check(new File(logDirectory, "event.log").length() > 0 && !reopenedLog.hasWriteFailed(), "삭제 뒤에도 기록");

        File blockedDirectory = new File(logDirectory, "event.log/logs");   // 파일 아래라 만들 수 없는 폴더
        SenderLog blockedLog = new SenderLog(blockedDirectory, 2000L, 2000L);
        blockedLog.event("쓸 수 없음");
        blockedLog.drive(sampleSnapshot());
        check(blockedLog.hasWriteFailed(), "쓰기 실패를 알리고 멈추지 않음");
    }

    private static void testLogAfterPowerLoss() throws Exception {
        File logDirectory = Files.createTempDirectory("sender-log").toFile();
        File driveFile = new File(logDirectory, "drive.csv");
        File eventFile = new File(logDirectory, "event.log");
        Files.write(driveFile.toPath(), (SenderLog.DRIVE_HEADER + "\n2026-12-28 17:00:00.000,1,37.12").getBytes(StandardCharsets.UTF_8));
        Files.write(eventFile.toPath(), "2026-12-28 17:00:00.000  잘린".getBytes(StandardCharsets.UTF_8));
        SenderLog senderLog = new SenderLog(logDirectory, 99999L, 99999L);
        senderLog.drive(sampleSnapshot());
        senderLog.event("다음 부팅");
        senderLog.close();
        List<String> driveLines = Files.readAllLines(driveFile.toPath(), StandardCharsets.UTF_8);
        check(driveLines.size() == 3 && driveLines.get(2).split(",", -1).length == SenderLog.DRIVE_HEADER.split(",").length,
                "잘린 줄 다음은 새 줄에서 시작 " + driveLines);
        check(Files.readAllLines(eventFile.toPath(), StandardCharsets.UTF_8).size() == 2, "이벤트도 새 줄에서 시작");
        SenderLog reopenedLog = new SenderLog(logDirectory, 99999L, 99999L);
        reopenedLog.event("정상 종료 뒤");
        check(Files.readAllLines(eventFile.toPath(), StandardCharsets.UTF_8).size() == 3, "정상 파일에는 빈 줄을 넣지 않음");
    }

    /** 항상 "공간 없음"을 돌려주는 /dev/full 로 저장 공간이 꽉 찬 상태를 만든다(리눅스). */
    private static void testLogOnFullStorage() throws Exception {
        File logDirectory = Files.createTempDirectory("sender-log").toFile();
        File driveFile = new File(logDirectory, "drive.csv");
        Files.createSymbolicLink(driveFile.toPath(), Paths.get("/dev/full"));
        SenderLog senderLog = new SenderLog(logDirectory, 99999L, 99999L);
        senderLog.drive(sampleSnapshot());
        senderLog.flush();
        for (int attempt = 0; attempt < 3; attempt++) {
            check(senderLog.hasWriteFailed(), "실패 표시가 유지됨");
            senderLog.drive(sampleSnapshot());
            senderLog.event("이벤트는 저장됨");
            check(senderLog.hasWriteFailed(), "저장되기 전에는 정상으로 바뀌지 않음");
            senderLog.flush();
        }
        check(driveFile.delete(), "저장 공간 확보");
        senderLog.drive(sampleSnapshot());
        senderLog.flush();
        check(!senderLog.hasWriteFailed(), "공간이 생기면 정상으로 돌아옴");
    }

    private static void testLogFromOldVersion() throws Exception {
        File logDirectory = Files.createTempDirectory("sender-log").toFile();
        File driveFile = new File(logDirectory, "drive.csv");
        String oldHeader = SenderLog.DRIVE_HEADER.replace(",position_trusted", "");
        Files.write(driveFile.toPath(), (oldHeader + "\n2026-12-31 06:00:00.000,1\n").getBytes(StandardCharsets.UTF_8));
        check(driveFile.setLastModified(1798432200000L), "파일 시각");
        SenderLog senderLog = new SenderLog(logDirectory, 99999L, 99999L);
        check(senderLog.lastRecordAtMs() == 1798432200000L, "지난 기록 시각");
        senderLog.drive(sampleSnapshot());
        senderLog.close();
        List<String> driveLines = Files.readAllLines(driveFile.toPath(), StandardCharsets.UTF_8);
        check(driveLines.size() == 2 && SenderLog.DRIVE_HEADER.equals(driveLines.get(0)), "칸이 다른 파일에는 이어 쓰지 않음 " + driveLines);
        check(oldHeader.equals(Files.readAllLines(new File(logDirectory, "drive.csv.old").toPath(), StandardCharsets.UTF_8).get(0)), "지난 기록은 남김");
        new SenderLog(logDirectory, 99999L, 99999L).drive(sampleSnapshot());
        SenderLog reopenedLog = new SenderLog(logDirectory, 99999L, 99999L);
        reopenedLog.drive(sampleSnapshot());
        reopenedLog.close();
        check(Files.readAllLines(driveFile.toPath(), StandardCharsets.UTF_8).size() == 3, "같은 버전이면 이어 씀");
    }

    private static void testMissingWifiService() {
        check(new HotspotNetwork(new Context()).scan() != null, "WifiManager 가 없어도 동작");
        check(new HotspotNetwork(new Context() {
            @Override public Object getSystemService(String serviceName) { throw new NullPointerException("no service"); }
        }).scan() != null, "WifiManager 를 만들지 못해도 동작");
        check(new HotspotNetwork(new Context() {
            @Override public Object getSystemService(String serviceName) { return new WifiManager(); }
        }).scan().hotspotState != CarSnapshot.HOTSPOT_CLIENT_MODE, "Wi-Fi 서비스가 응답하지 못해도 동작");
    }

    private static void testSettledText() {
        SettledText settledText = new SettledText();
        check(!settledText.update("가", 0L, 3000L) && settledText.update("가", 3000L, 3000L), "3초 유지되면 알림");
        check(!settledText.update("나", 3200L, 3000L) && !settledText.update("가", 3400L, 3000L)
                && !settledText.update("가", 9000L, 3000L), "잠깐 바뀐 것은 알리지 않음");
    }

    private static void testUsbResultMessages() {
        check(UsbLogSaver.describeResult("@saved SafeDriveCarSender/20261228-133000\n").contains("20261228-133000"), "저장 위치");
        check(UsbLogSaver.describeResult("@no-usb").contains("찾지 못했습니다"), "USB 없음");
        check(UsbLogSaver.describeResult("").contains("NEMESIS"), "응답 없음");
    }
}
