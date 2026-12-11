// SPDX-License-Identifier: GPL-3.0-only
package com.best.deskclock.cloq;

import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.Context;
import android.text.format.DateFormat;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.best.deskclock.R;
import com.best.deskclock.base.AppExecutors;
import com.best.deskclock.data.DataModel;
import com.best.deskclock.provider.Alarm;
import com.best.deskclock.provider.AlarmInstance;
import com.best.deskclock.utils.LogUtils;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

public final class NextInstanceControls {
    private final View view;
    private final TextView status;
    private final Button skip;
    private final Button move;
    private final Button revert;
    private int binding;
    private long boundAlarmId;

    public NextInstanceControls(View view) {
        this.view = view;
        status = view.findViewById(R.id.cloq_occurrence_status);
        skip = view.findViewById(R.id.cloq_skip_button);
        move = view.findViewById(R.id.cloq_move_button);
        revert = view.findViewById(R.id.cloq_revert_button);
    }

    public void bind(Alarm alarm) {
        int currentBinding = ++binding;
        boundAlarmId = alarm.id;
        view.setVisibility(View.GONE);
        if (!alarm.enabled || alarm.lock) {
            return;
        }
        Context context = view.getContext();
        AppExecutors.getDiskIO().execute(() -> {
            try {
                NextInstanceActions.Options options = NextInstanceActions.options(context.getContentResolver(), alarm.id);
                AppExecutors.getMainThread().post(() -> {
                    if (binding == currentBinding) {
                        render(alarm, options);
                    }
                });
            } catch (RuntimeException e) {
                LogUtils.e("Could not load Cloq occurrence controls", e);
            }
        });
    }

    private void render(Alarm alarm, NextInstanceActions.Options options) {
        AlarmInstance skipped = options.skipped();
        AlarmInstance next = options.upcoming();
        if (skipped == null && next == null) {
            return;
        }

        Context context = view.getContext();
        view.setVisibility(View.VISIBLE);
        skip.setEnabled(true);
        move.setEnabled(true);
        if (skipped != null) {
            status.setText(context.getString(R.string.cloq_skipped_date, format(context, skipped.getAlarmTime())));
            status.setVisibility(View.VISIBLE);
            skip.setText(R.string.cloq_undo_skip);
            skip.setOnClickListener(v -> apply(alarm, skipped, NextInstanceActions.Action.UNDO_SKIP, null));
            move.setVisibility(View.GONE);
            revert.setVisibility(View.GONE);
            return;
        }

        Calendar original = NextOccurrence.original(next);
        boolean modified = next.mCloqOriginalWallTime != 0;
        status.setVisibility(modified ? View.VISIBLE : View.GONE);
        if (modified) {
            status.setText(context.getString(R.string.cloq_moved_date, format(context, next.getAlarmTime()),
                format(context, original)));
        }
        skip.setText(R.string.cloq_skip_next);
        skip.setOnClickListener(v -> apply(alarm, next, NextInstanceActions.Action.SKIP, null));
        move.setVisibility(View.VISIBLE);
        move.setText(R.string.cloq_move_next);
        move.setOnClickListener(v -> showPicker(alarm, next));
        revert.setVisibility(modified ? View.VISIBLE : View.GONE);
        revert.setEnabled(original.after(DataModel.getDataModel().getCalendar()));
        revert.setText(R.string.cloq_revert_next);
        revert.setOnClickListener(v -> apply(alarm, next, NextInstanceActions.Action.REVERT, null));
    }

