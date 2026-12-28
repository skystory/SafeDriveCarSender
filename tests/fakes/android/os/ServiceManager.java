package android.os;

/** PC 시험용 서비스 목록. */
public final class ServiceManager {
    public static IBinder hscanBinder;
    public static IBinder getService(String serviceName) { return "tm_hscan_service".equals(serviceName) ? hscanBinder : null; }
}
