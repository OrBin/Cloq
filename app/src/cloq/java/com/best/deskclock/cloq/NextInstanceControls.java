// SPDX-License-Identifier: GPL-3.0-only
package com.best.deskclock.cloq;

import android.app.DatePickerDialog;
import android.content.Context;
import android.text.format.DateFormat;
import android.text.format.DateUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.TimePicker;
import android.widget.Toast;

import androidx.appcompat.widget.PopupMenu;

import com.best.deskclock.R;
import com.best.deskclock.base.AppExecutors;
import com.best.deskclock.data.DataModel;
import com.best.deskclock.provider.Alarm;
import com.best.deskclock.provider.AlarmInstance;
import com.best.deskclock.utils.AlarmUtils;
import com.best.deskclock.utils.LogUtils;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.Calendar;

public final class NextInstanceControls {
    private final View view;
    private final TextView status;
    private final Button skip;
    private final Runnable tick = this::render;
    private Alarm alarm;
    private Runnable edit;
    private Runnable dismiss;
    private NextInstanceActions.Options options;
    private int binding;
    private boolean applying;

    public NextInstanceControls(View view) {
        this.view = view;
        status = view.findViewById(R.id.cloq_occurrence_status);
        skip = view.findViewById(R.id.cloq_skip_button);
        view.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
                render();
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                view.removeCallbacks(tick);
            }
        });
    }

    public void bind(Alarm alarm, Runnable edit, Runnable dismiss) {
        int currentBinding = ++binding;
        this.alarm = alarm;
        this.edit = edit;
        this.dismiss = dismiss;
        options = null;
        applying = false;
        render();
        if (!alarm.enabled) {
            return;
        }

        Context context = view.getContext();
        AppExecutors.getDiskIO().execute(() -> {
            try {
                NextInstanceActions.Options loaded = NextInstanceActions.options(context.getContentResolver(), alarm.id);
                AppExecutors.getMainThread().post(() -> {
                    if (binding == currentBinding) {
                        options = loaded;
                        render();
                    }
                });
            } catch (RuntimeException e) {
                LogUtils.e("Could not load Cloq occurrence controls", e);
            }
        });
    }

    public void showMenu(View anchor) {
        Alarm selected = alarm;
        if (selected == null) {
            return;
        }
        PopupMenu popup = new PopupMenu(anchor.getContext(), anchor);
        addAction(popup, R.string.cloq_edit_alarm, edit);
        Calendar now = DataModel.getDataModel().getCalendar();
        if (selected.enabled && !selected.lock && !applying && options != null) {
            AlarmInstance skipped = future(options.skipped(), now);
            AlarmInstance next = future(options.upcoming(), now);
            if (skipped != null) {
                addAction(popup, R.string.cloq_undo_skip, () ->
                    apply(selected, skipped, NextInstanceActions.Action.UNDO_SKIP, null));
            } else if (next != null) {
                addAction(popup, R.string.cloq_move_next, () -> showPicker(selected, next));
                if (next.mCloqOriginalWallTime != 0 && NextOccurrence.original(next).after(now)) {
                    addAction(popup, R.string.cloq_revert_next, () ->
                        apply(selected, next, NextInstanceActions.Action.REVERT, null));
                }
                addAction(popup, R.string.cloq_skip_next, () ->
                    apply(selected, next, NextInstanceActions.Action.SKIP, null));
            }
        }
        if (dismiss != null) {
            addAction(popup, selected.isDeleteAfterUse()
                ? R.string.alarm_alert_dismiss_and_delete_text : R.string.alarm_alert_dismiss_text, dismiss);
        }
        popup.show();
    }

    private static void addAction(PopupMenu popup, int title, Runnable action) {
        popup.getMenu().add(title).setOnMenuItemClickListener(item -> {
            action.run();
            return true;
        });
    }

    private void render() {
        view.removeCallbacks(tick);
        if (options == null) {
            view.setVisibility(View.GONE);
            return;
        }
        Calendar now = DataModel.getDataModel().getCalendar();
        AlarmInstance skipped = future(options.skipped(), now);
        AlarmInstance next = future(options.upcoming(), now);
        if (skipped == null && next == null) {
            view.setVisibility(View.GONE);
            return;
        }

        view.setVisibility(View.VISIBLE);
        skip.setVisibility(alarm.lock ? View.GONE : View.VISIBLE);
        skip.setEnabled(!applying);
        Alarm selected = alarm;
        Context context = view.getContext();
        if (skipped != null) {
            String skippedText = context.getString(R.string.cloq_skipped_date,
                AlarmUtils.getFormattedTime(context, skipped.getAlarmTime()));
            status.setText(next == null ? skippedText : context.getString(R.string.cloq_status_two_lines, skippedText,
                context.getString(R.string.cloq_next_date, AlarmUtils.getFormattedTime(context, next.getAlarmTime()))));
            skip.setText(R.string.cloq_undo_skip);
            skip.setOnClickListener(v -> apply(selected, skipped, NextInstanceActions.Action.UNDO_SKIP, null));
        } else {
            Calendar nextTime = next.getAlarmTime();
            String nextText = AlarmUtils.getFormattedTime(context, nextTime);
            String schedule = next.mCloqOriginalWallTime != 0
                ? context.getString(R.string.cloq_moved_date, nextText, AlarmUtils.getFormattedTime(context, NextOccurrence.original(next)))
                : nextText;
            String remaining = AlarmUtils.formatTimeRemainingUntilNextAlarm(context,
                nextTime.getTimeInMillis() - now.getTimeInMillis());
            status.setText(context.getString(R.string.cloq_status_two_lines, schedule, remaining));
            skip.setText(R.string.cloq_skip_next);
            skip.setOnClickListener(v -> apply(selected, next, NextInstanceActions.Action.SKIP, null));
        }
        if (view.isAttachedToWindow()) {
            long delay = DateUtils.MINUTE_IN_MILLIS - (now.getTimeInMillis() % DateUtils.MINUTE_IN_MILLIS);
            view.postDelayed(tick, delay);
        }
    }

    private static AlarmInstance future(AlarmInstance instance, Calendar now) {
        return instance != null && instance.getAlarmTime().after(now) ? instance : null;
    }

    private void showPicker(Alarm selected, AlarmInstance instance) {
        Context context = view.getContext();
        Calendar date = instance.getAlarmTime();
        View fields = LayoutInflater.from(context).inflate(R.layout.cloq_next_time_picker, null);
        TimePicker time = fields.findViewById(R.id.cloq_next_time);
        time.setIs24HourView(DateFormat.is24HourFormat(context));
        time.setHour(date.get(Calendar.HOUR_OF_DAY));
        time.setMinute(date.get(Calendar.MINUTE));

        TextView zone = fields.findViewById(R.id.cloq_next_time_zone);
        zone.setText(context.getString(R.string.cloq_occurrence_timezone, date.getTimeZone().getID()));
        Button dateButton = fields.findViewById(R.id.cloq_next_date);

        java.text.DateFormat dayFormat = DateFormat.getLongDateFormat(context);
        dayFormat.setTimeZone(date.getTimeZone());
        date.set(Calendar.HOUR_OF_DAY, 12);
        Runnable showDate = () -> {
            String formatted = dayFormat.format(date.getTime());
            dateButton.setText(formatted);
            dateButton.setContentDescription(context.getString(R.string.cloq_change_next_date, formatted));
        };
        showDate.run();
        dateButton.setOnClickListener(v -> new DatePickerDialog(context, (picker, year, month, day) -> {
            date.set(year, month, day);
            showDate.run();
        }, date.get(Calendar.YEAR), date.get(Calendar.MONTH), date.get(Calendar.DAY_OF_MONTH)).show());

        var dialog = new MaterialAlertDialogBuilder(context)
            .setTitle(R.string.cloq_move_next)
            .setView(fields)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.cloq_save_next_time, null)
            .show();
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            time.clearFocus();
            int hour = time.getHour();
            int minute = time.getMinute();
            int year = date.get(Calendar.YEAR);
            int month = date.get(Calendar.MONTH);
            int day = date.get(Calendar.DAY_OF_MONTH);
            Calendar chosen = NextOccurrence.chosenTime(selected.getTimeZone(), year, month, day, hour, minute);
            if (!NextOccurrence.canMove(selected, instance, chosen, DataModel.getDataModel().getCalendar())) {
                Toast.makeText(context, R.string.cloq_pick_valid_time, Toast.LENGTH_LONG).show();
                return;
            }
            apply(selected, instance, NextInstanceActions.Action.MOVE,
                new NextInstanceActions.TimeChoice(year, month, day, hour, minute));
            dialog.dismiss();
        });
    }

    private void apply(Alarm selected, AlarmInstance instance, NextInstanceActions.Action action,
                       NextInstanceActions.TimeChoice timeChoice) {
        int currentBinding = binding;
        if (alarm.id == selected.id) {
            if (applying) {
                return;
            }
            applying = true;
            skip.setEnabled(false);
        }
        Calendar expectedTime = instance.getAlarmTime();
        Context context = view.getContext();
        Context app = context.getApplicationContext();
        AppExecutors.getDiskIO().execute(() -> {
            boolean applied;
            try {
                applied = NextInstanceActions.apply(app, selected.id, instance.mId, expectedTime, action, timeChoice);
            } catch (RuntimeException e) {
                LogUtils.e("Could not change Cloq occurrence", e);
                applied = false;
            }
            boolean success = applied;
            AppExecutors.getMainThread().post(() -> {
                if (!success) {
                    Toast.makeText(context, R.string.cloq_occurrence_changed, Toast.LENGTH_LONG).show();
                }
                if (binding == currentBinding && alarm.id == selected.id) {
                    bind(selected, edit, dismiss);
                }
            });
        });
    }
}
