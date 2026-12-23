# Cloq

Cloq is a modified build of [BlackyHawky Clock](https://github.com/BlackyHawky/Clock). The initial Cloq changes are dated December 12, 2026. The original copyright and license notices are retained. See [GPL-3.0](LICENSE) and the [Apache-2.0 license for the applicable AOSP code](LICENSE-Apache-2.0). The `cloq_ic_*` vector icons come from Google Material Icons under the same Apache-2.0 license.

## What Cloq adds

- Skip the next alarm, with undo.
- Change the next alarm time once, with a marker and a revert option.
- Home Assistant sync for the next alarm and alarm events. It uses local and remote routes and queues updates while offline. Sync is off by default.
- A check for battery restrictions, with extra steps for manufacturers that limit background apps aggressively (currently Samsung).
- A redesigned alarm list and editor, with UX and wording improvements.

## Install and connect

Build with Android SDK 37.0, Build-Tools 36.0.0, and a JDK supported by the Gradle wrapper. Run the build and tests from the repository root.

```sh
bash gradlew :app:assembleCloqDebug :app:testCloqDebugUnitTest
```

The debug APK is in `app/build/outputs/apk/cloq/debug/` and installs as `orbin.cloq.debug`. The release app ID is `orbin.cloq`. Both use their own storage and provider authority. When two clock apps have active alarms, the Android alarm icon can reflect whichever app will ring first.

The toolbar on the Alarms screen shows the next wake-up, for example "Next: 08:00 · in 6 h". The list sorts enabled alarms by their next occurrence. Each row shows the days (for example "Sun–Thu"), the time until the alarm, an icon, the time, the note, and a switch.

- Tap **+** to add an alarm, or hold it to set one after a delay.
- Tap a row to open the editor. The editor has repeat (Weekly, Once, On a date), time, days, date, note, and auto-delete. **Sound, vibration and more** saves the alarm and opens the full upstream settings sheet.
- Open the **⋮** menu on a row for **Skip next**, **Undo skip**, **Change next time**, **Revert to normal time**, **Delete**, **Duplicate**, and **Preview**.
- **Change next time** changes the time only. The new time applies on the same day as the regular occurrence. A moved occurrence shows the new time next to the struck-through regular time.
- **Preview** opens the ringing screen. It does not play the sound.

1. In Cloq, open **Settings → Home Assistant → Server**.
2. Enter your Home Assistant HTTPS base URL and a long-lived access token from your Home Assistant profile. **Connect** registers a Cloq device with the standard Mobile App integration. You can revoke the access token after registration. Cloq uses the webhook credential returned by Home Assistant for subsequent requests.
3. Optionally configure **Local connection** with the internal URL and the exact home Wi-Fi name. Grant precise location and background location through **Allow home Wi-Fi access**. On Android 17 and later, also grant local network access. Cloq checks the Wi-Fi name on the phone and routes through that Wi-Fi connection. Outside the selected network, or if Android withholds its name, Cloq uses the configured HTTPS URL. Local HTTP exposes the webhook credential to the local network, so prefer local HTTPS when available.
4. Tap **Send test** to publish the current schedule. **Last sync** shows the last successful schedule update and any subsequent error. In Home Assistant, open **Settings → Devices & services → Mobile App** and inspect the Cloq device. The expected entity ID is `sensor.cloq_next_alarm`. Home Assistant may assign a different entity ID if that name is already in use.

If Android loses the Keystore key or the registration is removed in Home Assistant, connect again with a valid token. Turning sync off stops future updates. The last value already received by Home Assistant stays there until a new update.

## Home Assistant automation example

Home Assistant receives a timestamp sensor from its Mobile App integration. The sensor attributes include `next_alarm`, `label`, `alarm_id`, and `modified`. An empty schedule sends JSON null for the time, label and ID. The sensor then appears as unknown.

```yaml
alias: Cloq pre-alarm test
triggers:
  - trigger: time
    at:
      entity_id: sensor.cloq_next_alarm
      offset: "-00:20:00"
actions:
  - action: persistent_notification.create
    data:
      title: Cloq pre-alarm test
      message: The next scheduled alarm is in 20 minutes.
mode: single
```

The [Home Assistant time trigger](https://www.home-assistant.io/triggers/time/) uses the next valid future timestamp. Choose an offset that leaves time for sync if you frequently make last-minute alarm changes. If the phone is offline, Home Assistant keeps its last received state until a new update arrives.

Cloq also sends `cloq_alarm_started`, `cloq_alarm_snoozed`, `cloq_alarm_dismissed`, `cloq_alarm_skipped`, and `cloq_alarm_cancelled`. Events include `event_id`, `alarm_id`, `label`, `alarm_time`, and `occurred_at`. The snooze event includes `snooze_until`. The timestamp sensor continues to represent the next scheduled wake-up. Events can be retried, so automations that need to handle each event once can use the stable `event_id` to identify repeat deliveries.

Cloq sends `cloq_alarm_cancelled` when you dismiss an upcoming alarm early, delete it, or turn it off. An early dismiss can come from the notification, the row menu, or an Android dismiss intent such as a voice command. The boolean `was_next` is true if the cancelled occurrence was the one that the timestamp sensor reported before the cancel. If you turn off a group of alarms that sync by label, each alarm sends its own event, and at most one has `was_next: true`. These rules also apply:

- **Skip next** sends only `cloq_alarm_skipped`. An edit, a pause, and a backup restore send no event.
- If the alarm is ringing or snoozed when you delete it, turn it off, or dismiss it, Cloq sends `cloq_alarm_dismissed` instead.
- **Undo** after a delete does not send an event that takes back the cancel.

## Device and Home Assistant checklist

- [ ] Install Cloq alongside upstream Clock. Confirm both appear separately. On a fresh Cloq install, confirm Home Assistant sync is off and creating alarms works with networking disabled.
- [ ] In **Settings → Home Assistant → Battery and alarm permissions**, confirm that Android grants the battery optimization exemption. On Samsung devices, in **App info → Battery**, select **Unrestricted**. Under **Settings → Battery → Background usage limits**, remove Cloq from Sleeping and Deep sleeping apps and add it to Never sleeping apps if One UI offers the option. [Samsung background usage limits](https://developer.samsung.com/mobile/app-management.html)
- [ ] Create a repeating alarm several minutes out. From the row menu, choose **Skip next**. Verify the row shows the skip icon, the next eligible date is reported, and the skipped alarm stays silent. Repeat with **Undo skip** before the scheduled time and verify the alarm rings. Repeat with a one-time, delete-after-use alarm.
- [ ] In a repeating alarm’s row menu, choose **Change next time** and move it earlier. Choose **Revert to normal time** from the same menu while its normal time is in the future. Check the row, notification, and next-alarm widget. Move it again and let it ring, then dismiss it. Confirm it rings once and resumes its regular schedule on the following eligible date. Choose a time that already passed and confirm Cloq refuses it.
- [ ] With the connection configured, check that creation, a label-only edit, a time edit, enable, disable, delete, skip, undo, change, and revert appear on the HA entity. Make several changes within five seconds and verify HA receives the final value. Disable the last alarm and confirm the timestamp clears.
- [ ] In HA **Developer tools → Events**, listen for the Cloq events listed above. Let an alarm start, snooze it and dismiss it. Confirm the snooze event has the re-ring time and the timestamp sensor remains on the next scheduled wake-up. Snooze an alarm again, delete it, and confirm that `cloq_alarm_dismissed` arrives. Run the sample automation with a harmless notification before connecting it to anything else.
- [ ] Set two alarms and listen for `cloq_alarm_cancelled`. Turn off the later alarm and confirm `was_next: false`. Dismiss the earlier alarm from its upcoming notification and confirm `was_next: true`. Delete an upcoming alarm and confirm one event. Use **Skip next** and change an alarm time, and confirm that neither sends this event.
- [ ] Turn on airplane mode, make several changes, and regain connectivity with the screen off. Verify the newest schedule arrives and older schedule values are absent from HA history. Try **Send test** against an unreachable server and check **Last sync** before restoring connectivity.
- [ ] Test local routing at home, then on mobile data or another Wi-Fi with the same subnet and a different name. Verify the local URL is used only on the configured Wi-Fi. Revoke location permission and check that the external HTTPS URL takes over. Read local/remote request logs if both routes resolve to the same device.
- [ ] After setting a test alarm, reboot and leave the phone locked until it rings. Verify the alarm still rings locally, then unlock. Verify sync resumes. Repeat with a pending skip or time change and with the screen locked long enough for One UI to apply background limits.

Cloq debounces schedule updates for five seconds. WorkManager schedules retries with backoff and reads the newest schedule when it runs. Android and One UI may delay background execution. Events wait for connectivity for up to 15 minutes and the queue holds up to 32 events. Home Assistant delivery from a freshly rebooted phone resumes after the first unlock.

## Upstream integration points

Most Cloq code is in `app/src/cloq` and `app/src/testCloq`. Check these upstream files when you resolve conflicts:

- `ClockDatabaseHelper`, `AlarmInstance`: Cloq adds its columns in schema version 33. If upstream uses version 33, move Cloq to a new version and test an upgrade from an installed Cloq.
- `AlarmStateManager`, `AlarmUpdateHandler`, `AlarmService`: hooks for skip, time change, and Home Assistant.
- `AlarmFragment`, `AlarmItemViewHolder`, `AlarmTimeClickHandler`, `alarm_item.xml`: the alarm list and editor.
- `AlarmStateManager.setPreDismissState`, `AlarmUpdateHandler.asyncDeleteAlarm`, `AlarmTimeClickHandler.setAlarmEnabled`: calls to `HaCancellation`. Each call must run before the instances change. If upstream adds another way to delete or turn off an alarm, add a call there. `AlarmUpdateHandler.isInSyncGroup` holds the label-sync rule that the event and the update share.
- `AlarmActivity`, `AlarmDisplayPreviewActivity`: the dismiss-only ringing screen.
- `app/build.gradle`, settings XML, `AboutFragment`: flavor, settings entry, and links.

## Release and privacy

Build a release APK or Play bundle from the exact source commit you intend to distribute. Use your Cloq signing key and the `orbin.cloq` package. Cloq versions add `+cloq.N` to the upstream version, for example `2.42+cloq.1`. The version code is the upstream version code × 100 + N, for example `204101`. Raise `cloqRelease` in `app/build.gradle` for each release on the same upstream version, and reset it to 1 after an upstream version bump. Keep N below 100, so the version code always increases. Tag each release with its version name, because About → What's new opens that tag. For each distributed binary, publish a version-specific source link or source archive alongside it, including the Gradle wrapper and build scripts. Keep the upstream notices and both license files with the source, keep the dated modification notice in About, and include any later modification dates in the release records.

Cloq has no analytics. If Home Assistant sync is enabled, Cloq sends alarm data and registration metadata to the server the user configures. The server URLs, Wi-Fi name, and webhook credential are encrypted using the Android Keystore. Cloq uses location permission only to read the connected Wi-Fi name for optional local routing. It does not collect or send coordinates or Wi-Fi names.

Google Play requires a background-location declaration and review for this behavior. Use the in-app disclosure and make the privacy information available from the listing. Play review and phone verification are separate from building the signed release. [Google Play background location requirements](https://support.google.com/googleplay/android-developer/answer/9799150?hl=en)
