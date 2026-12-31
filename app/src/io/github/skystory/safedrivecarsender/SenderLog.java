package io.github.skystory.safedrivecarsender;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.RandomAccessFile;
import java.nio.charset.Charset;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 로그 두 가지를 앱 저장 공간에 남긴다. 크기를 넘으면 지난 파일 하나(.old)만 남기고 새로 쓴다.
 * <ul>
 * <li>event.log — 시작, GPS·차속·핫스팟·폰 상태 변화, 오류</li>
 * <li>drive.csv — 위치와 차속 기록</li>
 * </ul>
 * 저장에 실패해도 전송은 계속되고, 실패 여부만 화면에 알린다.
 */
final class SenderLog {
    private static final String EVENT_FILE_NAME = "event.log";
    private static final String DRIVE_FILE_NAME = "drive.csv";
    private static final String OLD_SUFFIX = ".old";
    static final String DRIVE_HEADER = "time,gps_valid,latitude,longitude,altitude_m,accuracy_m,bearing_deg,gps_speed_kmh,"
            + "gps_age_ms,satellites_used,vehicle_speed_kmh,speed_source,phones,phones_acknowledged,sent_packets,position_trusted";
    private static final int RECENT_EVENT_LIMIT = 60;
    private static final Charset UTF_8 = Charset.forName("UTF-8");

