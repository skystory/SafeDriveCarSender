package io.github.skystory.safedrivecarsender;

import android.content.Context;
import android.net.wifi.WifiManager;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 차량 핫스팟의 주소와, 거기에 붙은 휴대폰의 주소를 찾는다. */
final class HotspotNetwork {
    private static final String ARP_TABLE_PATH = "/proc/net/arp";
    private static final String[] HOTSPOT_INTERFACE_PREFIXES = { "wlan", "ap", "softap", "swlan" };
    private static final int ARP_FLAG_COMPLETE = 0x2;
    private static final String EMPTY_MAC = "00:00:00:00:00:00";

    /** 한 번 살펴본 결과. */
    static final class ScanResult {
        int hotspotState = CarSnapshot.HOTSPOT_OFF;
        InetAddress hotspotAddress;
        InetAddress broadcastAddress;
        List<InetAddress> phoneAddresses = Collections.emptyList();
    }

    private final WifiManager wifiManager;

    HotspotNetwork(Context context) {
        WifiManager availableWifiManager = null;
        try {
            availableWifiManager = (WifiManager) context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        } catch (RuntimeException noWifiService) {
            // 내장 Wi-Fi 가 없는 차는 Wi-Fi 서비스가 없을 수 있다. 핫스팟은 인터페이스 이름으로 찾는다
        }
        wifiManager = availableWifiManager;
    }

    ScanResult scan() {
        ScanResult scanResult = new ScanResult();
        if (isWifiClientMode()) {
            // 차가 다른 Wi-Fi 에 손님으로 붙어 있을 때 그쪽으로 위치를 내보내지 않는다
            scanResult.hotspotState = CarSnapshot.HOTSPOT_CLIENT_MODE;
            return scanResult;
        }
        try {
            List<NetworkInterface> networkInterfaces = Collections.list(NetworkInterface.getNetworkInterfaces());
            for (NetworkInterface networkInterface : networkInterfaces) {
                if (!isHotspotInterfaceName(networkInterface.getName()) || !networkInterface.isUp()) continue;
                for (InterfaceAddress interfaceAddress : networkInterface.getInterfaceAddresses()) {
                    if (interfaceAddress == null || !(interfaceAddress.getAddress() instanceof Inet4Address)) continue;
                    InetAddress hotspotAddress = interfaceAddress.getAddress();
                    int prefixLength = interfaceAddress.getNetworkPrefixLength();
                    scanResult.hotspotState = CarSnapshot.HOTSPOT_ON;
                    scanResult.hotspotAddress = hotspotAddress;
                    scanResult.broadcastAddress = broadcastAddressOf(hotspotAddress, prefixLength);
                    scanResult.phoneAddresses = parseConnectedPhones(readArpTable(), networkInterface.getName(),
                            hotspotAddress, prefixLength);
                    return scanResult;
                }
            }
        } catch (SocketException | UnknownHostException | RuntimeException unavailable) {
            // 핫스팟이 켜지거나 꺼지는 중에는 목록을 못 읽을 수 있다. 다음 확인 때 다시 본다
        }
        return new ScanResult();
    }

    /** Wi-Fi 가 켜져 있는데 핫스팟은 아닌 상태. 핫스팟 조회가 안 되면 손님 모드로 본다. */
    private boolean isWifiClientMode() {
        if (!isWifiEnabled()) return false;
        try {
            return !Boolean.TRUE.equals(WifiManager.class.getMethod("isWifiApEnabled").invoke(wifiManager));
        } catch (Exception unavailable) {
            return true;
        }
    }

    private boolean isWifiEnabled() {
        try {
            return wifiManager != null && wifiManager.isWifiEnabled();
        } catch (RuntimeException noWifiService) {
            return false;                                  // Wi-Fi 서비스가 없으면 다른 Wi-Fi 에 붙을 수도 없다
        }
    }

    static boolean isHotspotInterfaceName(String interfaceName) {
        for (String interfacePrefix : HOTSPOT_INTERFACE_PREFIXES) {
            if (interfaceName.startsWith(interfacePrefix)) return true;
        }
        return false;
    }

    private static List<String> readArpTable() {
        List<String> arpLines = new ArrayList<String>();
        try (BufferedReader arpReader = new BufferedReader(new FileReader(ARP_TABLE_PATH))) {
            String arpLine;
            while ((arpLine = arpReader.readLine()) != null) arpLines.add(arpLine);
        } catch (IOException unreadable) {
            // 목록이 없으면 브로드캐스트로만 보낸다
        }
        return arpLines;
    }

    /** ARP 표에서 핫스팟 인터페이스에 붙은 기기의 주소만 고른다. */
    static List<InetAddress> parseConnectedPhones(List<String> arpLines, String interfaceName,
            InetAddress hotspotAddress, int prefixLength) throws UnknownHostException {
        List<InetAddress> phoneAddresses = new ArrayList<InetAddress>();
        for (String arpLine : arpLines) {
            // IP address  HW type  Flags  HW address  Mask  Device
            String[] arpColumns = arpLine.trim().split("\\s+");
            if (arpColumns.length < 6 || !arpColumns[2].startsWith("0x")) continue;
            if (!interfaceName.equals(arpColumns[5]) || EMPTY_MAC.equals(arpColumns[3])) continue;
            byte[] phoneAddressBytes = parseIpv4(arpColumns[0]);
            if (phoneAddressBytes == null || (Integer.parseInt(arpColumns[2].substring(2), 16) & ARP_FLAG_COMPLETE) == 0) continue;
            InetAddress phoneAddress = InetAddress.getByAddress(phoneAddressBytes);
            if (phoneAddress.equals(hotspotAddress) || !isSameSubnet(phoneAddress, hotspotAddress, prefixLength)) continue;
            if (!phoneAddresses.contains(phoneAddress)) phoneAddresses.add(phoneAddress);
        }
        return phoneAddresses;
    }

    static InetAddress broadcastAddressOf(InetAddress address, int prefixLength) throws UnknownHostException {
        return toAddress(toInt(address) | ~subnetMask(prefixLength));
    }

    static boolean isSameSubnet(InetAddress firstAddress, InetAddress secondAddress, int prefixLength) {
        int mask = subnetMask(prefixLength);
        return (toInt(firstAddress) & mask) == (toInt(secondAddress) & mask);
    }

    private static int subnetMask(int prefixLength) {
        return prefixLength <= 0 ? 0 : -1 << (32 - Math.min(prefixLength, 32));
    }

    private static byte[] parseIpv4(String addressText) {
        String[] octetTexts = addressText.split("\\.");
        if (octetTexts.length != 4) return null;
        byte[] addressBytes = new byte[4];
        try {
            for (int octetIndex = 0; octetIndex < 4; octetIndex++) {
                int octetValue = Integer.parseInt(octetTexts[octetIndex]);
                if (octetValue < 0 || octetValue > 255) return null;
                addressBytes[octetIndex] = (byte) octetValue;
            }
        } catch (NumberFormatException notAnAddress) {
            return null;
        }
        return addressBytes;
    }

    private static int toInt(InetAddress address) {
        byte[] addressBytes = address.getAddress();
        return (addressBytes[0] & 0xff) << 24 | (addressBytes[1] & 0xff) << 16 | (addressBytes[2] & 0xff) << 8 | addressBytes[3] & 0xff;
    }

    private static InetAddress toAddress(int addressValue) throws UnknownHostException {
        return InetAddress.getByAddress(new byte[] {
            (byte) (addressValue >>> 24), (byte) (addressValue >>> 16), (byte) (addressValue >>> 8), (byte) addressValue });
    }
}
