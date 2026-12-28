package io.github.skystory.safedrivecarsender;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** 부팅이 끝나면 전송 서비스를 켠다. */
public final class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        context.startService(new Intent(context, SenderService.class).putExtra(SenderService.EXTRA_START_REASON, "부팅"));
    }
}
