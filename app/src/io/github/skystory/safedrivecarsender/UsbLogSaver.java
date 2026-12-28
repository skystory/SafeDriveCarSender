package io.github.skystory.safedrivecarsender;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 로그를 USB 에 복사한다. Android 4.4 는 일반 앱이 USB 에 쓰지 못하게 막으므로
 * NEMESIS 의 root 명령으로 패키지의 save-usb.sh 를 실행한다.
 */
final class UsbLogSaver {
    private static final String SAVE_SCRIPT = "/data/nemesis/apps/SafeDriveCarSender/scripts/save-usb.sh";
    private static final String[] NEMESIS_BINARIES = { "/system/xbin/nemesis", "/system/bin/nemesis" };
    private static final long SAVE_TIMEOUT_MS = 60000L;

    private UsbLogSaver() { }

    /** 저장하고 화면에 보여 줄 문장을 돌려준다. 오래 걸릴 수 있어 화면 스레드에서 부르지 않는다. */
    static String save(SenderLog senderLog) {
        senderLog.event("USB 저장 요청");
        senderLog.flush();
        String savedAt = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
        String resultMessage = describeResult(runAsRoot("sh " + SAVE_SCRIPT + " " + senderLog.directory().getPath() + " " + savedAt));
        senderLog.event("USB 저장 결과: " + resultMessage);
        return resultMessage;
    }

    static String describeResult(String scriptOutput) {
        for (String outputLine : scriptOutput.split("\n")) {
            String trimmedLine = outputLine.trim();
            if (trimmedLine.startsWith("@saved ")) return "USB에 저장했습니다: " + trimmedLine.substring("@saved ".length());
            if (trimmedLine.equals("@no-usb")) return "USB를 찾지 못했습니다. USB를 꽂고 잠시 뒤 다시 눌러 주세요.";
            if (trimmedLine.equals("@no-log")) return "저장할 로그가 없습니다.";
            if (trimmedLine.startsWith("@failed")) return "USB에 쓰지 못했습니다. USB의 남은 공간과 쓰기 금지를 확인해 주세요.";
        }
        return "저장하지 못했습니다. NEMESIS가 응답하지 않습니다.";
    }

    private static String runAsRoot(String shellCommand) {
        String nemesisBinary = null;
        for (String candidateBinary : NEMESIS_BINARIES) {
            if (new File(candidateBinary).exists()) {
                nemesisBinary = candidateBinary;
                break;
            }
        }
        if (nemesisBinary == null) return "";
        Process rootProcess = null;
        try {
            rootProcess = new ProcessBuilder(nemesisBinary, "root", "-c", shellCommand).redirectErrorStream(true).start();
            return readUntilExit(rootProcess, SAVE_TIMEOUT_MS);
        } catch (IOException startError) {
            return "";
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return "";
        } finally {
            if (rootProcess != null) rootProcess.destroy();
        }
    }

    /** 명령이 끝나거나 제한 시간이 될 때까지 출력을 모은다(응답 없는 명령에 묶이지 않게). */
    private static String readUntilExit(Process rootProcess, long timeoutMs) throws IOException, InterruptedException {
        InputStream commandOutput = rootProcess.getInputStream();
        ByteArrayOutputStream collectedOutput = new ByteArrayOutputStream();
        long deadlineNanos = System.nanoTime() + timeoutMs * 1000000L;
        boolean exited = false;
        while (true) {
            while (commandOutput.available() > 0) collectedOutput.write(commandOutput.read());
            if (exited || System.nanoTime() > deadlineNanos) return collectedOutput.toString("UTF-8");
            try {
                rootProcess.exitValue();
                exited = true;                             // 끝난 뒤 남은 출력을 한 번 더 읽고 나간다
            } catch (IllegalThreadStateException stillRunning) {
                Thread.sleep(50L);
            }
        }
    }
}
