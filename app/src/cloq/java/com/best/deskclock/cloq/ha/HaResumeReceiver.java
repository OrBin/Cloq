// SPDX-License-Identifier: GPL-3.0-only
package com.best.deskclock.cloq.ha;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public final class HaResumeReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction()) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) {
            HaSync.resume(context);
        }
    }
}
