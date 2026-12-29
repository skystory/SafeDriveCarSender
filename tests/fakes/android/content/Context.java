package android.content;

/** PC 시험용. android.jar 의 Context 는 만들 수 없게 되어 있다. */
public class Context {
    public static final String WIFI_SERVICE = "wifi";
    public static final String LOCATION_SERVICE = "location";
    public Context getApplicationContext() { return this; }
    public Object getSystemService(String serviceName) { return null; }
}
