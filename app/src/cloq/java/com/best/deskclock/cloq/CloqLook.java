// SPDX-License-Identifier: GPL-3.0-only
package com.best.deskclock.cloq;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.text.format.DateUtils;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.core.content.ContextCompat;
import androidx.core.view.WindowCompat;

import com.best.deskclock.DeskClock;
import com.best.deskclock.DeskClockApplication;
import com.best.deskclock.R;
import com.best.deskclock.data.SettingsDAO;
import com.best.deskclock.data.Weekdays;
import com.best.deskclock.databinding.DeskClockBinding;
import com.best.deskclock.uicomponents.toast.SnackbarManager;
import com.best.deskclock.uidata.UiDataModel;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.google.android.material.shape.RelativeCornerSize;
import com.google.android.material.shape.ShapeAppearanceModel;
import com.google.android.material.snackbar.Snackbar;

import java.text.DateFormatSymbols;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Quiet main-screen styling and the shared wording for alarm times. */
public final class CloqLook {
    private static final int FAB_SIZE_DP = 56;
    private static final int FAB_MARGIN_DP = 16;

    private static long sNextAlarmMillis;

    private CloqLook() {}

    public static void styleMainScreen(@NonNull Activity activity, @NonNull DeskClockBinding binding) {
        int topBar = ContextCompat.getColor(activity, R.color.cloq_top_bar);
        int onTopBar = ContextCompat.getColor(activity, R.color.cloq_on_top_bar);
        binding.deskClockRootView.setBackgroundColor(ContextCompat.getColor(activity, R.color.cloq_status_bar));
        ((View) binding.toolbar.getParent()).setBackgroundColor(topBar);
        binding.contentView.setBackgroundColor(MaterialColors.getColor(binding.contentView, android.R.attr.colorBackground));
        binding.toolbar.setTitleTextAppearance(activity, R.style.CloqToolbarTitle);
        binding.toolbar.setTitleTextColor(onTopBar);
        if (binding.toolbar.getOverflowIcon() != null) {
            binding.toolbar.getOverflowIcon().setTint(onTopBar);
        }
        WindowCompat.getInsetsController(activity.getWindow(), activity.getWindow().getDecorView())
            .setAppearanceLightStatusBars(false);

        ColorStateList onPrimary = ColorStateList.valueOf(
            MaterialColors.getColor(binding.fab, com.google.android.material.R.attr.colorOnPrimary));
        for (FloatingActionButton button : new FloatingActionButton[]{binding.fab, binding.leftButton, binding.rightButton}) {
            button.setImageTintList(onPrimary);
            button.setShapeAppearanceModel(ShapeAppearanceModel.builder()
                .setAllCornerSizes(new RelativeCornerSize(0.5f)).build());
        }
    }

    /** Called whenever the selected tab is shown. */
    public static void onTabShown(@NonNull DeskClock activity, @NonNull DeskClockBinding binding, boolean isAlarmTab) {
        tintToolbarMenu(binding.toolbar.getMenu(), ContextCompat.getColor(activity, R.color.cloq_on_top_bar));
        binding.toolbar.post(() ->
            tintToolbarMenu(binding.toolbar.getMenu(), ContextCompat.getColor(activity, R.color.cloq_on_top_bar)));

        // The alarm list keeps a corner FAB. Other tabs keep their centered controls.
        ViewGroup.LayoutParams params = binding.fab.getLayoutParams();
        if (params instanceof ConstraintLayout.LayoutParams lp) {
            float density = activity.getResources().getDisplayMetrics().density;
            lp.horizontalBias = isAlarmTab ? 1f : 0.5f;
            lp.setMarginEnd(isAlarmTab ? Math.round(FAB_MARGIN_DP * density) : 0);
            lp.bottomMargin = Math.round((isAlarmTab ? FAB_MARGIN_DP : 10) * density);
            binding.fab.setLayoutParams(lp);
            int sizeDp = isAlarmTab ? FAB_SIZE_DP : SettingsDAO.getCentralFabSize(DeskClockApplication.getDefaultSharedPreferences(activity));
            binding.fab.setCustomSize(Math.round(sizeDp * density));
        }

        if (isAlarmTab && SettingsDAO.isToolbarTitleDisplayed(DeskClockApplication.getDefaultSharedPreferences(activity))) {
            binding.toolbar.setTitle(nextAlarmTitle(activity, sNextAlarmMillis, System.currentTimeMillis()));
        }
    }

    private static void tintToolbarMenu(@NonNull Menu menu, int color) {
        for (int i = 0; i < menu.size(); i++) {
            MenuItem item = menu.getItem(i);
            if (item.getIcon() != null) {
                item.getIcon().mutate().setTint(color);
            }
        }
    }

    /** Shows the next alarm in the toolbar while the alarm tab is selected. */
    public static void showNextAlarm(@NonNull Activity activity, long nextAlarmMillis) {
        sNextAlarmMillis = nextAlarmMillis;
        if (activity instanceof DeskClock deskClock
                && UiDataModel.getUiDataModel().getSelectedTab() == UiDataModel.Tab.ALARMS
                && SettingsDAO.isToolbarTitleDisplayed(DeskClockApplication.getDefaultSharedPreferences(deskClock))) {
            deskClock.getDeskClockBinding().toolbar.setTitle(
                nextAlarmTitle(activity, nextAlarmMillis, System.currentTimeMillis()));
        }
    }

