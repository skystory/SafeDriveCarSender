package android.os;

/** PC 시험용 시계. */
public final class SystemClock {
    public static long nowMs = 100000L;
    public static long elapsedRealtime() { return nowMs; }
    public static long uptimeMillis() { return nowMs; }
}
