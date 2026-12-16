// SPDX-License-Identifier: GPL-3.0-only

package com.best.deskclock.cloq;

import static com.best.deskclock.settings.PreferencesDefaultValues.SPINNER_TIME_PICKER_STYLE;

import android.app.Dialog;
import android.content.Context;
import android.os.Bundle;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.Insets;
import androidx.core.os.BundleCompat;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentManager;

import com.best.deskclock.DeskClockApplication;
import com.best.deskclock.R;
import com.best.deskclock.data.SettingsDAO;
import com.best.deskclock.data.Weekdays;
import com.best.deskclock.databinding.CloqAlarmEditorBinding;
import com.best.deskclock.dialogfragment.MaterialTimePickerDialogFragment;
import com.best.deskclock.dialogfragment.SpinnerTimePickerDialogFragment;
import com.best.deskclock.provider.Alarm;
import com.best.deskclock.uidata.UiDataModel;
import com.best.deskclock.utils.ThemeUtils;
import com.google.android.material.datepicker.CalendarConstraints;
import com.google.android.material.datepicker.DateValidatorPointForward;
import com.google.android.material.datepicker.MaterialDatePicker;

import java.util.Calendar;
import java.util.List;
import java.util.TimeZone;

/** Full-screen alarm editor laid out like a classic form: recurrence, time, days, note. */
public final class CloqAlarmEditor extends DialogFragment {

    public static final String REQUEST_KEY = "cloq_alarm_editor";
    public static final String RESULT_ALARM = "alarm";
    public static final String RESULT_IS_NEW = "is_new";
    public static final String RESULT_MORE = "more";
    /** True when only fields that keep the pending occurrence (note, auto-delete) changed. */
    public static final String RESULT_MINOR = "minor";

    private static final String TAG = "cloq_alarm_editor";
    private static final String TAG_TIME = "cloq_editor_time";
    private static final String TAG_DATE = "cloq_editor_date";
    private static final String ARG_ALARM = "alarm";
    private static final String ARG_IS_NEW = "is_new";
    private static final String STATE_ALARM = "state_alarm";
    private static final String STATE_MODE = "state_mode";

    private static final int MODE_DAYS = 0;
    private static final int MODE_ONCE = 1;
    private static final int MODE_DATE = 2;

    private CloqAlarmEditorBinding mBinding;
    private Alarm mAlarm;
    private boolean mIsNew;
    private int mMode;

    public static void show(@NonNull FragmentManager fm, @NonNull Alarm alarm, boolean isNew) {
        if (fm.isStateSaved() || fm.findFragmentByTag(TAG) != null) {
            return;
        }
        Bundle args = new Bundle();
        args.putParcelable(ARG_ALARM, alarm);
        args.putBoolean(ARG_IS_NEW, isNew);
        CloqAlarmEditor editor = new CloqAlarmEditor();
        editor.setArguments(args);
        editor.show(fm, TAG);
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setStyle(STYLE_NO_TITLE, R.style.CloqEditorDialog);
        Bundle args = requireArguments();
        mIsNew = args.getBoolean(ARG_IS_NEW);
        Bundle source = savedInstanceState != null ? savedInstanceState : args;
        mAlarm = BundleCompat.getParcelable(source, savedInstanceState != null ? STATE_ALARM : ARG_ALARM, Alarm.class);
        mMode = savedInstanceState != null ? savedInstanceState.getInt(STATE_MODE) : initialMode(mAlarm);
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        Dialog dialog = super.onCreateDialog(savedInstanceState);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        return dialog;
    }

