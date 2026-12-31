package io.github.skystory.safedrivecarsender;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;
import java.util.Locale;

/** NEMESIS 의 '런처' 버튼으로 열리는 화면. 위도·경도·고도·차속과 전송 상태를 0.2초마다 보여 준다. */
public final class MainActivity extends Activity {
    private static final long REFRESH_MS = 200L;
    /** 서비스가 이보다 오래 새 값을 내지 않으면 멈춘 것으로 표시한다. */
    private static final long SERVICE_STALE_MS = 3000L;
    private static final float DESIGN_WIDTH = 1920f;
    private static final float DESIGN_HEIGHT = 720f;
    private static final String EMPTY_VALUE = "—";
    private static final String SUPPORTED_BRANCH_NOTICE = "OPTECH openpilot optech-hkg 브랜치 전용";

    private static final int COLOR_BACKGROUND = Color.rgb(15, 18, 22);
    private static final int COLOR_CARD = Color.rgb(28, 33, 40);
    private static final int COLOR_BUTTON = Color.rgb(44, 52, 63);
    private static final int COLOR_BUTTON_PRESSED = Color.rgb(68, 80, 96);
    private static final int COLOR_TEXT = Color.rgb(236, 239, 243);
    private static final int COLOR_TEXT_DIM = Color.rgb(158, 167, 178);
    private static final int COLOR_OK = Color.rgb(72, 207, 122);
    private static final int COLOR_WARN = Color.rgb(255, 184, 48);
    private static final int COLOR_BAD = Color.rgb(255, 102, 102);

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private float designScale;
    private TextView speedText;
    private TextView speedDetailText;
    private TextView latitudeText;
    private TextView longitudeText;
    private TextView altitudeText;
    private TextView gpsStatusText;
    private TextView hotspotStatusText;
    private TextView phoneStatusText;
    private TextView sendStatusText;
    private TextView eventLogText;
    private ScrollView eventLogScroll;
    private TextView sendingButton;
    private TextView usbButton;
    private String shownEventLog = "";
    private boolean usbSaving;

    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            showSnapshot(SenderService.latestSnapshot());
            showEventLog();
            mainHandler.postDelayed(this, REFRESH_MS);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        DisplayMetrics displayMetrics = getResources().getDisplayMetrics();
        designScale = Math.min(displayMetrics.widthPixels / DESIGN_WIDTH, displayMetrics.heightPixels / DESIGN_HEIGHT);
        setContentView(buildScreen());
        startService(new Intent(this, SenderService.class).putExtra(SenderService.EXTRA_START_REASON, "화면 열림"));
    }

    @Override
    protected void onResume() {
        super.onResume();
        mainHandler.removeCallbacks(refresh);
        mainHandler.post(refresh);
    }

    @Override
    protected void onPause() {
        mainHandler.removeCallbacks(refresh);
        super.onPause();
    }

    // ------------------------------------------------------------ 화면 구성

    private View buildScreen() {
        LinearLayout screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setBackgroundColor(COLOR_BACKGROUND);
        screen.setPadding(px(36), px(20), px(36), px(24));
        screen.addView(buildHeader(), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(76)));

        LinearLayout valueRow = new LinearLayout(this);
        valueRow.addView(buildSpeedCard(), columnParams(5f, 0));
        LinearLayout locationCard = card();
        latitudeText = addLocationRow(locationCard, "위도");
        longitudeText = addLocationRow(locationCard, "경도");
        altitudeText = addLocationRow(locationCard, "고도");
        valueRow.addView(locationCard, columnParams(9f, px(20)));
        screen.addView(valueRow, rowParams(11f));

        LinearLayout detailRow = new LinearLayout(this);
        LinearLayout statusCard = card();
        gpsStatusText = addStatusRow(statusCard, "GPS");
        hotspotStatusText = addStatusRow(statusCard, "핫스팟");
        phoneStatusText = addStatusRow(statusCard, "휴대폰");
        sendStatusText = addStatusRow(statusCard, "전송");
        detailRow.addView(statusCard, columnParams(1f, 0));
        detailRow.addView(buildEventLogCard(), columnParams(1f, px(20)));
        screen.addView(detailRow, rowParams(10f));
        return screen;
    }

    private View buildHeader() {
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titleBlock = new LinearLayout(this);
        titleBlock.setOrientation(LinearLayout.VERTICAL);
        titleBlock.addView(titleLine(getString(R.string.app_name), 32, COLOR_TEXT, true));
        titleBlock.addView(titleLine(SUPPORTED_BRANCH_NOTICE, 22, COLOR_TEXT_DIM, false));
        header.addView(titleBlock, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        sendingButton = addButton(header, "", new View.OnClickListener() {
            @Override
            public void onClick(View clickedView) {
                SenderService.setSendingEnabled(MainActivity.this, !SenderService.isSendingEnabled(MainActivity.this));
                showSendingButton();
            }
        });
        showSendingButton();
        usbButton = addButton(header, "로그 USB 저장", new View.OnClickListener() {
            @Override
            public void onClick(View clickedView) {
                saveLogToUsb();
            }
        });
        addButton(header, "로그 삭제", new View.OnClickListener() {
            @Override
            public void onClick(View clickedView) {
                confirmClearLog();
            }
        });
        addButton(header, "닫기", new View.OnClickListener() {
            @Override
            public void onClick(View clickedView) {
                finish();
            }
        });
        return header;
    }

    /** 제목 칸은 높이가 76 이라 두 줄이 들어가도록 글자 위아래 여백을 뺀다. */
    private TextView titleLine(String text, int designTextSize, int textColor, boolean bold) {
        TextView lineText = label(text, designTextSize, textColor, bold);
        lineText.setIncludeFontPadding(false);
        lineText.setSingleLine(true);
        lineText.setEllipsize(TextUtils.TruncateAt.END);
        return lineText;
    }

    private View buildSpeedCard() {
        LinearLayout speedCard = card();
        speedCard.setGravity(Gravity.CENTER_VERTICAL);
        speedCard.addView(label("차속", 26, COLOR_TEXT_DIM, false));
        LinearLayout speedLine = new LinearLayout(this);
        speedText = label(EMPTY_VALUE, 118, COLOR_TEXT, true);
        speedText.setIncludeFontPadding(false);
        speedText.setSingleLine(true);
        speedLine.addView(speedText);
        TextView unitText = label("km/h", 32, COLOR_TEXT_DIM, false);
        unitText.setPadding(px(14), 0, 0, 0);
        speedLine.addView(unitText);
        speedCard.addView(speedLine);
        speedDetailText = label("", 24, COLOR_TEXT_DIM, false);
        speedCard.addView(speedDetailText);
        return speedCard;
    }

    private View buildEventLogCard() {
        LinearLayout logCard = card();
        logCard.addView(label("로그", 24, COLOR_TEXT_DIM, false));
        eventLogScroll = new ScrollView(this);
        eventLogText = label("", 20, COLOR_TEXT, false);
        eventLogScroll.addView(eventLogText);
        logCard.addView(eventLogScroll, rowParams(1f));
        return logCard;
    }

    private TextView addLocationRow(LinearLayout locationCard, String name) {
        LinearLayout locationRow = new LinearLayout(this);
        locationRow.setGravity(Gravity.CENTER_VERTICAL);
        locationRow.addView(label(name, 28, COLOR_TEXT_DIM, false), new LinearLayout.LayoutParams(px(130), ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView valueText = label(EMPTY_VALUE, 56, COLOR_TEXT, true);
        valueText.setIncludeFontPadding(false);
        valueText.setSingleLine(true);
        locationRow.addView(valueText);
        locationCard.addView(locationRow, rowParams(1f));
        return valueText;
    }

    private TextView addStatusRow(LinearLayout statusCard, String name) {
        LinearLayout statusRow = new LinearLayout(this);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        statusRow.addView(label(name, 24, COLOR_TEXT_DIM, false), new LinearLayout.LayoutParams(px(130), ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView valueText = label(EMPTY_VALUE, 24, COLOR_TEXT, false);
        valueText.setSingleLine(true);                     // 긴 오류는 줄이고, 전체 내용은 로그에서 본다
        valueText.setEllipsize(TextUtils.TruncateAt.END);
        statusRow.addView(valueText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        statusCard.addView(statusRow, rowParams(1f));
        return valueText;
    }

    private TextView addButton(LinearLayout header, String buttonName, View.OnClickListener clickListener) {
        TextView button = label(buttonName, 26, COLOR_TEXT, false);
        button.setGravity(Gravity.CENTER);
        button.setSingleLine(true);
        button.setPadding(px(28), 0, px(28), 0);
        StateListDrawable buttonBackground = new StateListDrawable();
        buttonBackground.addState(new int[] { android.R.attr.state_pressed }, rounded(COLOR_BUTTON_PRESSED));
        buttonBackground.addState(new int[0], rounded(COLOR_BUTTON));
        button.setBackground(buttonBackground);
        button.setOnClickListener(clickListener);
        LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(64));
        buttonParams.leftMargin = px(14);
        header.addView(button, buttonParams);
        return button;
    }

    private LinearLayout card() {
        LinearLayout cardLayout = new LinearLayout(this);
        cardLayout.setOrientation(LinearLayout.VERTICAL);
        cardLayout.setBackground(rounded(COLOR_CARD));
        cardLayout.setPadding(px(30), px(18), px(30), px(18));
        return cardLayout;
    }

    private GradientDrawable rounded(int fillColor) {
        GradientDrawable roundedShape = new GradientDrawable();
        roundedShape.setColor(fillColor);
        roundedShape.setCornerRadius(px(14));
        return roundedShape;
    }

    private TextView label(String text, int designTextSize, int textColor, boolean bold) {
        TextView labelView = new TextView(this);
        labelView.setText(text);
        labelView.setTextSize(TypedValue.COMPLEX_UNIT_PX, designTextSize * designScale);
        labelView.setTextColor(textColor);
        if (bold) labelView.setTypeface(Typeface.DEFAULT_BOLD);
        return labelView;
    }

    private LinearLayout.LayoutParams rowParams(float weight) {
        LinearLayout.LayoutParams rowLayoutParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, weight);
        rowLayoutParams.topMargin = weight > 1f ? px(16) : 0;
        return rowLayoutParams;
    }

    private LinearLayout.LayoutParams columnParams(float weight, int leftMargin) {
        LinearLayout.LayoutParams columnLayoutParams = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, weight);
        columnLayoutParams.leftMargin = leftMargin;
        return columnLayoutParams;
    }

    /** 1920x720 기준 크기를 실제 화면에 맞춘다. */
    private int px(int designSize) {
        return Math.round(designSize * designScale);
    }

    // ------------------------------------------------------------ 값 표시

    private void showSnapshot(CarSnapshot snapshot) {
        boolean serviceRunning = snapshot != null
                && SystemClock.elapsedRealtime() - snapshot.createdAtElapsedMs < SERVICE_STALE_MS;
        if (!serviceRunning) {
            for (TextView valueText : new TextView[] { speedText, latitudeText, longitudeText, altitudeText,
                    gpsStatusText, hotspotStatusText, phoneStatusText }) {
                show(valueText, EMPTY_VALUE, COLOR_TEXT_DIM);
            }
            speedDetailText.setText("");
            show(sendStatusText, snapshot == null ? "서비스를 시작하는 중…" : "서비스 응답 없음", COLOR_WARN);
            return;
        }
        showSpeed(snapshot);
        showLocation(snapshot);
        showGpsStatus(snapshot);
        showSendingStatus(snapshot);
    }

    private void showSpeed(CarSnapshot snapshot) {
        if (snapshot.vehicleSpeedKmh == null) {
            show(speedText, EMPTY_VALUE, COLOR_TEXT_DIM);
            show(speedDetailText, "차속을 읽을 수 없음", COLOR_BAD);
            return;
        }
        show(speedText, String.format(Locale.US, "%.1f", snapshot.vehicleSpeedKmh), COLOR_TEXT);
        String gpsSpeedLabel = snapshot.gpsValid && snapshot.gpsSpeedKmh != null
                ? String.format(Locale.US, "%.1f km/h", snapshot.gpsSpeedKmh) : EMPTY_VALUE;
        show(speedDetailText, "출처 " + snapshot.vehicleSpeedSource + " · GPS 속도 " + gpsSpeedLabel, COLOR_TEXT_DIM);
    }

    /** 오래된 위치는 흐리게 보여 준다(그 값은 폰으로 보내지 않는다). */
    private void showLocation(CarSnapshot snapshot) {
        int locationColor = snapshot.gpsValid ? COLOR_TEXT : COLOR_TEXT_DIM;
        show(latitudeText, snapshot.hasLocation ? String.format(Locale.US, "%.6f°", snapshot.latitude) : EMPTY_VALUE, locationColor);
        show(longitudeText, snapshot.hasLocation ? String.format(Locale.US, "%.6f°", snapshot.longitude) : EMPTY_VALUE, locationColor);
        show(altitudeText, snapshot.altitudeM != null ? String.format(Locale.US, "%.1f m", snapshot.altitudeM) : EMPTY_VALUE, locationColor);
    }

    private void showGpsStatus(CarSnapshot snapshot) {
        String satelliteLabel = snapshot.visibleSatelliteCount < 0 ? ""
                : " · 위성 " + snapshot.usedSatelliteCount + "/" + snapshot.visibleSatelliteCount;
        if (snapshot.gpsValid) {
            showValidGpsStatus(snapshot, satelliteLabel);
        } else if (!snapshot.gpsProviderEnabled) {
            show(gpsStatusText, "꺼짐 — 헤드유닛의 위치 설정을 확인하세요", COLOR_BAD);
        } else if (snapshot.hasLocation) {
            show(gpsStatusText, "신호 끊김 " + snapshot.gpsAgeMs / 1000L + "초 전 값" + satelliteLabel, COLOR_WARN);
        } else {
            show(gpsStatusText, "위치를 기다리는 중" + satelliteLabel, COLOR_WARN);
        }
    }

    private void showValidGpsStatus(CarSnapshot snapshot, String satelliteLabel) {
        // 헤드유닛은 추정한 위치도 오차 3 m 로 알려 주므로, 확인된 위치일 때만 오차를 보여 준다
        if (snapshot.isPositionEstimated()) {
            show(gpsStatusText, "추정 위치(위성 부족)" + satelliteLabel, COLOR_WARN);
        } else if (!snapshot.positionTrusted) {
            show(gpsStatusText, "위치 확인 중(실제와 다를 수 있음)" + satelliteLabel, COLOR_WARN);
        } else {
            String accuracyLabel = snapshot.accuracyM == null ? "" : String.format(Locale.US, " · 오차 %.0f m", snapshot.accuracyM);
            show(gpsStatusText, "수신 중" + accuracyLabel + satelliteLabel, COLOR_OK);
        }
    }

    private void showSendingStatus(CarSnapshot snapshot) {
        boolean hotspotOn = snapshot.hotspotState == CarSnapshot.HOTSPOT_ON;
        show(hotspotStatusText, SenderService.hotspotLabel(snapshot).replaceFirst("^핫스팟 ", ""), hotspotOn ? COLOR_OK : COLOR_WARN);

        if (!hotspotOn) {
            show(phoneStatusText, EMPTY_VALUE, COLOR_TEXT_DIM);
        } else if (snapshot.acknowledgedPhoneCount > 0) {
            show(phoneStatusText, "연결 " + snapshot.connectedPhoneCount + "대 · 수신 확인 " + snapshot.acknowledgedPhoneCount + "대", COLOR_OK);
        } else {
            show(phoneStatusText, "연결 " + snapshot.connectedPhoneCount + "대 · 수신 확인 없음", COLOR_WARN);
        }

        String sentCountLabel = String.format(Locale.US, "%,d건", snapshot.sentPacketCount);
        if (snapshot.logWriteFailed) {
            show(sendStatusText, "로그를 저장할 수 없음(저장 공간 확인) · " + sentCountLabel, COLOR_BAD);
        } else if (!snapshot.sendingEnabled) {
            show(sendStatusText, "꺼짐 · " + sentCountLabel, COLOR_TEXT_DIM);
        } else if (!hotspotOn) {
            show(sendStatusText, "핫스팟을 기다리는 중 · " + sentCountLabel, COLOR_WARN);
        } else if (!snapshot.sendError.isEmpty()) {
            show(sendStatusText, snapshot.sendError, COLOR_BAD);
        } else {
            show(sendStatusText, "보내는 중 · " + sentCountLabel + " · UDP " + PhoneSender.PHONE_PORT, COLOR_OK);
        }
    }

    private void showSendingButton() {
        boolean sendingEnabled = SenderService.isSendingEnabled(this);
        show(sendingButton, sendingEnabled ? "전송 끄기" : "전송 켜기", sendingEnabled ? COLOR_TEXT : COLOR_WARN);
    }

    private void showEventLog() {
        if (eventLogScroll.getHeight() == 0) return;       // 화면 배치 전에는 맨 아래로 내릴 수 없다
        List<String> eventLines = SenderService.log(this).recentEvents();
        StringBuilder joinedLines = new StringBuilder();
        for (String eventLine : eventLines) {
            // 화면에는 날짜와 밀리초를 빼고 시각만 보여 준다: "2026-12-28 13:30:00.000  내용"
            String shownLine = eventLine.length() > 25 ? eventLine.substring(11, 19) + eventLine.substring(23) : eventLine;
            if (joinedLines.length() > 0) joinedLines.append('\n');
            joinedLines.append(shownLine);
        }
        String currentEventLog = joinedLines.toString();
        if (currentEventLog.equals(shownEventLog)) return;
        boolean wasAtBottom = eventLogScroll.getScrollY() + eventLogScroll.getHeight() >= eventLogText.getHeight() - px(30);
        shownEventLog = currentEventLog;
        eventLogText.setText(currentEventLog);
        if (!wasAtBottom) return;                          // 지난 로그를 보고 있으면 화면을 움직이지 않는다
        eventLogScroll.post(new Runnable() {
            @Override
            public void run() {
                eventLogScroll.scrollTo(0, Math.max(0, eventLogText.getHeight() - eventLogScroll.getHeight()));
            }
        });
    }

    private static void show(TextView valueText, String text, int textColor) {
        if (!text.contentEquals(valueText.getText())) valueText.setText(text);
        valueText.setTextColor(textColor);
    }

    // ------------------------------------------------------------ 버튼 동작

    private void saveLogToUsb() {
        if (usbSaving) return;
        usbSaving = true;
        show(usbButton, "저장 중…", COLOR_TEXT_DIM);
        final SenderLog senderLog = SenderService.log(this);
        new Thread("usb-save") {
            @Override
            public void run() {
                final String resultMessage = UsbLogSaver.save(senderLog);
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        usbSaving = false;
                        show(usbButton, "로그 USB 저장", COLOR_TEXT);
                        Toast.makeText(getApplicationContext(), resultMessage, Toast.LENGTH_LONG).show();
                    }
                });
            }
        }.start();
    }

    private void confirmClearLog() {
        new AlertDialog.Builder(this)
                .setMessage("이 차에 남은 주행 기록과 이벤트 로그를 모두 지울까요?")
                .setNegativeButton("취소", null)
                .setPositiveButton("삭제", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int clickedButton) {
                        boolean allDeleted = SenderService.log(MainActivity.this).clear();
                        Toast.makeText(MainActivity.this, allDeleted ? "로그를 지웠습니다." : "지우지 못한 로그가 있습니다.",
                                Toast.LENGTH_SHORT).show();
                    }
                })
                .show();
    }
}
