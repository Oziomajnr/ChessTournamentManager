# Verify Android Analytics on Google Play

Use the signed release identified on the delivery issue and a dedicated tester enrolled in the Play internal track. For a fresh tester profile, generate a unique `utm_campaign` value for this run (for example, `ctm-14-` followed by a UUID). In Google's Play Campaign URL Builder, enter package `com.chunkymonkey.chess.tournament`, source `internal-qa`, medium `test`, and that campaign value. Open the link only on the enrolled device and install from Google Play. An existing tester installation with a known Analytics app-instance ID can update from the same internal track. [Google Play campaign links](https://support.google.com/analytics/answer/10917952?hl=en)

Set `ANDROID_SERIAL` to the device shown by `adb devices` if several are connected. Run these commands on that device immediately before and immediately after **each** of the two event runs. Save all four timestamped observations with the release evidence.

```sh
date -u '+%Y-%m-%dT%H:%M:%SZ'
adb shell pm list packages -i com.chunkymonkey.chess.tournament
adb shell dumpsys package com.chunkymonkey.chess.tournament | grep -m 1 versionCode=
```

Confirm that every observation shows installer `com.android.vending` and the version code of the candidate identified on the issue. If the version or installer changes during or between runs, keep both checks pending and repeat both from the start on the intended Play candidate. Both checks use GA4 property `527478838` and Android stream `14165573445`. Record the candidate’s commit, version code and bundle SHA-256 along with each UTC test window. [Firebase project and stream](https://console.firebase.google.com/project/chess-tournament-manager-cea30/settings/integrations/analytics)

The protected build checks the package, Firebase project `chess-tournament-manager-cea30`, and registered Android app ID in the finished bundle before signing. The same bundle check is available when reproducing a configuration problem locally. [Local release checks](../README.md#build)

Define this function once in the tester's shell. It reads the mode back from the device before restarting the app and waits for Android to report a successful launch.

```sh
start_analytics_run() (
    app=com.chunkymonkey.chess.tournament
    expected_mode=$1
    adb shell -T setprop debug.firebase.analytics.app "$expected_mode" || exit 1
    actual_mode=$(adb shell -T getprop debug.firebase.analytics.app) || exit 1
    printf 'Analytics mode = %s\n' "$actual_mode"
    [ "$actual_mode" = "$expected_mode" ] || exit 1
    adb shell -T am force-stop "$app" || exit 1
    launch=$(adb shell -T am start -W -n "$app/.MainActivity") || {
        printf '%s\n' "$launch" >&2
        exit 1
    }
    printf '%s\n' "$launch"
    printf '%s\n' "$launch" | grep -Fxq 'Status: ok'
)
```

For each launch, require a successful exit, the requested mode, `Status: ok`, and the app's home screen. If setup fails, stop before creating any test data. Correct the setup and rerun the command. Keep that Analytics check pending until setup succeeds and its events are verified.

### Identify the tester for normal reporting

Confirm the Play installer and candidate version on the device. Record its UTC time and run `start_analytics_run .none.` for the first normal launch. Open GA4 property `527478838`, select Android stream `14165573445`, and establish which installation you will use for both checks.

- **Fresh tagged install.** In Realtime, apply an exact **First user manual campaign name** comparison for your campaign. Confirm that it shows one tester and a `first_open` from the recorded launch. If the comparison or install is unavailable in Realtime, wait for processed data. In **Explore → User explorer**, use a user segment for the exact campaign and Android stream. Require one installation and match its `first_open` timestamp to the launch. Keep its effective user ID in your tester notes so you can reopen the same timeline. [Campaign dimensions](https://support.google.com/analytics/answer/11242870?hl=en) · [GA4 User explorer](https://support.google.com/analytics/answer/9283607?hl=en)
- **Existing install with a known Analytics app-instance ID.** Open **Tournaments → Create Tournament**, note the UTC time the form opens, then return using **Back**. In User explorer, open that exact effective user ID and match the `screen_view` for `create_tournament` to that action. [GA4 User explorer](https://support.google.com/analytics/answer/9283607?hl=en)

You can run the DebugView check on this device while attribution processes. Start the normal player and tournament actions only after one of these paths identifies the installation. If the campaign remains absent after processing and you have no matching app-instance ID, flag the attribution problem on the issue and keep check 2 pending. If you switch to a fresh profile or a known tester, repeat both checks on that installation.

For **each** event run, record a `screen_view` on either side of the three test actions. At the start, open **Backup & Restore**, note the device UTC time and return using **Back**. After saving the tournament, open it from the list and note the UTC time. These screens emit `screen_view` with screen names `backup` and `tournament_detail`. Their timestamps let you verify that the report includes the tester's activity from both ends of the run, even if neither custom event appears.

## 1. Check the events on the test device

```sh
start_analytics_run com.chunkymonkey.chess.tournament
```

Open **Firebase Analytics → DebugView** and select this device. Before opening **Backup & Restore**, record the UTC start time and the most recent event visible on its timeline (or that the timeline is empty). Use the tester's clock for these observations and action times (`adb shell -T date -u +%Y-%m-%dT%H:%M:%SZ`). After the starting screen view, use **Players → Add Player** twice and note the UTC time of each save. Open **Tournaments → Create Tournament**, give the tournament a name, choose **Swiss**, tick the two players’ checkboxes, and confirm the form shows **2 selected** and **1** round. Note the UTC time when tapping **Create Tournament**. Open the saved tournament from the list, then record the UTC end time.

On that device's timeline, match two new `player_added` events and one new `tournament_created` to the three actions in this UTC window. Convert the displayed timestamps to UTC if needed. Each event must appear after the recorded baseline and have an event timestamp within this run, even if delivery to DebugView takes longer. Open the matching tournament event and verify `format=swiss`, `player_count=2`, and `total_rounds=1`. Record the three event times and the tournament parameters for check 1. [Firebase DebugView](https://firebase.google.com/docs/analytics/debugview)

If the first inspection shows missing events, keep the tester connected and check 1 pending. Ten minutes after the ending screen view, inspect the **same device and original UTC window** once more. Select the archived minutes covering `backup` through `tournament_detail` and recount the timestamped events. If both screen views are present and the final counts differ from two and one (including zero for either or both), record a failed check with the counts and observation time. An observed tournament with incorrect parameters also fails. If the window has fallen outside DebugView's 30-minute history, repeat in a fresh window. If the device or either screen view stays absent, check connectivity, SDK initialization and upload errors in logcat and retry once. Flag an unobservable retry on the issue with the diagnostics and leave check 1 pending. [DebugView timeline](https://firebase.google.com/docs/analytics/debugview)

## 2. Check normal reporting

```sh
start_analytics_run .none.
```

In the linked GA4 property, select the Android stream and choose a reporting path before opening **Backup & Restore**. Repeat the same flow with two fresh players on the identified installation. Record a new UTC window covering both screen views and the times of each player save and the tournament creation.

- **Realtime with a tagged install.** Before taking those actions, apply the exact tester campaign comparison. Wait until the earlier debug actions have left the rolling 30-minute window. Confirm that both event names start at zero for this comparison. Capture the report while all three normal actions are still inside the window. One tester, two `player_added` and one `tournament_created` satisfy check 2. Switch to the processed report if the comparison is unavailable, the baseline is nonzero, or the window closes with any count missing or unexpected. [GA4 Realtime](https://support.google.com/analytics/answer/9271392?hl=en)
- **Processed Events report and tester timeline.** In **Reports → Events**, filter to the Android stream and select the report dates covering the full UTC window. A pass requires a positive count for **both** `player_added` and `tournament_created` in that report. In **Explore → User explorer**, also match two `player_added` events and one `tournament_created` on the identified tester's timeline to the three normal-run action times. Convert the report timezone to UTC when comparing. Keep the check pending while either report is processing. [GA4 User explorer](https://support.google.com/analytics/answer/9283607?hl=en)

For missing normal events, allow 48 hours after the end of the run and reopen both reports. Confirm that the Android stream's Events report shows `screen_view` for the test dates and that the identified tester's timeline shows `backup` and `tournament_detail` at the recorded UTC times. With that evidence, record check 2 as failed if either custom event row is still absent from Events or if the tester's counts inside the window differ from two and one. Record which report was missing which events, including zeros for either or both, and both screen-view timestamps. If the screen evidence is missing, check the stream, report dates, developer-traffic filters, and SDK upload diagnostics. Flag the inconclusive run on the issue and keep it pending until the tester's window can be verified. [GA4 data freshness](https://support.google.com/analytics/answer/11198161?hl=en)

Record each result against the same artifact using the numbered post-upload checks on the issue. Include the report used, observation time, and event names. Production proceeds to owner approval after the two Analytics checks and the installed-device smoke test pass. [Record post-upload evidence](delivery.md#internal-testing-and-production)
