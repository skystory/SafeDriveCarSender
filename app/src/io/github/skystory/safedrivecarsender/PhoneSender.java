package io.github.skystory.safedrivecarsender;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.nio.charset.Charset;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * 핫스팟 주소에 묶은 UDP 소켓으로 폰에 보내고, 폰이 돌려주는 수신 확인을 받는다.
 * <ul>
 * <li>붙어 있는 폰을 알면 그 주소로 직접 보낸다(화면이 꺼진 폰은 브로드캐스트를 못 받을 수 있다).</li>
 * <li>목록에 없는 폰을 위해 브로드캐스트도 1초에 한 번, 아는 폰이 없으면 매번 보낸다.</li>
 * </ul>
 */
final class PhoneSender {
    static final int PHONE_PORT = 7726;
    static final String ACK_PREFIX = "SAFEDRIVE_ACK";
    /** 이 시간 안에 수신 확인이 온 폰만 "받는 중"으로 센다. */
    static final long ACK_FRESH_MS = 3000L;
    private static final long BROADCAST_INTERVAL_MS = 1000L;
    private static final int MAX_ACKS_PER_CHECK = 20;
    private static final Charset UTF_8 = Charset.forName("UTF-8");

    private final int phonePort;
    private final Map<InetAddress, Long> lastAckAtMs = new HashMap<InetAddress, Long>();
    private DatagramSocket hotspotSocket;
    private InetAddress boundAddress;
    private long lastBroadcastAtMs = Long.MIN_VALUE;
    private long sentPacketCount;
    private String lastError = "";

    PhoneSender(int phonePort) {
        this.phonePort = phonePort;
    }

    /** 한 건을 보낸다. 한 곳이라도 보냈으면 true. */
    boolean send(String packetJson, InetAddress hotspotAddress, InetAddress broadcastAddress,
            List<InetAddress> phoneAddresses, long nowMs) {
        try {
            openIfNeeded(hotspotAddress);
        } catch (IOException openError) {
            lastError = "소켓 열기 실패: " + openError.getMessage();
            close();
            return false;
        }
        byte[] packetBytes = packetJson.getBytes(UTF_8);
        String sendError = "";
        boolean anySent = false;
        for (InetAddress phoneAddress : phoneAddresses) {
            String phoneError = sendTo(packetBytes, phoneAddress);
            if (phoneError.isEmpty()) anySent = true;
            else sendError = phoneError;
        }
        boolean broadcastDue = lastBroadcastAtMs == Long.MIN_VALUE || nowMs - lastBroadcastAtMs >= BROADCAST_INTERVAL_MS;
        if (phoneAddresses.isEmpty() || broadcastDue) {
            String broadcastError = sendTo(packetBytes, broadcastAddress);
            if (broadcastError.isEmpty()) {
                anySent = true;
                lastBroadcastAtMs = nowMs;
            } else {
                sendError = broadcastError;
            }
        }
        lastError = sendError;
        if (anySent) sentPacketCount++;
        else close();                                      // 핫스팟이 다시 켜졌을 수 있으니 소켓을 새로 연다
        return anySent;
    }

    /** 도착해 있는 수신 확인을 읽고, 최근에 확인을 보낸 폰의 수를 돌려준다. */
    int collectAcknowledgements(long nowMs) {
        if (hotspotSocket != null) {
            byte[] ackBuffer = new byte[128];
            try {
                for (int ackIndex = 0; ackIndex < MAX_ACKS_PER_CHECK; ackIndex++) {
                    DatagramPacket ackPacket = new DatagramPacket(ackBuffer, ackBuffer.length);
                    hotspotSocket.receive(ackPacket);
                    String ackText = new String(ackPacket.getData(), 0, ackPacket.getLength(), UTF_8);
                    if (ackText.startsWith(ACK_PREFIX)) lastAckAtMs.put(ackPacket.getAddress(), nowMs);
                }
            } catch (SocketTimeoutException noMoreAcks) {
                // 온 것을 다 읽었다
            } catch (IOException receiveError) {
                // 받는 쪽 포트가 닫힌 폰이 있으면 올 수 있다. 전송에는 영향이 없다
            }
        }
        Iterator<Long> ackTimes = lastAckAtMs.values().iterator();
        while (ackTimes.hasNext()) {
            if (nowMs - ackTimes.next() > ACK_FRESH_MS) ackTimes.remove();
        }
        return lastAckAtMs.size();
    }

    void close() {
        if (hotspotSocket != null) hotspotSocket.close();
        hotspotSocket = null;
        boundAddress = null;
    }

    long sentPacketCount() {
        return sentPacketCount;
    }

    /** 마지막 전송의 오류. 모두 성공했으면 빈 문자열. */
    String lastError() {
        return lastError;
    }

    private void openIfNeeded(InetAddress hotspotAddress) throws IOException {
        if (hotspotSocket != null && hotspotAddress.equals(boundAddress)) return;
        close();
        DatagramSocket newSocket = new DatagramSocket(new InetSocketAddress(hotspotAddress, 0));
        newSocket.setBroadcast(true);
        newSocket.setSoTimeout(1);
        hotspotSocket = newSocket;
        boundAddress = hotspotAddress;
    }

    private String sendTo(byte[] packetBytes, InetAddress targetAddress) {
        try {
            hotspotSocket.send(new DatagramPacket(packetBytes, packetBytes.length, targetAddress, phonePort));
            return "";
        } catch (IOException sendError) {
            return targetAddress.getHostAddress() + " 전송 실패: " + sendError.getMessage();
        }
    }
}
