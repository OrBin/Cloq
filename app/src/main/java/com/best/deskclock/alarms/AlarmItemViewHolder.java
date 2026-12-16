/*
 * Copyright (C) 2015 The Android Open Source Project
 * modified
 * SPDX-License-Identifier: Apache-2.0 AND GPL-3.0-only
 */

package com.best.deskclock.alarms;

import static android.view.View.GONE;
import static android.view.View.VISIBLE;
import static com.best.deskclock.settings.PreferencesDefaultValues.VISIBLE_LOCK_ICON;
import static com.best.deskclock.settings.PreferencesDefaultValues.VISIBLE_SYNC_ALARM_ICON;
import static com.best.deskclock.settings.PreferencesDefaultValues.VISIBLE_TIME_ZONE_ICON;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.HapticFeedbackConstantsCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.best.deskclock.R;
import com.best.deskclock.cloq.CloqAlarmRow;
import com.best.deskclock.databinding.AlarmItemBinding;
import com.best.deskclock.provider.Alarm;
import com.best.deskclock.provider.AlarmInstance;
import com.best.deskclock.uidata.UiConfig;
import com.best.deskclock.utils.ThemeUtils;
import com.best.deskclock.utils.Utils;

import java.util.TimeZone;

/**
 * ViewHolder for alarm items.
 */
public class AlarmItemViewHolder extends RecyclerView.ViewHolder {

    private static long mLastClickTime = 0;


    public final AlarmItemBinding mBinding;

    private final Context mContext;
    private final AlarmAdapter mAdapter;
    private final CloqAlarmRow mRow;
    private AlarmItemHolder mItemHolder;

    public int mItemPosition = 0;
    public int mTotalCount = 0;

    public AlarmItemViewHolder(@NonNull AlarmItemBinding binding, @NonNull AlarmAdapter alarmAdapter) {
        super(binding.getRoot());

        mContext = binding.getRoot().getContext();
        mBinding = binding;
        mAdapter = alarmAdapter;
        mRow = new CloqAlarmRow(binding);

        UiConfig.Screen screen = mAdapter.getScreen();

        itemView.setOnClickListener(v -> {
            long elapsedRealtime = Utils.elapsedRealtime();

            if (elapsedRealtime - mLastClickTime >= Utils.MIN_CLICK_INTERVAL) {
                mLastClickTime = elapsedRealtime;
                mItemHolder.getAlarmTimeClickHandler().openCloqEditor(mItemHolder.item);
            }
        });

        // Sync icon handler
        mBinding.syncIcon.setOnClickListener(v ->
            mItemHolder.getAlarmTimeClickHandler().onIconClicked(mBinding.syncIcon, screen.metrics()));

        // Globe icon handler
        mBinding.globeIcon.setOnClickListener(v ->
            mItemHolder.getAlarmTimeClickHandler().onGlobeClicked(mItemHolder.item, mBinding.globeIcon, screen.metrics()));

        // Lock icon handler
        mBinding.lockIcon.setOnClickListener(v ->
            mItemHolder.getAlarmTimeClickHandler().onIconClicked(mBinding.lockIcon, screen.metrics()));

        // Preemptive dismiss button handler
        mBinding.preemptiveDismissButton.setBackground(ThemeUtils.pillRippleDrawable(mContext, screen.metrics(), Color.TRANSPARENT));
    }

    public void applySettings() {
        UiConfig.Fonts currentFonts = mAdapter.getFonts();

        mBinding.preemptiveDismissButton.setTypeface(currentFonts.bold());
    }

    public AlarmItemHolder getItemHolder() {
        return mItemHolder;
    }

    public void bind(@NonNull final AlarmItemHolder itemHolder) {
        this.mItemHolder = itemHolder;
        final Alarm alarm = itemHolder.item;
        final AlarmInstance cachedNextInstance = AlarmVisualCache.getNextDismissedInstance(alarm.id);
        final AlarmInstance alarmInstance = cachedNextInstance != null
            ? cachedNextInstance
            : itemHolder.getAlarmInstance();

        bindClock(alarm);
        bindSyncIcon(alarm);
        bindGlobeIcon(alarm);
        bindLockAlarm(alarm);
        bindOnOffSwitch(alarm);
        Runnable menuDismiss = bindPreemptiveDismiss(alarm, alarmInstance);
        mRow.bind(itemHolder, menuDismiss, mAdapter.getFonts().general(), mAdapter.getWeekdayOrder());

        itemView.setContentDescription(mBinding.digitalClock.getText() + " " + alarm.getLabelOrDefault(mContext));
    }

