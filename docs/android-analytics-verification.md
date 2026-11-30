# Verify Android Analytics on Google Play

Use a dedicated tester device and the signed release identified on the delivery issue. Install or update Chess Tournament Manager from the Play internal track. Set `ANDROID_SERIAL` to the device shown by `adb devices` if several are connected.

```sh
adb shell pm list packages -i com.chunkymonkey.chess.tournament
adb shell dumpsys package com.chunkymonkey.chess.tournament | grep -m 1 versionCode=
```

Confirm that the installer is `com.android.vending` and that the version code matches the candidate. Both checks below use GA4 property `527478838` and Android stream `14165573445`. Record the candidate’s commit, version code and bundle SHA-256 along with each UTC test window. [Firebase project and stream](https://console.firebase.google.com/project/chess-tournament-manager-cea30/settings/integrations/analytics)

The protected build checks the package, Firebase project `chess-tournament-manager-cea30`, and registered Android app ID in the finished bundle before signing. The same bundle check is available when reproducing a configuration problem locally. [Local release checks](../README.md#build)

## 1. Check the events on the test device

```sh
adb shell setprop debug.firebase.analytics.app com.chunkymonkey.chess.tournament
adb shell am force-stop com.chunkymonkey.chess.tournament
adb shell am start -n com.chunkymonkey.chess.tournament/.MainActivity
```

Open **Firebase Analytics → DebugView** and select this device. In the app, use **Players → Add Player** twice and save two new test players. Open **Tournaments → Create Tournament**, give the tournament a name, choose **Swiss**, select those two players, and create it with one round.

Look for two `player_added` events and one `tournament_created` in the device’s event stream. Open the tournament event and verify `format=swiss`, `player_count=2`, and `total_rounds=1`. Record the observed event names and parameters for check 1. If the device stays absent, inspect the SDK initialization, collection settings, and upload errors in Android logcat. [Firebase DebugView](https://firebase.google.com/docs/analytics/debugview)

## 2. Check normal reporting

```sh
adb shell setprop debug.firebase.analytics.app .none.
adb shell am force-stop com.chunkymonkey.chess.tournament
adb shell am start -n com.chunkymonkey.chess.tournament/.MainActivity
```

Open the linked GA4 property and select the Android stream. Record a new UTC start time and the current event counts, then repeat the tournament flow with two fresh test players. Verify fresh `player_added` and `tournament_created` counts for the test window in **Reports → Realtime** or in the processed **Events** report. Record the observed increase and the report filters used to distinguish this run from earlier debug activity. Keep the result pending while GA4 processes the data, which can take 24–48 hours for standard reports. If the events remain absent, check developer-traffic filters and the stream in the report. [GA4 Realtime](https://support.google.com/analytics/answer/9271392?hl=en) · [Data freshness](https://support.google.com/analytics/answer/11198161?hl=en)

Record each result against the same artifact using the numbered post-upload checks on the issue. Include the report used, observation time, and event names. Production proceeds to owner approval after the two Analytics checks and the installed-device smoke test pass. [Record post-upload evidence](delivery.md#internal-testing-and-production)