    /** "Next: 08:00 · in 6 h" within a day, otherwise "Next: Wed 08:00". */
    @NonNull
    public static String nextAlarmTitle(@NonNull Context context, long alarmMillis, long nowMillis) {
        if (alarmMillis <= nowMillis) {
            return context.getString(R.string.cloq_no_alarm_scheduled);
        }
        String time = time(context, alarmMillis);
        long delta = alarmMillis - nowMillis;
        if (delta < DateUtils.DAY_IN_MILLIS) {
            int hours = (int) (delta / DateUtils.HOUR_IN_MILLIS);
            String rounded = hours > 0
                ? context.getResources().getQuantityString(R.plurals.cloq_hours, hours, hours)
                : remaining(context, delta);
            return context.getString(R.string.cloq_title_soon, time, rounded);
        }
        return context.getString(R.string.cloq_title_later, day(context, alarmMillis, daysBetween(nowMillis, alarmMillis)), time);
    }

    /** Enabled days in week order, with runs of three or more collapsed: "Sun–Thu", "Mon, Wed, Fri". */
    @NonNull
    public static String days(@NonNull Context context, @NonNull Weekdays weekdays, @NonNull Weekdays.Order order) {
        if (weekdays.isAllDaysSelected()) {
            return context.getString(R.string.cloq_every_day);
        }
        String[] names = dayNames();
        List<Integer> week = order.getCalendarDays();
        List<String> parts = new ArrayList<>();
        int i = 0;
        while (i < week.size()) {
            if (!weekdays.isBitOn(week.get(i))) {
                i++;
                continue;
            }
            int end = i;
            while (end + 1 < week.size() && weekdays.isBitOn(week.get(end + 1))) {
                end++;
            }
            if (end - i >= 2) {
                parts.add(context.getString(R.string.cloq_day_range, names[week.get(i)], names[week.get(end)]));
            } else {
                for (int k = i; k <= end; k++) {
                    parts.add(names[week.get(k)]);
                }
            }
            i = end + 1;
        }
        return TextUtils.join(", ", parts);
    }

    /** "1 day 6 h 59 min", rounded down to the minute. */
    @NonNull
    public static String remaining(@NonNull Context context, long deltaMillis) {
        long minutesTotal = deltaMillis / DateUtils.MINUTE_IN_MILLIS;
        if (minutesTotal < 1) {
            return context.getString(R.string.cloq_less_than_minute);
        }
        int days = (int) (minutesTotal / (24 * 60));
        int hours = (int) (minutesTotal / 60 % 24);
        int minutes = (int) (minutesTotal % 60);
        StringBuilder text = new StringBuilder();
        if (days > 0) {
            text.append(context.getResources().getQuantityString(R.plurals.cloq_days, days, days));
        }
        if (hours > 0) {
            if (text.length() > 0) text.append(' ');
            text.append(context.getResources().getQuantityString(R.plurals.cloq_hours, hours, hours));
        }
        if (minutes > 0) {
            if (text.length() > 0) text.append(' ');
            text.append(context.getResources().getQuantityString(R.plurals.cloq_minutes, minutes, minutes));
        }
        return text.toString();
    }

    public static void showGoesOff(@NonNull View anchor, @NonNull Typeface font, long alarmMillis) {
        Context context = anchor.getContext();
        long now = System.currentTimeMillis();
        String dayTime = day(context, alarmMillis, daysBetween(now, alarmMillis)) + " " + time(context, alarmMillis);
        String text = context.getString(R.string.cloq_goes_off_in, remaining(context, alarmMillis - now), dayTime);
        int onSnackbar = ContextCompat.getColor(context, R.color.cloq_on_snackbar);
        Snackbar snackbar = Snackbar.make(anchor, text, Snackbar.LENGTH_LONG)
            .setTextMaxLines(2)
            .setTextColor(onSnackbar)
            .setActionTextColor(onSnackbar);
        snackbar.setAction(android.R.string.ok, v -> snackbar.dismiss());
        SnackbarManager.show(snackbar, font);
        androidx.core.view.ViewCompat.setStateDescription(anchor, text);
    }

    /** Narrow weekday names when they are unambiguous (Hebrew "א׳"), otherwise short ones ("Sun"). */
    private static String[] dayNames() {
        String[] narrow = new String[8];
        SimpleDateFormat format;
        try {
            format = new SimpleDateFormat("ccccc", Locale.getDefault());
        } catch (IllegalArgumentException plainJvm) {
            return new DateFormatSymbols().getShortWeekdays();
        }
        Calendar day = Calendar.getInstance();
        Set<String> distinct = new HashSet<>();
        for (int d = Calendar.SUNDAY; d <= Calendar.SATURDAY; d++) {
            day.set(Calendar.DAY_OF_WEEK, d);
            narrow[d] = format.format(day.getTime());
            distinct.add(narrow[d]);
        }
        return distinct.size() == 7 ? narrow : new DateFormatSymbols().getShortWeekdays();
    }

    private static String time(Context context, long millis) {
        return DateFormat.getTimeFormat(context).format(new Date(millis));
    }

    private static String day(Context context, long millis, int daysAway) {
        String skeleton = daysAway < 7 ? "EEE" : "MMMd";
        return DateFormat.format(DateFormat.getBestDateTimePattern(
            Locale.getDefault(), skeleton), millis).toString();
    }

    static int daysBetween(long fromMillis, long toMillis) {
        Calendar from = startOfDay(fromMillis);
        Calendar to = startOfDay(toMillis);
        int days = 0;
        while (from.before(to)) {
            from.add(Calendar.DAY_OF_YEAR, 1);
            days++;
        }
        return days;
    }

    private static Calendar startOfDay(long millis) {
        Calendar day = Calendar.getInstance();
        day.setTimeInMillis(millis);
        day.set(Calendar.HOUR_OF_DAY, 0);
        day.set(Calendar.MINUTE, 0);
        day.set(Calendar.SECOND, 0);
        day.set(Calendar.MILLISECOND, 0);
        return day;
    }
}
