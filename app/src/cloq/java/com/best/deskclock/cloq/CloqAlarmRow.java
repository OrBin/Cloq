// SPDX-License-Identifier: GPL-3.0-only
package com.best.deskclock.cloq;

import android.content.Context;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.format.DateFormat;
import android.text.format.DateUtils;
import android.view.View;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.PopupMenu;
import androidx.fragment.app.FragmentActivity;

import com.best.deskclock.R;
import com.best.deskclock.alarms.AlarmItemHolder;
import com.best.deskclock.alarms.AlarmVisualCache;
import com.best.deskclock.base.AppExecutors;
import com.best.deskclock.data.DataModel;
import com.best.deskclock.data.Weekdays;
import com.best.deskclock.databinding.AlarmItemBinding;
import com.best.deskclock.provider.Alarm;
import com.best.deskclock.provider.AlarmInstance;
import com.best.deskclock.utils.AlarmUtils;
import com.best.deskclock.utils.LogUtils;
import com.google.android.material.timepicker.MaterialTimePicker;
import com.google.android.material.timepicker.TimeFormat;

import java.util.Calendar;
import java.util.HashMap;
import java.util.Map;

/** Binds one alarm row: status line, icon, times, and the overflow menu. */
public final class CloqAlarmRow {
    private static final float DISABLED_ALPHA = 0.5f;
    // Last header per alarm, shown while the next occurrence loads, so rebinding does not flicker.
    private static final Map<Long, CharSequence> HEADERS = new HashMap<>();

    private final AlarmItemBinding binding;
    private final Context context;
    private final Runnable tick = this::render;
    private AlarmItemHolder holder;
    private Alarm alarm;
    private Runnable dismiss;
    private Typeface font;
    private Weekdays.Order order;
    private NextInstanceActions.Options options;
    private int generation;
    private boolean applying;

