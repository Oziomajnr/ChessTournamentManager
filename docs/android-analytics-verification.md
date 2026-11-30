# Verify Android Analytics on Google Play

Use the signed release identified on the delivery issue and a dedicated tester enrolled in the Play internal track. For a fresh tester profile, generate a unique `utm_campaign` value for this run (for example, `ctm-14-` followed by a UUID). In Google's Play Campaign URL Builder, enter package `com.chunkymonkey.chess.tournament`, source `internal-qa`, medium `test`, and that campaign value. Open the link only on the enrolled device and install from Google Play. An existing tester installation with a known Analytics app-instance ID can update from the same internal track. [Google Play campaign links](https://support.google.com/analytics/answer/10917952?hl=en)

If several devices are connected, run `adb devices -l` and `export ANDROID_SERIAL='<tester-serial>'` in the shell used for every command below. Replace `<tester-serial>` with the enrolled device's serial and confirm it with `adb get-serialno`. Run these commands on that device immediately before and immediately after **each** of the two event runs. Save all four timestamped observations with the release evidence.

```sh
date -u '+%Y-%m-%dT%H:%M:%SZ'
adb shell pm list packages -i com.chunkymonkey.chess.tournament
adb shell dumpsys package com.chunkymonkey.chess.tournament | grep -m 1 versionCode=
```

