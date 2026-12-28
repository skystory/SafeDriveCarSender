package com.hkmc.bcm;

import android.content.Context;

public class BCMManager {
    public static float rawSpeed;
    public static int createdCount;
    public BCMManager(Context context) { createdCount++; }
    public float getSpeed_KMHUnit() { return rawSpeed; }
}