    private void bindOnOffSwitch(@NonNull Alarm alarm) {
        mBinding.onOffButton.setOnCheckedChangeListener(null);
        mBinding.onOffButton.setChecked(alarm.enabled);
        mBinding.onOffButton.setContentDescription(mContext.getString(R.string.cloq_toggle_alarm,
            alarm.getLabelOrDefault(mContext)));
        mBinding.onOffButton.setOnCheckedChangeListener((compoundButton, checked) -> {
            mItemHolder.getAlarmTimeClickHandler().setAlarmEnabled(mItemHolder.item, checked);
            if (checked) {
                Utils.performHapticFeedback(
                    compoundButton, mAdapter.getHaptics().isVibrationsEnabled(), HapticFeedbackConstantsCompat.VIRTUAL_KEY);

                compoundButton.postDelayed(() ->
                    Utils.performHapticFeedback(
                        compoundButton, mAdapter.getHaptics().isVibrationsEnabled(), HapticFeedbackConstantsCompat.VIRTUAL_KEY), 50);
            } else {
                Utils.performHapticFeedback(
                    compoundButton, mAdapter.getHaptics().isVibrationsEnabled(), HapticFeedbackConstantsCompat.VIRTUAL_KEY);
            }
        });
    }

    private void bindClock(@NonNull Alarm alarm) {
        boolean is24HourMode = mAdapter.is24HourFormat();
        CharSequence format12 = mAdapter.getFormat12();
        CharSequence format24 = mAdapter.getFormat24();
        Typeface font = mAdapter.getFonts().general();

        mBinding.digitalClock.configure(is24HourMode, format12, format24);
        mBinding.digitalClock.setTypeface(font);
        mBinding.digitalClock.applyUserPreferredTextSizeSp(30);
        mBinding.digitalClock.setTime(alarm.hour, alarm.minutes);

        mBinding.cloqOriginalTime.configure(is24HourMode, format12, format24);
        mBinding.cloqOriginalTime.setTypeface(font);
    }

    private void bindSyncIcon(@NonNull Alarm alarm) {
        boolean isVisible = mAdapter.isStatusIconDisplayed(VISIBLE_SYNC_ALARM_ICON) && mAdapter.isAlarmSynced(alarm);
        mBinding.syncIcon.setVisibility(isVisible ? VISIBLE : GONE);
    }

    private void bindGlobeIcon(@NonNull Alarm alarm) {
        if (!mAdapter.isStatusIconDisplayed(VISIBLE_TIME_ZONE_ICON)) {
            mBinding.globeIcon.setVisibility(GONE);
            return;
        }

        TimeZone alarmTimeZone = alarm.getTimeZone();
        TimeZone defaultTimeZone = TimeZone.getDefault();

        long now = Utils.currentTimeMillis();
        int alarmOffset = alarmTimeZone.getOffset(now);
        int defaultOffset = defaultTimeZone.getOffset(now);

        mBinding.globeIcon.setVisibility(alarmOffset != defaultOffset ? VISIBLE : GONE);
    }

    private void bindLockAlarm(@NonNull Alarm alarm) {
        boolean isVisible = mAdapter.isStatusIconDisplayed(VISIBLE_LOCK_ICON) && alarm.lock;
        mBinding.lockIcon.setVisibility(isVisible ? VISIBLE : GONE);
    }

    @Nullable
    private Runnable bindPreemptiveDismiss(@NonNull Alarm alarm, @Nullable AlarmInstance instance) {
        mBinding.preemptiveDismissButton.setVisibility(GONE);
        if (instance == null || !mAdapter.getStateProvider().canPreemptivelyDismiss(alarm)
                || (AlarmVisualCache.isDismissed(alarm.id) && !mAdapter.getStateProvider().isDismissButtonDisplayed())) {
            return null;
        }

        AlarmItemHolder holder = mItemHolder;
        Runnable dismiss = () -> holder.getAlarmTimeClickHandler().dismissAlarmInstance(holder, instance);
        if (alarm.instanceState != AlarmInstance.SNOOZE_STATE && AlarmVisualCache.getSnoozedAlarm(alarm.id) == null) {
            return dismiss;
        }

        mBinding.preemptiveDismissButton.setText(alarm.isDeleteAfterUse()
            ? R.string.alarm_alert_dismiss_and_delete_text_button : R.string.alarm_alert_dismiss_text);
        mBinding.preemptiveDismissButton.setVisibility(VISIBLE);
        mBinding.preemptiveDismissButton.setOnClickListener(view -> {
            Utils.performHapticFeedback(view, mAdapter.getHaptics().isVibrationsEnabled(), HapticFeedbackConstantsCompat.VIRTUAL_KEY);
            dismiss.run();
        });
        return null;
    }

    // ********************
    // ** HELPER METHODS **
    // ********************

    public void updateBackground() {
        // Cloq rows are flat; the position feeds the swipe background only.
        mItemPosition = getBindingAdapterPosition();
        mTotalCount = mAdapter.getItemCount();
    }

    public void updateSyncIcon() {
        if (mItemHolder != null && mItemHolder.item != null) {
            bindSyncIcon(mItemHolder.item);
        }
    }

    public static long getLastClickTime() {
        return mLastClickTime;
    }

}
