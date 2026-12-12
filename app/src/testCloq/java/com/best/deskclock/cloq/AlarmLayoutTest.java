// SPDX-License-Identifier: GPL-3.0-only
package com.best.deskclock.cloq;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;

import com.best.deskclock.R;
import com.best.deskclock.databinding.AlarmItemBinding;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class AlarmLayoutTest {
    @Test
    public void compactRowKeepsSeparateTargetsForScheduleSwitchAndMenu() {
        LayoutInflater inflater = themedInflater();
        AlarmItemBinding row = AlarmItemBinding.inflate(inflater);
        row.digitalClock.configure(true, null, null);
        row.digitalClock.setTime(7, 30);
        row.digitalClock.applyUserPreferredTextSizeSp(36);
        row.alarmLabel.setText("Weekday alarm");
        row.cloqInstanceControls.getRoot().setVisibility(View.VISIBLE);
        row.cloqInstanceControls.cloqOccurrenceStatus.setText("Tomorrow 07:30\nIn 12 hours");
        row.cloqInstanceControls.cloqSkipButton.setText(R.string.cloq_skip_next);

        int width = Math.round(320 * row.getRoot().getResources().getDisplayMetrics().density);
        row.getRoot().measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        row.getRoot().layout(0, 0, width, row.getRoot().getMeasuredHeight());

        assertTrue(row.digitalClock.getWidth() > 0);
        assertTrue(row.onOffButton.getWidth() > 0);
        assertTrue(row.cloqAlarmMenu.getWidth() > 0);
        assertTrue(row.onOffButton.getRight() <= row.cloqAlarmMenu.getLeft());
        assertTrue(row.cloqInstanceControls.cloqSkipButton.getWidth() > 0);
    }

    @Test
    public void oneOffEditorPresentsTimeAndDateInOneDialogLayout() {
        View fields = themedInflater().inflate(R.layout.cloq_next_time_picker, null);
        assertNotNull(fields.findViewById(R.id.cloq_next_time));
        assertNotNull(fields.findViewById(R.id.cloq_next_date));
    }

    private static LayoutInflater themedInflater() {
        Context context = new ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.Theme_DeskClock);
        return LayoutInflater.from(context);
    }
}