    @Override
    public void onStart() {
        super.onStart();
        Window window = requireDialog().getWindow();
        if (window != null) {
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            WindowCompat.setDecorFitsSystemWindows(window, false);
            var controller = WindowCompat.getInsetsController(window, window.getDecorView());
            controller.setAppearanceLightStatusBars(false);
            controller.setAppearanceLightNavigationBars(!ThemeUtils.isNight(getResources()));
        }
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        mBinding = CloqAlarmEditorBinding.inflate(inflater, container, false);
        ViewCompat.setOnApplyWindowInsetsListener(mBinding.getRoot(), (root, windowInsets) -> {
            Insets bars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars()
                | WindowInsetsCompat.Type.displayCutout() | WindowInsetsCompat.Type.ime());
            root.setPadding(bars.left, bars.top, bars.right, 0);
            mBinding.cloqEditorScroll.setPadding(0, 0, 0, bars.bottom);
            return WindowInsetsCompat.CONSUMED;
        });
        return mBinding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        bindToolbar();
        bindRecurrence();
        buildDayToggles();
        mBinding.cloqTime.setOnClickListener(v -> showTimePicker());
        mBinding.cloqDate.setOnClickListener(v -> showDatePicker());
        mBinding.cloqMore.setOnClickListener(v -> save(true));
        if (savedInstanceState == null) {
            mBinding.cloqNote.setText(mAlarm.label);
            mBinding.cloqAutoDelete.setChecked(mAlarm.deleteAfterUse);
        }
        listenTime();
        restorePickerListeners();
        render();
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (mBinding != null) {
            readForm();
        }
        outState.putParcelable(STATE_ALARM, mAlarm);
        outState.putInt(STATE_MODE, mMode);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        mBinding = null;
    }

    private void bindToolbar() {
        mBinding.cloqEditorToolbar.setNavigationOnClickListener(v -> dismiss());
        Menu menu = mBinding.cloqEditorToolbar.getMenu();
        MenuItem save = menu.add(Menu.NONE, R.id.cloq_editor_save, Menu.NONE, R.string.cloq_editor_save);
        save.setIcon(R.drawable.cloq_ic_check);
        save.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        menu.add(Menu.NONE, R.id.cloq_editor_more, Menu.NONE, R.string.cloq_editor_more);
        mBinding.cloqEditorToolbar.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == R.id.cloq_editor_save) {
                save(false);
                return true;
            }
            if (item.getItemId() == R.id.cloq_editor_more) {
                save(true);
                return true;
            }
            return false;
        });
        int white = requireContext().getColor(R.color.cloq_on_top_bar);
        if (mBinding.cloqEditorToolbar.getOverflowIcon() != null) {
            mBinding.cloqEditorToolbar.getOverflowIcon().setTint(white);
        }
        if (save.getIcon() != null) {
            save.getIcon().mutate().setTint(white);
        }
    }

    private void bindRecurrence() {
        Context ctx = requireContext();
        ArrayAdapter<String> adapter = new ArrayAdapter<>(ctx, android.R.layout.simple_spinner_item, new String[] {
            ctx.getString(R.string.cloq_recurrence_days),
            ctx.getString(R.string.cloq_recurrence_once),
            ctx.getString(R.string.cloq_recurrence_date),
        });
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        mBinding.cloqRecurrence.setAdapter(adapter);
        mBinding.cloqRecurrence.setSelection(mMode, false);
        mBinding.cloqRecurrence.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (position == mMode) {
                    return;
                }
                mMode = position;
                if (mMode == MODE_DAYS && !mAlarm.daysOfWeek.isRepeating()) {
                    mAlarm.daysOfWeek = Weekdays.fromBits(0x7F);
                    syncDayToggles();
                }
                if (mMode == MODE_DATE && !isFutureDate(mAlarm)) {
                    setDate(tomorrow());
                }
                render();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
    }

    private void buildDayToggles() {
        Context ctx = requireContext();
        UiDataModel ui = UiDataModel.getUiDataModel();
        List<Integer> order = SettingsDAO.getWeekdayOrder(DeskClockApplication.getDefaultSharedPreferences(ctx))
            .getCalendarDays();
        int size = Math.round(40 * ctx.getResources().getDisplayMetrics().density);
        mBinding.cloqDays.removeAllViews();
        for (int calendarDay : order) {
            FrameLayout cell = new FrameLayout(ctx);
            cell.setLayoutParams(new android.widget.LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            TextView day = new TextView(ctx);
            day.setLayoutParams(new FrameLayout.LayoutParams(size, size, Gravity.CENTER));
            day.setGravity(Gravity.CENTER);
            day.setBackgroundResource(R.drawable.cloq_day_toggle);
            day.setTextColor(ctx.getColorStateList(R.color.cloq_day_text));
            day.setTextSize(14);
            day.setText(ui.getShortWeekday(calendarDay));
            day.setContentDescription(ui.getLongWeekday(calendarDay));
            day.setTag(calendarDay);
            day.setOnClickListener(v -> {
                boolean on = !day.isActivated();
                day.setActivated(on);
                mAlarm.daysOfWeek = mAlarm.daysOfWeek.setBit(calendarDay, on);
            });
            ViewCompat.setAccessibilityDelegate(day, new AccessibilityDelegateCompat() {
                @Override
                public void onInitializeAccessibilityNodeInfo(@NonNull View host, @NonNull AccessibilityNodeInfoCompat info) {
                    super.onInitializeAccessibilityNodeInfo(host, info);
                    info.setCheckable(true);
                    info.setChecked(host.isActivated());
                }
            });
            cell.addView(day);
            mBinding.cloqDays.addView(cell);
        }
        syncDayToggles();
    }

    private void syncDayToggles() {
        for (int i = 0; i < mBinding.cloqDays.getChildCount(); i++) {
            View day = ((ViewGroup) mBinding.cloqDays.getChildAt(i)).getChildAt(0);
            day.setActivated(mAlarm.daysOfWeek.isBitOn((Integer) day.getTag()));
        }
    }

    private void render() {
        Context ctx = requireContext();
        Calendar time = Calendar.getInstance();
        time.set(Calendar.HOUR_OF_DAY, mAlarm.hour);
        time.set(Calendar.MINUTE, mAlarm.minutes);
        mBinding.cloqTime.setText(DateFormat.getTimeFormat(ctx).format(time.getTime()));
        mBinding.cloqDaysGroup.setVisibility(mMode == MODE_DAYS ? View.VISIBLE : View.GONE);
        mBinding.cloqDateGroup.setVisibility(mMode == MODE_DATE ? View.VISIBLE : View.GONE);
        mBinding.cloqAutoDeleteGroup.setVisibility(mMode == MODE_DAYS ? View.GONE : View.VISIBLE);
        mBinding.cloqEditorToolbar.setTitle(mIsNew ? R.string.cloq_editor_title_new : R.string.cloq_editor_title_edit);
        if (mMode == MODE_DATE) {
            Calendar date = Calendar.getInstance();
            date.clear();
            date.set(mAlarm.year, mAlarm.month, mAlarm.day);
            mBinding.cloqDate.setText(DateFormat.format(
                DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), "EEE MMM d yyyy"),
                date));
        }
    }

    /** Honors the time picker style chosen in the upstream alarm settings. */
    private void showTimePicker() {
        FragmentManager fm = getChildFragmentManager();
        if (fm.findFragmentByTag(TAG_TIME) != null) {
            return;
        }
        var prefs = DeskClockApplication.getDefaultSharedPreferences(requireContext());
        String style = SettingsDAO.getMaterialTimePickerStyle(prefs);
        if (style.equals(SPINNER_TIME_PICKER_STYLE)) {
            SpinnerTimePickerDialogFragment.show(fm, SpinnerTimePickerDialogFragment.newInstance(mAlarm.hour, mAlarm.minutes));
        } else {
            MaterialTimePickerDialogFragment.show(requireContext(), fm, TAG_TIME, mAlarm.hour, mAlarm.minutes, style,
                ThemeUtils.loadFont(SettingsDAO.getAlarmFont(prefs)), ThemeUtils.loadFont(SettingsDAO.getGeneralFont(prefs)));
        }
    }

    private void listenTime() {
        FragmentManager fm = getChildFragmentManager();
        fm.setFragmentResultListener(MaterialTimePickerDialogFragment.REQUEST_KEY, getViewLifecycleOwner(),
            (key, result) -> setTime(result.getInt(MaterialTimePickerDialogFragment.BUNDLE_KEY_HOURS),
                result.getInt(MaterialTimePickerDialogFragment.BUNDLE_KEY_MINUTES)));
        fm.setFragmentResultListener(SpinnerTimePickerDialogFragment.REQUEST_KEY, getViewLifecycleOwner(),
            (key, result) -> setTime(result.getInt(SpinnerTimePickerDialogFragment.BUNDLE_KEY_HOURS),
                result.getInt(SpinnerTimePickerDialogFragment.BUNDLE_KEY_MINUTES)));
    }

    private void setTime(int hour, int minute) {
        mAlarm.hour = hour;
        mAlarm.minutes = minute;
        render();
    }

    private void showDatePicker() {
        Calendar utc = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        utc.clear();
        utc.set(mAlarm.year, mAlarm.month, mAlarm.day);
        MaterialDatePicker<Long> picker = MaterialDatePicker.Builder.datePicker()
            .setSelection(utc.getTimeInMillis())
            .setCalendarConstraints(new CalendarConstraints.Builder()
                .setValidator(DateValidatorPointForward.now())
                .build())
            .build();
        picker.show(getChildFragmentManager(), TAG_DATE);
        listenDate(picker);
    }

    @SuppressWarnings("unchecked")
    private void restorePickerListeners() {
        if (getChildFragmentManager().findFragmentByTag(TAG_DATE) instanceof MaterialDatePicker<?> date) {
            listenDate((MaterialDatePicker<Long>) date);
        }
    }

    private void listenDate(MaterialDatePicker<Long> picker) {
        picker.clearOnPositiveButtonClickListeners();
        picker.addOnPositiveButtonClickListener(selection -> {
            Calendar utc = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
            utc.setTimeInMillis(selection);
            Calendar local = Calendar.getInstance();
            local.clear();
            local.set(utc.get(Calendar.YEAR), utc.get(Calendar.MONTH), utc.get(Calendar.DAY_OF_MONTH));
            setDate(local);
            render();
        });
    }

    private void readForm() {
        CharSequence note = mBinding.cloqNote.getText();
        mAlarm.label = note == null ? "" : note.toString().trim();
        if (mMode != MODE_DAYS) {
            mAlarm.deleteAfterUse = mBinding.cloqAutoDelete.isChecked();
        }
    }

    private void save(boolean openMoreSettings) {
        readForm();
        switch (mMode) {
            case MODE_DAYS -> {
                if (!mAlarm.daysOfWeek.isRepeating()) {
                    Toast.makeText(requireContext(), R.string.cloq_editor_pick_day, Toast.LENGTH_SHORT).show();
                    return;
                }
            }
            case MODE_ONCE -> {
                mAlarm.daysOfWeek = Weekdays.NONE;
                Alarm original = originalAlarm();
                boolean timeMoved = mAlarm.hour != original.hour || mAlarm.minutes != original.minutes;
                // A past date is rescheduled for today or tomorrow by the scheduler, so keep it unless the time moved.
                if (isFutureDate(mAlarm) || (timeMoved && mAlarm.isDateInThePast())) {
                    setDate(Calendar.getInstance());
                }
            }
            case MODE_DATE -> {
                mAlarm.daysOfWeek = Weekdays.NONE;
                if (!isFutureMoment(mAlarm)) {
                    Toast.makeText(requireContext(), R.string.cloq_editor_in_past, Toast.LENGTH_SHORT).show();
                    return;
                }
            }
            default -> {
            }
        }
        Bundle result = new Bundle();
        result.putParcelable(RESULT_ALARM, mAlarm);
        result.putBoolean(RESULT_IS_NEW, mIsNew);
        result.putBoolean(RESULT_MORE, openMoreSettings);
        Alarm original = originalAlarm();
        result.putBoolean(RESULT_MINOR, !mIsNew && original.enabled && !mAlarm.hasTimeChanged(original));
        getParentFragmentManager().setFragmentResult(REQUEST_KEY, result);
        dismiss();
    }

    @NonNull
    private Alarm originalAlarm() {
        return BundleCompat.getParcelable(requireArguments(), ARG_ALARM, Alarm.class);
    }

    private void setDate(Calendar date) {
        mAlarm.year = date.get(Calendar.YEAR);
        mAlarm.month = date.get(Calendar.MONTH);
        mAlarm.day = date.get(Calendar.DAY_OF_MONTH);
    }

    private static int initialMode(Alarm alarm) {
        if (alarm.daysOfWeek.isRepeating()) {
            return MODE_DAYS;
        }
        return isFutureDate(alarm) ? MODE_DATE : MODE_ONCE;
    }

    /** True when the alarm's date is after today, so it is a deliberate "date specific" alarm. */
    private static boolean isFutureDate(Alarm alarm) {
        Calendar date = Calendar.getInstance();
        date.clear();
        date.set(alarm.year, alarm.month, alarm.day);
        return date.after(startOfToday());
    }

    private static boolean isFutureMoment(Alarm alarm) {
        Calendar at = Calendar.getInstance();
        at.clear();
        at.set(alarm.year, alarm.month, alarm.day, alarm.hour, alarm.minutes);
        return at.getTimeInMillis() > System.currentTimeMillis();
    }

    private static Calendar startOfToday() {
        Calendar today = Calendar.getInstance();
        today.set(Calendar.HOUR_OF_DAY, 0);
        today.set(Calendar.MINUTE, 0);
        today.set(Calendar.SECOND, 0);
        today.set(Calendar.MILLISECOND, 0);
        return today;
    }

    private static Calendar tomorrow() {
        Calendar tomorrow = startOfToday();
        tomorrow.add(Calendar.DAY_OF_YEAR, 1);
        return tomorrow;
    }
}