    private void showPicker(Alarm alarm, AlarmInstance instance) {
        Context context = view.getContext();
        Calendar date = instance.getAlarmTime();
        int[] time = {date.get(Calendar.HOUR_OF_DAY), date.get(Calendar.MINUTE)};
        LinearLayout fields = new LinearLayout(context);
        fields.setOrientation(LinearLayout.VERTICAL);
        int inset = Math.round(24 * context.getResources().getDisplayMetrics().density);
        fields.setPadding(inset, 0, inset, 0);
        TextView zone = new TextView(context);
        zone.setText(context.getString(R.string.cloq_occurrence_timezone, date.getTimeZone().getID()));
        fields.addView(zone);
        Button dateButton = new MaterialButton(context);
        Button timeButton = new MaterialButton(context);
        fields.addView(dateButton);
        fields.addView(timeButton);

        java.text.DateFormat dayFormat = DateFormat.getLongDateFormat(context);
        dayFormat.setTimeZone(date.getTimeZone());
        dateButton.setText(dayFormat.format(date.getTime()));
        dateButton.setOnClickListener(v -> new DatePickerDialog(context, (picker, year, month, day) -> {
            date.set(Calendar.DAY_OF_MONTH, 1);
            date.set(Calendar.YEAR, year);
            date.set(Calendar.MONTH, month);
            date.set(Calendar.DAY_OF_MONTH, day);
            dateButton.setText(dayFormat.format(date.getTime()));
        }, date.get(Calendar.YEAR), date.get(Calendar.MONTH), date.get(Calendar.DAY_OF_MONTH)).show());

        java.text.DateFormat clockFormat = DateFormat.getTimeFormat(context);
        clockFormat.setTimeZone(date.getTimeZone());
        Calendar clockDisplay = (Calendar) date.clone();
        timeButton.setText(clockFormat.format(clockDisplay.getTime()));
        timeButton.setOnClickListener(v -> new TimePickerDialog(context, (picker, hour, minute) -> {
            time[0] = hour;
            time[1] = minute;
            // Use UTC to display a selected wall time even if it falls in a DST gap on the selected date.
            Calendar wallTime = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
            wallTime.set(Calendar.HOUR_OF_DAY, hour);
            wallTime.set(Calendar.MINUTE, minute);
            clockFormat.setTimeZone(wallTime.getTimeZone());
            timeButton.setText(clockFormat.format(wallTime.getTime()));
        }, time[0], time[1], DateFormat.is24HourFormat(context)).show());

        var dialog = new MaterialAlertDialogBuilder(context)
            .setTitle(R.string.cloq_move_next)
            .setView(fields)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok, null)
            .show();
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int year = date.get(Calendar.YEAR);
            int month = date.get(Calendar.MONTH);
            int day = date.get(Calendar.DAY_OF_MONTH);
            Calendar chosen = NextOccurrence.chosenTime(alarm.getTimeZone(), year, month, day, time[0], time[1]);
            if (!NextOccurrence.canMove(alarm, instance, chosen, DataModel.getDataModel().getCalendar())) {
                Toast.makeText(context, R.string.cloq_pick_valid_time, Toast.LENGTH_LONG).show();
                return;
            }
            apply(alarm, instance, NextInstanceActions.Action.MOVE,
                new NextInstanceActions.TimeChoice(year, month, day, time[0], time[1]));
            dialog.dismiss();
        });
    }

    private void apply(Alarm alarm, AlarmInstance instance, NextInstanceActions.Action action,
                       NextInstanceActions.TimeChoice timeChoice) {
        int currentBinding = binding;
        if (boundAlarmId == alarm.id) {
            skip.setEnabled(false);
            move.setEnabled(false);
            revert.setEnabled(false);
        }
        Calendar expectedTime = instance.getAlarmTime();
        Context context = view.getContext();
        Context app = context.getApplicationContext();
        AppExecutors.getDiskIO().execute(() -> {
            boolean applied;
            try {
                applied = NextInstanceActions.apply(app, alarm.id, instance.mId, expectedTime, action, timeChoice);
            } catch (RuntimeException e) {
                LogUtils.e("Could not change Cloq occurrence", e);
                applied = false;
            }
            boolean success = applied;
            AppExecutors.getMainThread().post(() -> {
                if (!success) {
                    Toast.makeText(context, R.string.cloq_occurrence_changed, Toast.LENGTH_LONG).show();
                }
                if (binding == currentBinding && boundAlarmId == alarm.id) {
                    skip.setEnabled(true);
                    move.setEnabled(true);
                    bind(alarm);
                }
            });
        });
    }

    private static String format(Context context, Calendar time) {
        Locale locale = Locale.getDefault();
        String skeleton = DateFormat.is24HourFormat(context) ? "EEE MMM d HHmm" : "EEE MMM d hm";
        SimpleDateFormat format = new SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, skeleton), locale);
        format.setTimeZone(time.getTimeZone());
        return format.format(time.getTime());
    }
}
