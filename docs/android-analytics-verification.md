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

### Identify the tester in GA4 before creating players

Confirm the Play installer and candidate version on the device. Record its UTC time and run `start_analytics_run .none.` for the first normal launch. Open GA4 property `527478838`, select Android stream `14165573445`, and establish which installation you will use for both checks.

- **Fresh tagged install.** In Realtime, apply an exact **First user manual campaign name** comparison for your campaign. Confirm that it shows one tester and a `first_open` from the recorded launch. If the comparison or install is unavailable in Realtime, wait for processed data. In **Explore → User explorer**, use a user segment for the exact campaign and Android stream. Require one installation and match its `first_open` timestamp to the launch. Keep its effective user ID in your tester notes so you can reopen the same timeline. [Campaign dimensions](https://support.google.com/analytics/answer/11242870?hl=en) · [GA4 User explorer](https://support.google.com/analytics/answer/9283607?hl=en)
- **Existing install with a known Analytics app-instance ID.** Open **Tournaments → Create Tournament**, note the UTC time the form opens, then return using **Back**. In User explorer, open that exact effective user ID and match the `screen_view` for `create_tournament` to that action. [GA4 User explorer](https://support.google.com/analytics/answer/9283607?hl=en)

Start the player and tournament tests only after one of these paths identifies the installation. If the campaign remains absent after processing and you have no matching app-instance ID, keep the checks pending. Retry setup with a new campaign on a fresh tester profile, or use an enrolled installation with a known ID. Run both checks on the installation you verified.

## 1. Check the events on the test device

```sh
start_analytics_run com.chunkymonkey.chess.tournament
```

Open **Firebase Analytics → DebugView** and select this device. Before adding players, record the UTC start time and the most recent event visible on its timeline (or that the timeline is empty). Use the tester's clock for these observations and action times (`adb shell -T date -u +%Y-%m-%dT%H:%M:%SZ`). In the app, use **Players → Add Player** twice and note the UTC time of each save. Open **Tournaments → Create Tournament**, give the tournament a name, choose **Swiss**, tick the two players’ checkboxes, and confirm the form shows **2 selected** and **1** round. Note the UTC time when tapping **Create Tournament**. Confirm that the tournament appears in the list and record the UTC end time.

On that device's timeline, match two new `player_added` events and one new `tournament_created` to the three actions in this UTC window. Convert the displayed timestamps to UTC if needed. Each event must appear after the recorded baseline and have an event timestamp within this run, even if delivery to DebugView takes longer. Open the matching tournament event and verify `format=swiss`, `player_count=2`, and `total_rounds=1`. Record the three event times and the tournament parameters for check 1. If only an earlier attempt is visible, keep check 1 pending. If the device or fresh events stay absent, inspect SDK initialization, collection settings, and upload errors in Android logcat. [Firebase DebugView](https://firebase.google.com/docs/analytics/debugview)

## 2. Check normal reporting

```sh
start_analytics_run .none.
```

In the linked GA4 property, select the Android stream and choose one of the reporting paths below before repeating the tournament flow with two fresh players. Record the UTC time of each player save and the tournament creation.

- **Realtime with a tagged install.** Before taking those actions, apply an exact **First user manual campaign name** comparison for the unique tester campaign. Wait until the earlier debug actions have left the rolling 30-minute window. Confirm that both event names start at zero for the comparison. After the normal run, capture the report while all three actions are still inside that window. It must show one tester, two `player_added` and one `tournament_created`. Use the processed path if the comparison is unavailable, the baseline is nonzero, or the window expires. [Campaign dimensions](https://support.google.com/analytics/answer/11242870?hl=en) · [GA4 Realtime](https://support.google.com/analytics/answer/9271392?hl=en)
- **Processed Events report and tester timeline.** Confirm both event names in **Reports → Events** for the Android stream. In **Explore → User explorer**, isolate the installation using a user segment matching the unique campaign, or open the exact known app-instance ID as the effective user ID. For the campaign route, require the segment to identify one installation. On that installation's timeline, match two `player_added` events and one `tournament_created` to the three normal-run action times within the recorded UTC window. Convert the report timezone to UTC when comparing. A known app-instance ID and its matching events suffice for this path even when the installation has no campaign. [GA4 User explorer](https://support.google.com/analytics/answer/9283607?hl=en)

Record the test window, the comparison or tester timeline used, and the observed counts. Keep check 2 pending while the selected path cannot identify this tester and its events. Standard reports can take 24–48 hours to process. If the attributed events remain absent after processing, check developer-traffic filters and the stream in the report. [Data freshness](https://support.google.com/analytics/answer/11198161?hl=en)

Record each result against the same artifact using the numbered post-upload checks on the issue. Include the report used, observation time, and event names. Record a failed check when the verified tester's evidence shows a missing event or incorrect parameters after reporting has finished. Production proceeds to owner approval after the two Analytics checks and the installed-device smoke test pass. [Record post-upload evidence](delivery.md#internal-testing-and-production)
