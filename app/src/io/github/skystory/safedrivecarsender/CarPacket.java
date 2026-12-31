package io.github.skystory.safedrivecarsender;

import java.util.Locale;

/** 폰으로 보내는 JSON 한 건. 형식은 docs/PROTOCOL.md. */
final class CarPacket {
    private static final String PACKET_TYPE = "safedrive-car";
    private static final int PROTOCOL_VERSION = 1;

    private CarPacket() { }

    static String toJson(CarSnapshot snapshot, String sessionId, long sequence) {
        boolean gpsValid = snapshot.gpsValid;
        StringBuilder json = new StringBuilder(450);
        json.append("{\"type\":\"").append(PACKET_TYPE).append('"');
        json.append(",\"version\":").append(PROTOCOL_VERSION);
        json.append(",\"session\":\"").append(sessionId).append('"');
        json.append(",\"seq\":").append(sequence);
        json.append(",\"sentAtMs\":").append(snapshot.createdAtWallMs);
        json.append(",\"gpsValid\":").append(gpsValid);
        appendNumber(json, "latitude", gpsValid ? snapshot.latitude : null, 7);
        appendNumber(json, "longitude", gpsValid ? snapshot.longitude : null, 7);
        appendNumber(json, "altitudeM", gpsValid ? snapshot.altitudeM : null, 1);
        appendNumber(json, "accuracyM", gpsValid ? snapshot.accuracyM : null, 1);
        appendNumber(json, "bearingDeg", gpsValid ? snapshot.bearingDeg : null, 1);
        appendNumber(json, "gpsSpeedKmh", gpsValid ? snapshot.gpsSpeedKmh : null, 1);
        json.append(",\"gpsFixTimeMs\":").append(gpsValid ? String.valueOf(snapshot.gpsFixTimeMs) : "null");
        json.append(",\"gpsAgeMs\":").append(gpsValid ? String.valueOf(snapshot.gpsAgeMs) : "null");
        json.append(",\"satellitesUsed\":").append(snapshot.usedSatelliteCount >= 0 ? String.valueOf(snapshot.usedSatelliteCount) : "null");
        json.append(",\"positionTrusted\":").append(gpsValid && snapshot.positionTrusted);
        json.append(",\"speedValid\":").append(snapshot.vehicleSpeedKmh != null);
        appendNumber(json, "speedKmh", snapshot.vehicleSpeedKmh, 1);
        json.append(",\"speedSource\":");
        if (snapshot.vehicleSpeedKmh != null) json.append('"').append(snapshot.vehicleSpeedSource).append('"');
        else json.append("null");
        return json.append('}').toString();
    }

    /** JSON 에는 NaN·무한대가 없으므로 null 로 보낸다. 소수점은 언어 설정과 관계없이 항상 점이다. */
    private static void appendNumber(StringBuilder json, String fieldName, Number fieldValue, int decimalPlaces) {
        json.append(",\"").append(fieldName).append("\":");
        double numericValue = fieldValue == null ? Double.NaN : fieldValue.doubleValue();
        if (Double.isNaN(numericValue) || Double.isInfinite(numericValue)) json.append("null");
        else json.append(String.format(Locale.US, "%." + decimalPlaces + "f", numericValue));
    }
}
