// SPDX-License-Identifier: GPL-3.0-only
package com.best.deskclock.cloq;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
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
import com.best.deskclock.databinding.DeskClockBinding;
import com.best.deskclock.uicomponents.toast.SnackbarManager;
import com.best.deskclock.uidata.UiDataModel;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.google.android.material.shape.RelativeCornerSize;
import com.google.android.material.shape.ShapeAppearanceModel;
import com.google.android.material.snackbar.Snackbar;

import java.util.Calendar;
import java.util.Date;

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

    @NonNull
    public static String nextAlarmTitle(@NonNull Context context, long alarmMillis, long nowMillis) {
        if (alarmMillis <= nowMillis) {
            return context.getString(R.string.cloq_no_alarm_scheduled);
        }
        String time = time(context, alarmMillis);
        long delta = alarmMillis - nowMillis;
        int days = daysBetween(nowMillis, alarmMillis);
        if (delta < DateUtils.HOUR_IN_MILLIS) {
            return context.getString(R.string.cloq_title_in_minutes,
                (int) Math.max(1, delta / DateUtils.MINUTE_IN_MILLIS), time);
        } else if (days == 0) {
            return context.getString(R.string.cloq_title_in_hours, (int) (delta / DateUtils.HOUR_IN_MILLIS), time);
        } else if (days == 1) {
            return context.getString(R.string.cloq_title_tomorrow, time);
        }
        return context.getString(R.string.cloq_title_day, day(context, alarmMillis, days), time);
    }

    /** "Today 08:00", "Tomorrow 08:00", "Wed 08:00" or a short date. */
    @NonNull
    public static String when(@NonNull Context context, long alarmMillis, long nowMillis) {
        String time = time(context, alarmMillis);
        int days = daysBetween(nowMillis, alarmMillis);
        if (days == 0) {
            return context.getString(R.string.cloq_today_at, time);
        } else if (days == 1) {
            return context.getString(R.string.cloq_tomorrow_at, time);
        }
        return context.getString(R.string.cloq_day_at, day(context, alarmMillis, days), time);
    }

    /** "1 day 6 hours 59 minutes", rounded down to the minute. */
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
        Date date = new Date(alarmMillis);
        String dateTime = DateFormat.getDateFormat(context).format(date) + " " + DateFormat.getTimeFormat(context).format(date);
        String text = context.getString(R.string.cloq_goes_off_in,
            remaining(context, alarmMillis - System.currentTimeMillis()), dateTime);
        int onSnackbar = ContextCompat.getColor(context, R.color.cloq_on_snackbar);
        Snackbar snackbar = Snackbar.make(anchor, text, Snackbar.LENGTH_LONG)
            .setTextMaxLines(3)
            .setTextColor(onSnackbar)
            .setActionTextColor(onSnackbar);
        snackbar.setAction(android.R.string.ok, v -> snackbar.dismiss());
        SnackbarManager.show(snackbar, font);
        androidx.core.view.ViewCompat.setStateDescription(anchor, text);
    }

    private static String time(Context context, long millis) {
        return DateFormat.getTimeFormat(context).format(new Date(millis));
    }

    private static String day(Context context, long millis, int daysAway) {
        String skeleton = daysAway < 7 ? "EEE" : "MMMd";
        return DateFormat.format(DateFormat.getBestDateTimePattern(
            java.util.Locale.getDefault(), skeleton), millis).toString();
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
