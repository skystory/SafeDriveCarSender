package io.github.skystory.safedrivecarsender;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** 서비스가 시작될 때, 헤드유닛이 다시 켜진 것인지 앱만 다시 시작된 것인지 한 줄로 적는다. */
final class RestartReport {
    private static final String BOOT_ID_PATH = "/proc/sys/kernel/random/boot_id";

    private RestartReport() { }

    /** 헤드유닛이 켜질 때마다 바뀌는 값. 읽을 수 없으면 빈 문자열. */
    static String readBootId() {
        try (BufferedReader bootIdReader = new BufferedReader(new FileReader(BOOT_ID_PATH))) {
            String bootId = bootIdReader.readLine();
            return bootId == null ? "" : bootId.trim();
        } catch (IOException unreadable) {
            return "";
        }
    }

    /**
     * @param previousBootId     지난번 시작 때의 부팅 값. 모르면 빈 문자열
     * @param uptimeMs           헤드유닛이 켜진 뒤 지난 시간
     * @param previousRecordAtMs 지난 로그를 마지막으로 쓴 시각. 없으면 0
     * @param shutdownNoticed    지난번에 안드로이드의 종료 신호를 받았는지
     */
    static String describe(String previousBootId, String currentBootId, long uptimeMs, long previousRecordAtMs,
            long nowWallMs, boolean shutdownNoticed) {
        boolean bootKnown = !previousBootId.isEmpty() && !currentBootId.isEmpty();
        boolean sameBoot = bootKnown && previousBootId.equals(currentBootId);
        StringBuilder report = new StringBuilder();
        report.append(!bootKnown ? "시작 상태" : sameBoot ? "앱만 다시 시작됨(헤드유닛은 켜져 있었음)" : "헤드유닛이 다시 켜짐");
        report.append(" — 부팅 후 ").append(uptimeMs / 1000L).append('초');
        if (previousRecordAtMs > 0L) {
            report.append(", 직전 기록 ").append(new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new Date(previousRecordAtMs)));
            long gapMs = nowWallMs - previousRecordAtMs;
            if (gapMs >= 0L) report.append('(').append(gapMs / 1000L).append("초 전)");   // 시계가 아직 안 맞으면 음수일 수 있다
        }
        if (bootKnown && !sameBoot) {
            report.append(shutdownNoticed ? ", 종료 신호 있었음" : ", 종료 신호 없었음(강제 재부팅이나 전원 차단)");
        }
        return report.toString();
    }
}