Confirm that every observation shows installer `com.android.vending` and the version code of the candidate identified on the issue. If the version or installer changes during or between runs, keep both checks pending and repeat both from the start on the intended Play candidate. Both checks use GA4 property `527478838` and Android stream `14165573445`. Record the candidate’s commit, version code and bundle SHA-256 along with each UTC test window. [Firebase project and stream](https://console.firebase.google.com/project/chess-tournament-manager-cea30/settings/integrations/analytics)

The protected build checks the package, Firebase project `chess-tournament-manager-cea30`, and registered Android app ID in the finished bundle before signing. For issue #14, `git merge-base main delivery/task-14` returned `5317f2cff09b9288a49bfd5ca67e64b1dba23cef`, the merge of PR #15. The protected workflow verified the packaged IDs and signed that revision. The verifier and its regression tests are in the merge base. [PR #15](https://github.com/Oziomajnr/ChessTournamentManager/pull/15) · [Protected build and signing](https://github.com/Oziomajnr/ChessTournamentManager/actions/runs/46349367874) · [Verifier tests](../delivery/tests/test_android_analytics.py)

The verifier checked two finished bundles with the pinned bundletool. Original Play build 5 had SHA-256 `67be8d04319af50d46264fc40a1a3a86588069da3b1fda79332fff42da816af7` and contained `chess-tournament-placeholder`. The verifier exited 1 on its project-ID check. The rebuilt local bundle had SHA-256 `186cc16d42bd188b9bc99993a4d4c6afdeed6642c775a0f46c0349704a49ddb2` and contained the registered project and app ID `1:17775979634:android:bb7cb64fa5abd271afa6eb`. The verifier exited 0. For the Play tests below, use the signed internal candidate's digest from the issue. [Reproduce the bundle check](../README.md#build)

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

Confirm the Play installer and candidate version on the device. On a fresh profile, reserve the first launch for the Analytics tester. Record the device UTC time, then run `start_analytics_run .none.`. Use the managed smoke worker when the release controller requests it after the post-upload checks. If someone already opened the app on that profile, use the existing-install path below or start on another fresh tester profile. Open GA4 property `527478838`, select Android stream `14165573445`, and identify the installation for both checks. [Release check order](../delivery/policy.py)

- **Fresh tagged install.** In Realtime, apply an exact **First user manual campaign name** comparison for your campaign. Confirm that it shows one tester and a `first_open` from the recorded launch. If the comparison or install is unavailable in Realtime, wait for processed data. In **Explore → User explorer**, use a user segment for the exact campaign and Android stream. Require one installation and match its `first_open` timestamp to the launch. Keep its effective user ID in your tester notes so you can reopen the same timeline. [Campaign dimensions](https://support.google.com/analytics/answer/11242870?hl=en) · [GA4 User explorer](https://support.google.com/analytics/answer/9283607?hl=en)
- **Existing install with a known Analytics app-instance ID.** Open **Tournaments → Create Tournament**, note the UTC time the form opens, then return using **Back**. In User explorer, open that exact effective user ID and match the `screen_view` for `create_tournament` to that action. [GA4 User explorer](https://support.google.com/analytics/answer/9283607?hl=en)

You can run the DebugView check on this device while attribution processes. Start the normal player and tournament actions only after one of these paths identifies the installation. If the campaign remains absent after processing and you have no matching app-instance ID, flag the attribution problem on the issue and keep check 2 pending. If you switch to a fresh profile or a known tester, repeat both checks on that installation.

For **each** event run, record a `screen_view` on either side of the three test actions. At the start, open **Backup & Restore**, note the device UTC time and return using **Back**. After saving the tournament, open it from the list and note the UTC time. These screens emit `screen_view` with screen names `backup` and `tournament_detail`. Their timestamps let you verify that the report includes the tester's activity from both ends of the run, even if neither custom event appears.

## 1. Check the events on the test device

```sh
start_analytics_run com.chunkymonkey.chess.tournament
```

Open **Firebase Analytics → DebugView** and select this device. Before opening **Backup & Restore**, record the UTC start time and the most recent event visible on its timeline (or that the timeline is empty). Use the tester's clock for these observations and action times (`adb shell -T date -u +%Y-%m-%dT%H:%M:%SZ`). After the starting screen view, use **Players → Add Player** twice and note the UTC time of each save. Open **Tournaments → Create Tournament**, give the tournament a name, choose **Swiss**, tick the two players’ checkboxes, and confirm the form shows **2 selected** and **1** round. Note the UTC time when tapping **Create Tournament**. Open the saved tournament from the list, then record the UTC end time.

Before passing check 1, identify the tester's DebugView timeline by matching **both** `screen_view` events. Match `backup` to the opening action time and `tournament_detail` to the closing action time. Keep check 1 pending if either match is missing. Between those two screen views on the same timeline, match two new `player_added` events and one new `tournament_created` to the three recorded actions. Convert displayed timestamps to UTC if needed. Open the matched tournament event and verify `format=swiss`, `player_count=2`, and `total_rounds=1`. Record all five event times and the tournament parameters. [Firebase DebugView](https://firebase.google.com/docs/analytics/debugview) · [Example from a locally installed release](https://github.com/Oziomajnr/ChessTournamentManager/issues/14#issuecomment-7270267536)

If the first inspection shows missing events, keep the tester connected and check 1 pending. Ten minutes after the ending screen view, inspect the **same device and original UTC window** again. Select the archived minutes from `backup` through `tournament_detail` and record the counts, including zero for either or both. A short count at this checkpoint can reflect delayed upload, even if both screens arrived. Check SDK initialization, connectivity and upload diagnostics, then retry once in a fresh window if evidence is missing or has aged out of DebugView's 30-minute history. Flag unresolved delivery on the issue as **DebugView evidence pending**, with the counts, times and diagnostics. [DebugView timeline](https://firebase.google.com/docs/analytics/debugview)

Record check 1 as **failed** when matched evidence shows a defect. Examples include an observed tournament with incorrect parameters, timestamped duplicates for a single confirmed save, or an SDK diagnostic explicitly rejecting the named event at the time of the tester action. If the only evidence is a timeout or a missing event, keep the check pending for investigation.

## 2. Check normal reporting

```sh
start_analytics_run .none.
```

In the linked GA4 property, select the Android stream and choose a reporting path before opening **Backup & Restore**. Repeat the same flow with two fresh players on the identified installation. Record a new UTC window covering both screen views and the times of each player save and the tournament creation.

- **Realtime with a tagged install.** Before the run, apply the exact tester campaign comparison. Once earlier debug actions have left the rolling 30-minute window, confirm a zero baseline for both event names. During the run, look for one tester, two `player_added` and one `tournament_created`. To pass in Realtime, also match all three individual event timestamps to this run's action times on the tester's event timeline, between `backup` and `tournament_detail` at their recorded times. A user snapshot is usable only if those two screens and times identify this tester. If Realtime shows only aggregate counts, the timestamps or comparison are unavailable, the baseline is nonzero, or the window expires, keep check 2 pending and use the processed path. [GA4 Realtime](https://support.google.com/analytics/answer/9271392?hl=en)
- **Processed Events report and tester timeline.** In **Reports → Events**, filter to the Android stream and select the report dates covering the full UTC window. A pass requires a positive count for **both** `player_added` and `tournament_created` in that report. In **Explore → User explorer**, also match two `player_added` events and one `tournament_created` on the identified tester's timeline to the three normal-run action times between the recorded opening and closing screen views. Convert the report timezone to UTC when comparing. Keep the check pending while either report is processing. [GA4 User explorer](https://support.google.com/analytics/answer/9283607?hl=en)

If either reporting surface is missing events, recheck both 48 hours after the run. Record each report's counts, including zeros, the two screen-view timestamps, date range, stream, and filters. The screen views establish tester activity. Events and User explorer can finish processing at different times. If either report is still processing, the results disagree, data is withheld, or completeness is unknown, record **reporting timeout — pending** on the issue and flag it for the maintainer. A later result meeting both criteria can pass. [GA4 data freshness](https://support.google.com/analytics/answer/11198161?hl=en)

Record **failed** for one or both missing events only with corroborating evidence. For example, Android SDK diagnostics can explicitly report dropping the named event at the recorded action time. For a reporting failure, record confirmation that processing for the affected reports and test interval has finished (such as confirmation of a completed GA4 reprocessing incident), then recheck the correct stream and the identified tester's window. State which event or report failed and attach the confirmation. An elapsed deadline or the presence of the two screen views alone leaves the result pending.

Record each result against the same artifact using the numbered post-upload checks on the issue. Include the report used, observation time, and event names. Production proceeds to owner approval after the two Analytics checks and the installed-device smoke test pass. [Record post-upload evidence](delivery.md#internal-testing-and-production)
