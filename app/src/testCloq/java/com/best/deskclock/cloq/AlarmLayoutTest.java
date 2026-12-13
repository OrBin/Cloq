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
    public void rowPutsScheduleAndMenuAboveIconTimeAndSwitch() {
        AlarmItemBinding row = AlarmItemBinding.inflate(themedInflater());
        row.digitalClock.configure(true, null, null);
        row.digitalClock.setTime(7, 30);
        row.digitalClock.applyUserPreferredTextSizeSp(30);
        row.daysOfWeek.setText("Sun, Mon, Tue, Wed, Thu - 6 hours 59 minutes, Today 08:00");
        row.alarmLabel.setText("Weekday alarm");

        int width = Math.round(360 * row.getRoot().getResources().getDisplayMetrics().density);
        row.getRoot().measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        row.getRoot().layout(0, 0, width, row.getRoot().getMeasuredHeight());

        assertTrue(row.digitalClock.getWidth() > 0);
        assertTrue(row.cloqAlarmIconFrame.getWidth() > 0);
        assertTrue(row.onOffButton.getWidth() > 0);
        assertTrue(row.cloqAlarmMenu.getWidth() > 0);
        assertTrue("menu " + bottom(row.cloqAlarmMenu) + " switch " + top(row.onOffButton),
            bottom(row.cloqAlarmMenu) <= top(row.onOffButton));
        assertTrue(bottom(row.daysOfWeek) <= top(row.digitalClock));
        assertTrue(right(row.cloqAlarmIconFrame) <= left(row.digitalClock));
    }

    @Test
    public void editorHasRecurrenceTimeDaysDateNoteAndMoreSettings() {
        View editor = themedInflater().inflate(R.layout.cloq_alarm_editor, null);
        for (int id : new int[] {R.id.cloq_recurrence, R.id.cloq_time, R.id.cloq_days, R.id.cloq_date,
                R.id.cloq_note, R.id.cloq_auto_delete, R.id.cloq_more}) {
            assertNotNull(editor.findViewById(id));
        }
    }

    private static int top(View v) {
        int y = 0;
        for (View p = v; p != null; p = p.getParent() instanceof View parent ? parent : null) {
            y += p.getTop();
        }
        return y;
    }

    private static int bottom(View v) {
        return top(v) + v.getHeight();
    }

    private static int left(View v) {
        int x = 0;
        for (View p = v; p != null; p = p.getParent() instanceof View parent ? parent : null) {
            x += p.getLeft();
        }
        return x;
    }

    private static int right(View v) {
        return left(v) + v.getWidth();
    }

    private static LayoutInflater themedInflater() {
        Context context = new ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.Theme_DeskClock);
        return LayoutInflater.from(context);
    }
}
