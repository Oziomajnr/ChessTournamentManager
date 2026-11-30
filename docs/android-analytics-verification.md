# Verify Android Analytics on Google Play

Use the signed release identified on the delivery issue and a dedicated tester enrolled in the Play internal track. To identify this installation in normal GA4 reports, use a fresh tester profile. Generate a unique `utm_campaign` value for this run (for example, `ctm-14-` followed by a UUID). In Google's Play Campaign URL Builder, enter package `com.chunkymonkey.chess.tournament`, source `internal-qa`, medium `test`, and that campaign value. Keep the link on this tester. With Analytics debug mode off, open the link on the enrolled device, install from Google Play, and launch the app once so Analytics can collect the install referrer. An existing tester installation also works if its Analytics app-instance ID is already known and can be matched in User explorer. [Google Play campaign links](https://support.google.com/analytics/answer/10917952?hl=en) · [GA4 User explorer](https://support.google.com/analytics/answer/9283607?hl=en)

Set `ANDROID_SERIAL` to the device shown by `adb devices` if several are connected. Run these commands on that device immediately before and immediately after **each** of the two event runs. Save all four timestamped observations with the release evidence.

```sh
date -u '+%Y-%m-%dT%H:%M:%SZ'
adb shell pm list packages -i com.chunkymonkey.chess.tournament
adb shell dumpsys package com.chunkymonkey.chess.tournament | grep -m 1 versionCode=
```

Confirm that every observation shows installer `com.android.vending` and the version code of the candidate identified on the issue. If the version or installer changes during or between runs, keep both checks pending and repeat both from the start on the intended Play candidate. Both checks use GA4 property `527478838` and Android stream `14165573445`. Record the candidate’s commit, version code and bundle SHA-256 along with each UTC test window. [Firebase project and stream](https://console.firebase.google.com/project/chess-tournament-manager-cea30/settings/integrations/analytics)

The protected build checks the package, Firebase project `chess-tournament-manager-cea30`, and registered Android app ID in the finished bundle before signing. The same bundle check is available when reproducing a configuration problem locally. [Local release checks](../README.md#build)

## 1. Check the events on the test device

```sh
adb shell setprop debug.firebase.analytics.app com.chunkymonkey.chess.tournament
adb shell am force-stop com.chunkymonkey.chess.tournament
adb shell am start -n com.chunkymonkey.chess.tournament/.MainActivity
```

Open **Firebase Analytics → DebugView** and select this device. In the app, use **Players → Add Player** twice and save two new test players. Open **Tournaments → Create Tournament**, give the tournament a name, choose **Swiss**, tick the two players’ checkboxes, and confirm the form shows **2 selected** and **1** round. Tap **Create Tournament** at the bottom. Confirm the tournament appears in the list.

Look for two `player_added` events and one `tournament_created` in the device’s event stream. Open the tournament event and verify `format=swiss`, `player_count=2`, and `total_rounds=1`. Record the observed event names and parameters for check 1. If the device stays absent, inspect the SDK initialization, collection settings, and upload errors in Android logcat. [Firebase DebugView](https://firebase.google.com/docs/analytics/debugview)

## 2. Check normal reporting

```sh
adb shell setprop debug.firebase.analytics.app .none.
adb shell am force-stop com.chunkymonkey.chess.tournament
adb shell am start -n com.chunkymonkey.chess.tournament/.MainActivity
```

In the linked GA4 property, select the Android stream. Record a new UTC start time and the baseline, then repeat the tournament flow with two fresh test players. Check **Reports → Realtime** or the processed **Events** report. Apply an exact comparison for **First user manual campaign name** using the unique tester campaign. If Realtime does not offer this dimension, use the processed report. Verify that the comparison includes one tester and that its counts increase by two `player_added` and one `tournament_created` during the normal run. For an existing installation with a known app-instance ID, corroborate the report in **Explore → User explorer** by opening that exact effective user ID and matching both player events and the tournament to the recorded action times. [Campaign dimensions](https://support.google.com/analytics/answer/11242870?hl=en) · [GA4 Realtime](https://support.google.com/analytics/answer/9271392?hl=en)

Record the test window, comparison or tester timeline used, and observed counts. Keep check 2 pending if the report only shows stream-wide totals, the campaign is missing, or the evidence cannot identify the tester. Standard reports can take 24–48 hours to process. If the attributed events remain absent after processing, check developer-traffic filters and the stream in the report. [Data freshness](https://support.google.com/analytics/answer/11198161?hl=en)

Record each result against the same artifact using the numbered post-upload checks on the issue. Include the report used, observation time, and event names. Production proceeds to owner approval after the two Analytics checks and the installed-device smoke test pass. [Record post-upload evidence](delivery.md#internal-testing-and-production)