    private final File logDirectory;
    private final long eventSizeLimit;
    private final long driveSizeLimit;
    private final SimpleDateFormat timeFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US);
    private final ArrayDeque<String> recentEvents = new ArrayDeque<String>();
    private BufferedWriter eventWriter;
    private BufferedWriter driveWriter;
    private long eventSize;
    private long driveSize;
    private boolean eventWriteFailed;
    private boolean driveWriteFailed;

    SenderLog(File logDirectory, long eventSizeLimit, long driveSizeLimit) {
        this.logDirectory = logDirectory;
        this.eventSizeLimit = eventSizeLimit;
        this.driveSizeLimit = driveSizeLimit;
        loadRecentEvents();
    }

    synchronized void event(String message) {
        String eventLine = timeFormat.format(new Date()) + "  " + message.replace('\n', ' ');
        rememberEvent(eventLine);
        try {
            if (eventWriter != null && eventSize >= eventSizeLimit) {
                closeQuietly(eventWriter);
                eventWriter = null;
                rotate(EVENT_FILE_NAME);
            }
            if (eventWriter == null) {
                eventWriter = openForAppend(EVENT_FILE_NAME);
                eventSize = fileOf(EVENT_FILE_NAME).length();
            }
            eventSize += writeLine(eventWriter, eventLine);
            eventWriter.flush();                            // 이벤트는 드물고 중요하므로 바로 쓴다
            eventWriteFailed = false;
        } catch (IOException writeError) {
            eventWriteFailed = true;
            closeQuietly(eventWriter);
            eventWriter = null;
        }
    }

    synchronized void drive(CarSnapshot snapshot) {
        try {
            if (driveWriter != null && driveSize >= driveSizeLimit) {
                closeQuietly(driveWriter);
                driveWriter = null;
                rotate(DRIVE_FILE_NAME);
            }
            if (driveWriter == null) {
                if (hasDifferentHeader(fileOf(DRIVE_FILE_NAME))) rotate(DRIVE_FILE_NAME);
                driveWriter = openForAppend(DRIVE_FILE_NAME);
                driveSize = fileOf(DRIVE_FILE_NAME).length();
                if (driveSize == 0) driveSize += writeLine(driveWriter, DRIVE_HEADER);
            }
            driveSize += writeLine(driveWriter, driveLine(snapshot));   // 실제 저장 여부는 flush() 에서 안다
        } catch (IOException writeError) {
            driveWriteFailed = true;
            closeQuietly(driveWriter);
            driveWriter = null;
        }
    }

    synchronized void flush() {
        try {
            if (driveWriter == null) return;
            driveWriter.flush();
            driveWriteFailed = false;
        } catch (IOException flushError) {
            driveWriteFailed = true;
            closeQuietly(driveWriter);
            driveWriter = null;
        }
    }

    synchronized void close() {
        closeQuietly(eventWriter);
        closeQuietly(driveWriter);
        eventWriter = null;
        driveWriter = null;
    }

    /** 로그 파일을 모두 지운다. 지우지 못한 파일이 있으면 false. */
    synchronized boolean clear() {
        close();
        recentEvents.clear();
        eventWriteFailed = false;
        driveWriteFailed = false;
        boolean allDeleted = true;
        String[] logFileNames = { EVENT_FILE_NAME, EVENT_FILE_NAME + OLD_SUFFIX, DRIVE_FILE_NAME, DRIVE_FILE_NAME + OLD_SUFFIX };
        for (String logFileName : logFileNames) {
            File logFile = fileOf(logFileName);
            if (logFile.exists() && !logFile.delete()) allDeleted = false;
        }
        return allDeleted;
    }

    /** 최근 이벤트(오래된 것부터). */
    synchronized List<String> recentEvents() {
        return new ArrayList<String>(recentEvents);
    }

    synchronized boolean hasWriteFailed() {
        return eventWriteFailed || driveWriteFailed;
    }

    /** 로그를 마지막으로 쓴 시각(차의 시계). 로그가 없으면 0. */
    synchronized long lastRecordAtMs() {
        return Math.max(fileOf(EVENT_FILE_NAME).lastModified(), fileOf(DRIVE_FILE_NAME).lastModified());
    }

    File directory() {
        return logDirectory;
    }

    private String driveLine(CarSnapshot snapshot) {
        StringBuilder csvLine = new StringBuilder(160);
        csvLine.append(timeFormat.format(new Date(snapshot.createdAtWallMs)));
        csvLine.append(',').append(snapshot.gpsValid ? 1 : 0);
        appendCell(csvLine, snapshot.gpsValid ? snapshot.latitude : null, 7);
        appendCell(csvLine, snapshot.gpsValid ? snapshot.longitude : null, 7);
        appendCell(csvLine, snapshot.gpsValid ? snapshot.altitudeM : null, 1);
        appendCell(csvLine, snapshot.gpsValid ? snapshot.accuracyM : null, 1);
        appendCell(csvLine, snapshot.gpsValid ? snapshot.bearingDeg : null, 1);
        appendCell(csvLine, snapshot.gpsValid ? snapshot.gpsSpeedKmh : null, 1);
        csvLine.append(',').append(snapshot.gpsAgeMs < 0 ? "" : String.valueOf(snapshot.gpsAgeMs));
        csvLine.append(',').append(snapshot.usedSatelliteCount < 0 ? "" : String.valueOf(snapshot.usedSatelliteCount));
        appendCell(csvLine, snapshot.vehicleSpeedKmh, 1);
        csvLine.append(',').append(snapshot.vehicleSpeedSource);
        csvLine.append(',').append(snapshot.connectedPhoneCount);
        csvLine.append(',').append(snapshot.acknowledgedPhoneCount);
        csvLine.append(',').append(snapshot.sentPacketCount);
        csvLine.append(',').append(snapshot.gpsValid && snapshot.positionTrusted ? 1 : 0);
        return csvLine.toString();
    }

    private static void appendCell(StringBuilder csvLine, Number cellValue, int decimalPlaces) {
        csvLine.append(',');
        if (cellValue != null) csvLine.append(String.format(Locale.US, "%." + decimalPlaces + "f", cellValue.doubleValue()));
    }

    private void loadRecentEvents() {
        File eventFile = fileOf(EVENT_FILE_NAME);
        if (!eventFile.exists()) return;
        try (BufferedReader eventReader = new BufferedReader(new InputStreamReader(new FileInputStream(eventFile), UTF_8))) {
            String eventLine;
            while ((eventLine = eventReader.readLine()) != null) rememberEvent(eventLine);
        } catch (IOException unreadable) {
            // 지난 로그를 못 읽어도 새 로그는 남길 수 있다
        }
    }

    private void rememberEvent(String eventLine) {
        recentEvents.addLast(eventLine);
        while (recentEvents.size() > RECENT_EVENT_LIMIT) recentEvents.removeFirst();
    }

    private BufferedWriter openForAppend(String logFileName) throws IOException {
        if (!logDirectory.isDirectory() && !logDirectory.mkdirs()) throw new IOException("로그 폴더를 만들 수 없음");
        boolean lastLineCut = isLastLineCut(fileOf(logFileName));
        BufferedWriter logWriter = new BufferedWriter(
                new OutputStreamWriter(new FileOutputStream(fileOf(logFileName), true), UTF_8), 8192);
        if (lastLineCut) logWriter.write('\n');
        return logWriter;
    }

    /** 쓰는 도중 전원이 꺼져 마지막 줄이 잘렸는지. 그대로 이어 쓰면 다음 줄까지 망가진다. */
    private static boolean isLastLineCut(File logFile) throws IOException {
        if (logFile.length() == 0) return false;
        try (RandomAccessFile logReader = new RandomAccessFile(logFile, "r")) {
            logReader.seek(logFile.length() - 1);
            return logReader.read() != '\n';
        }
    }

    /** 이전 버전이 만든 파일은 칸이 달라서 이어 쓰면 안 된다. */
    private static boolean hasDifferentHeader(File driveFile) throws IOException {
        if (driveFile.length() == 0) return false;
        try (BufferedReader headerReader = new BufferedReader(new InputStreamReader(new FileInputStream(driveFile), UTF_8))) {
            return !DRIVE_HEADER.equals(headerReader.readLine());
        }
    }

    /** 닫힌 로그 파일을 .old 로 바꾼다. */
    private void rotate(String logFileName) throws IOException {
        File oldFile = fileOf(logFileName + OLD_SUFFIX);
        if (oldFile.exists() && !oldFile.delete()) throw new IOException("지난 로그를 지울 수 없음");
        if (!fileOf(logFileName).renameTo(oldFile)) throw new IOException("로그 이름을 바꿀 수 없음");
    }

    private static int writeLine(BufferedWriter logWriter, String logLine) throws IOException {
        logWriter.write(logLine);
        logWriter.write('\n');
        return logLine.getBytes(UTF_8).length + 1;
    }

    private File fileOf(String logFileName) {
        return new File(logDirectory, logFileName);
    }

    private static void closeQuietly(BufferedWriter logWriter) {
        if (logWriter == null) return;
        try {
            logWriter.close();
        } catch (IOException ignored) {
            // 닫는 중 오류는 더 할 수 있는 일이 없다
        }
    }
}
