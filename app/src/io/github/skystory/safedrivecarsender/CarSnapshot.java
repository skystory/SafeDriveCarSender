package io.github.skystory.safedrivecarsender;

/** 한 시점의 차량 값과 전송 상태. 서비스가 만들고 화면·패킷·로그가 함께 쓴다. */
final class CarSnapshot {
    /** 핫스팟 상태 */
    static final int HOTSPOT_OFF = 0;
    static final int HOTSPOT_ON = 1;
    static final int HOTSPOT_CLIENT_MODE = 2;

    long createdAtElapsedMs;
    long createdAtWallMs;

    // 위치. gpsValid 가 false 면 마지막으로 받은 값이라 화면에만 흐리게 보여 주고 폰에는 보내지 않는다
    boolean gpsProviderEnabled;
    boolean gpsValid;
    boolean hasLocation;
    double latitude;
    double longitude;
    Double altitudeM;
    Float accuracyM;
    Float bearingDeg;
    Float gpsSpeedKmh;
    long gpsFixTimeMs;
    long gpsAgeMs = -1L;
    int visibleSatelliteCount = -1;
    int usedSatelliteCount = -1;
    /** 위치가 실제와 크게 다르지 않다고 확인됐는지. 판단 방법은 PositionTrust. */
    boolean positionTrusted;

    // 차속
    Float vehicleSpeedKmh;
    String vehicleSpeedSource = "";

    // 전송
    boolean sendingEnabled;
    int hotspotState;
    String hotspotAddress = "";
    int connectedPhoneCount;
    int acknowledgedPhoneCount;
    long sentPacketCount;
    String sendError = "";
    boolean logWriteFailed;

    /** 위성 없이 추정한 위치인지. 위성 수를 모르는 경우도 포함한다. */
    boolean isPositionEstimated() {
        return usedSatelliteCount < PositionTrust.MIN_SATELLITES_FOR_FIX;
    }
}
