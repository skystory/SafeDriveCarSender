package com.hkmc.telematics.hscan.tm_interface;

import android.os.IBinder;

/** 순정 인터페이스와 같은 모양(공개 함수, 공개되지 않은 Proxy 클래스). */
public interface ITM_HSCANService {
    float getCarSpeed(byte unit) throws Exception;

    abstract class Stub implements ITM_HSCANService {
        public static float speedKmh;
        public static boolean serviceDead;
        public static int lastUnit = -1;
        public static ITM_HSCANService asInterface(IBinder binder) { return new Proxy(); }

        private static class Proxy implements ITM_HSCANService {
            @Override public float getCarSpeed(byte unit) throws Exception {
                if (serviceDead) throw new Exception("DeadObject");
                lastUnit = unit;
                return speedKmh;
            }
        }
    }
}