    public CloqAlarmRow(@NonNull AlarmItemBinding binding) {
        this.binding = binding;
        context = binding.getRoot().getContext();
        binding.cloqOriginalTime.setPaintFlags(binding.cloqOriginalTime.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
        binding.cloqAlarmMenu.setOnClickListener(this::showMenu);
        binding.getRoot().addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(@NonNull View v) {
                render();
            }

            @Override
            public void onViewDetachedFromWindow(@NonNull View v) {
                v.removeCallbacks(tick);
            }
        });
    }

    public void bind(@NonNull AlarmItemHolder holder, @Nullable Runnable dismiss,
                     @NonNull Typeface font, @NonNull Weekdays.Order order) {
        int current = ++generation;
        this.holder = holder;
        this.alarm = holder.item;
        this.dismiss = dismiss;
        this.font = font;
        this.order = order;
        options = null;
        applying = false;

        binding.alarmLabel.setTypeface(font);
        binding.daysOfWeek.setTypeface(font);
        boolean hasLabel = alarm.label != null && !alarm.label.isEmpty();
        binding.alarmLabel.setVisibility(hasLabel ? View.VISIBLE : View.GONE);
        binding.alarmLabel.setText(hasLabel ? alarm.label : null);

        float alpha = alarm.enabled ? 1f : DISABLED_ALPHA;
        binding.cloqAlarmIconFrame.setAlpha(alpha);
        binding.digitalClock.setAlpha(alpha);
        binding.cloqOriginalTime.setAlpha(alpha);
        binding.alarmLabel.setAlpha(alpha);

        CharSequence cached = HEADERS.get(alarm.id);
        render();
        if (!alarm.enabled) {
            return;
        }
        if (cached != null) {
            binding.daysOfWeek.setText(cached);
        }

        AppExecutors.getDiskIO().execute(() -> {
            try {
                NextInstanceActions.Options loaded = NextInstanceActions.options(context.getContentResolver(), alarm.id);
                AppExecutors.getMainThread().post(() -> {
                    if (generation == current) {
                        options = loaded;
                        render();
                    }
                });
            } catch (RuntimeException e) {
                LogUtils.e("Could not load the next occurrence", e);
            }
        });
    }

    private void render() {
        View root = binding.getRoot();
        root.removeCallbacks(tick);
        if (alarm == null) {
            return;
        }

        Calendar now = DataModel.getDataModel().getCalendar();
        AlarmInstance skipped = options == null ? null : future(options.skipped(), now);
        AlarmInstance next = options == null ? null : future(options.upcoming(), now);
        boolean moved = next != null && next.mCloqOriginalWallTime != 0;

        binding.cloqAlarmIcon.setImageResource(skipped != null ? R.drawable.cloq_ic_skip
            : alarm.daysOfWeek.isRepeating() ? R.drawable.cloq_ic_repeat : R.drawable.cloq_ic_once);

        if (moved) {
            Calendar nextTime = next.getAlarmTime();
            binding.digitalClock.setTime(nextTime.get(Calendar.HOUR_OF_DAY), nextTime.get(Calendar.MINUTE));
            binding.cloqOriginalTime.setTime(alarm.hour, alarm.minutes);
            binding.cloqOriginalTime.setVisibility(View.VISIBLE);
        } else {
            binding.digitalClock.setTime(alarm.hour, alarm.minutes);
            binding.cloqOriginalTime.setVisibility(View.GONE);
        }

        String status = status(now, next);
        CharSequence header = status == null ? days()
            : context.getString(R.string.cloq_header, days(), status);
        if (status != null || options != null || !alarm.enabled) {
            HEADERS.put(alarm.id, header);
            binding.daysOfWeek.setText(header);
        } else if (!HEADERS.containsKey(alarm.id)) {
            binding.daysOfWeek.setText(header);
        }

        if (next != null && root.isAttachedToWindow()) {
            long millis = now.getTimeInMillis();
            root.postDelayed(tick, DateUtils.MINUTE_IN_MILLIS - millis % DateUtils.MINUTE_IN_MILLIS);
        }
    }

    @Nullable
    private String status(@NonNull Calendar now, @Nullable AlarmInstance next) {
        if (!alarm.enabled) {
            return context.getString(R.string.cloq_disabled);
        }
        AlarmInstance snoozed = AlarmVisualCache.getSnoozedAlarm(alarm.id);
        if (snoozed == null && alarm.instanceState == AlarmInstance.SNOOZE_STATE) {
            snoozed = holder.getAlarmInstance();
        }
        if (snoozed != null && !AlarmVisualCache.isDismissed(alarm.id)) {
            return context.getString(R.string.alarm_alert_snooze_until,
                DateFormat.getTimeFormat(context).format(snoozed.getAlarmTime().getTime()));
        }
        if (next == null) {
            return null;
        }
        long nextMillis = next.getAlarmTime().getTimeInMillis();
        return context.getString(R.string.cloq_remaining_at,
            CloqLook.remaining(context, nextMillis - now.getTimeInMillis()),
            CloqLook.when(context, nextMillis, now.getTimeInMillis()));
    }

    @NonNull
    private String days() {
        if (alarm.daysOfWeek.isRepeating()) {
            return alarm.daysOfWeek.toString(context, order);
        }
        if (alarm.isSpecifiedDate() && !alarm.isDateInThePast()) {
            return AlarmUtils.formatAlarmDate(context, alarm);
        }
        return context.getString(R.string.cloq_once);
    }

    @Nullable
    private static AlarmInstance future(@Nullable AlarmInstance instance, @NonNull Calendar now) {
        return instance != null && instance.getAlarmTime().after(now) ? instance : null;
    }

    private void showMenu(@NonNull View anchor) {
        Alarm selected = alarm;
        AlarmItemHolder selectedHolder = holder;
        if (selected == null) {
            return;
        }
        PopupMenu popup = new PopupMenu(anchor.getContext(), anchor);
        add(popup, R.string.cloq_menu_edit, () -> selectedHolder.getAlarmTimeClickHandler().openCloqEditor(selected));
        add(popup, selected.enabled ? R.string.cloq_menu_disable : R.string.cloq_menu_enable,
            () -> selectedHolder.getAlarmTimeClickHandler().setAlarmEnabled(selected, !selected.enabled));

        Calendar now = DataModel.getDataModel().getCalendar();
        if (selected.enabled && !selected.lock && !applying && options != null) {
            AlarmInstance skipped = future(options.skipped(), now);
            AlarmInstance next = future(options.upcoming(), now);
            if (skipped != null) {
                add(popup, R.string.cloq_menu_unskip,
                    () -> apply(selected, skipped, NextInstanceActions.Action.UNDO_SKIP, null));
            } else if (next != null) {
                add(popup, R.string.cloq_menu_skip,
                    () -> apply(selected, next, NextInstanceActions.Action.SKIP, null));
            }
            if (skipped == null && next != null) {
                add(popup, R.string.cloq_menu_adjust, () -> showAdjust(selected, next));
                if (next.mCloqOriginalWallTime != 0 && NextOccurrence.original(next).after(now)) {
                    add(popup, R.string.cloq_menu_revert,
                        () -> apply(selected, next, NextInstanceActions.Action.REVERT, null));
                }
            }
        }
        if (dismiss != null) {
            add(popup, selected.isDeleteAfterUse()
                ? R.string.alarm_alert_dismiss_and_delete_text : R.string.alarm_alert_dismiss_text, dismiss);
        }
        add(popup, R.string.cloq_menu_delete, () -> selectedHolder.getAlarmTimeClickHandler().deleteAlarm(selectedHolder));
        add(popup, R.string.cloq_menu_copy, () -> selectedHolder.getAlarmTimeClickHandler().duplicateAlarm(selected));
        add(popup, R.string.cloq_menu_test, () -> CloqAlarmTest.start(anchor.getContext(), selected));
        popup.show();
    }

    private static void add(@NonNull PopupMenu popup, int title, @NonNull Runnable action) {
        popup.getMenu().add(title).setOnMenuItemClickListener(item -> {
            action.run();
            return true;
        });
    }

    private void showAdjust(@NonNull Alarm selected, @NonNull AlarmInstance instance) {
        if (!(context instanceof FragmentActivity activity)) {
            return;
        }
        Calendar current = instance.getAlarmTime();
        MaterialTimePicker picker = new MaterialTimePicker.Builder()
            .setTimeFormat(DateFormat.is24HourFormat(context) ? TimeFormat.CLOCK_24H : TimeFormat.CLOCK_12H)
            .setHour(current.get(Calendar.HOUR_OF_DAY))
            .setMinute(current.get(Calendar.MINUTE))
            .setInputMode(MaterialTimePicker.INPUT_MODE_CLOCK)
            .setTitleText(R.string.cloq_menu_adjust)
            .build();
        picker.addOnPositiveButtonClickListener(v -> {
            // The new time stays on the day of the regular occurrence.
            Calendar day = NextOccurrence.original(instance);
            NextInstanceActions.TimeChoice choice = new NextInstanceActions.TimeChoice(day.get(Calendar.YEAR),
                day.get(Calendar.MONTH), day.get(Calendar.DAY_OF_MONTH), picker.getHour(), picker.getMinute());
            Calendar chosen = NextOccurrence.chosenTime(selected.getTimeZone(), choice.year(), choice.month(),
                choice.day(), choice.hour(), choice.minute());
            if (!NextOccurrence.canMove(selected, instance, chosen, DataModel.getDataModel().getCalendar())) {
                Toast.makeText(context, R.string.cloq_pick_valid_time, Toast.LENGTH_LONG).show();
                return;
            }
            apply(selected, instance, NextInstanceActions.Action.MOVE, choice);
        });
        picker.show(activity.getSupportFragmentManager(), "cloq_adjust_next");
    }

    private void apply(@NonNull Alarm selected, @NonNull AlarmInstance instance,
                       @NonNull NextInstanceActions.Action action, @Nullable NextInstanceActions.TimeChoice choice) {
        if (applying && alarm != null && alarm.id == selected.id) {
            return;
        }
        applying = true;
        int current = generation;
        Calendar expected = instance.getAlarmTime();
        Context app = context.getApplicationContext();
        View anchor = binding.getRoot();
        Typeface anchorFont = font;
        AlarmItemHolder selectedHolder = holder;
        AppExecutors.getDiskIO().execute(() -> {
            boolean applied;
            long nextMillis = 0;
            try {
                applied = NextInstanceActions.apply(app, selected.id, instance.mId, expected, action, choice);
                if (applied) {
                    AlarmInstance next = NextInstanceActions.options(app.getContentResolver(), selected.id).upcoming();
                    nextMillis = next == null ? 0 : next.getAlarmTime().getTimeInMillis();
                }
            } catch (RuntimeException e) {
                LogUtils.e("Could not change the next occurrence", e);
                applied = false;
            }
            boolean success = applied;
            long goesOff = nextMillis;
            AppExecutors.getMainThread().post(() -> {
                if (!success) {
                    Toast.makeText(context, R.string.cloq_occurrence_changed, Toast.LENGTH_LONG).show();
                } else if (goesOff > System.currentTimeMillis() && anchor.isAttachedToWindow()) {
                    CloqLook.showGoesOff(anchor, anchorFont, goesOff);
                }
                if (generation == current && alarm != null && alarm.id == selected.id) {
                    bind(selectedHolder, dismiss, font, order);
                }
            });
        });
    }
}
