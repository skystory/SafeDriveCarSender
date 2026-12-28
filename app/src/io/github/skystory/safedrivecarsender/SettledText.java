package io.github.skystory.safedrivecarsender;

/** 글자가 바뀐 뒤 일정 시간 그대로일 때 한 번만 알린다. */
final class SettledText {
    private String announcedText = "";
    private String candidateText = "";
    private long candidateSinceMs;

    /** 새로 알릴 때면 true. */
    boolean update(String currentText, long nowMs, long settleMs) {
        if (!currentText.equals(candidateText)) {
            candidateText = currentText;
            candidateSinceMs = nowMs;
        }
        if (candidateText.equals(announcedText) || nowMs - candidateSinceMs < settleMs) return false;
        announcedText = candidateText;
        return true;
    }
}
