// SPDX-License-Identifier: GPL-3.0-only
package com.best.deskclock.cloq;

import android.content.Context;
import android.content.Intent;

import androidx.annotation.NonNull;

import com.best.deskclock.provider.Alarm;
import com.best.deskclock.settings.AlarmDisplayPreviewActivity;
import com.best.deskclock.utils.AlarmUtils;
import com.best.deskclock.utils.RingtoneUtils;

/** Opens the ringing screen for an alarm without scheduling anything. */
final class CloqAlarmTest {
    private CloqAlarmTest() {}

    static void start(@NonNull Context context, @NonNull Alarm alarm) {
        Intent intent = new Intent(context, AlarmDisplayPreviewActivity.class)
            .putExtra(AlarmUtils.EXTRA_PREVIEW_HOUR, alarm.hour)
            .putExtra(AlarmUtils.EXTRA_PREVIEW_MINUTE, alarm.minutes)
            .putExtra(AlarmUtils.EXTRA_PREVIEW_LABEL, alarm.label)
            .putExtra(AlarmUtils.EXTRA_PREVIEW_SNOOZE_LENGTH, alarm.snoozeDuration)
            .putExtra(AlarmUtils.EXTRA_PREVIEW_VIBRATE, alarm.vibrate)
            .putExtra(AlarmUtils.EXTRA_PREVIEW_VIBRATION_PATTERN, alarm.vibrationPattern)
            .putExtra(AlarmUtils.EXTRA_PREVIEW_FLASH, alarm.flash)
            .putExtra(AlarmUtils.EXTRA_PREVIEW_DELETE_AFTER_USE, alarm.isDeleteAfterUse())
            .putExtra(AlarmUtils.EXTRA_PREVIEW_BACKGROUND_IMAGE, alarm.backgroundImage)
            .putExtra(AlarmUtils.EXTRA_PREVIEW_BLUR_INTENSITY, alarm.blurIntensity)
            .putExtra(AlarmUtils.EXTRA_PREVIEW_MATH_HARDNESS_LEVEL, alarm.mathHardnessLevel)
            .putExtra(AlarmUtils.EXTRA_PREVIEW_RINGTONE,
                RingtoneUtils.RINGTONE_SILENT.equals(alarm.alert) || alarm.alert == null ? "" : alarm.alert.toString());
        context.startActivity(intent);
    }
}
