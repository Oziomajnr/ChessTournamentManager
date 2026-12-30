# Tournament App Links

The Android app handles HTTPS tournament links on `chess-tournament-manager-cea30.web.app`. The publisher generates eight case-sensitive alphanumeric characters. Changing the Firebase project requires updating the manifest host, TournamentLinks and the website association together.

## Hosting handoff for [#21](https://github.com/Oziomajnr/ChessTournamentManager/issues/21)

[assetlinks.json](assetlinks.json) contains the public SHA-256 from Play Console’s Digital Asset Links JSON for Chess Tournament Manager. Check it again after any signing key rotation. Keep upload and debug certificates out of production.

An authorized Hosting change is still required. Keep the deployed viewer configuration, privacy routes and existing statements for other apps. The repository's web viewer has Firebase placeholders. Do not publish those placeholders.

1. Copy the statement to `web/public/assetlinks.json`. Merge any existing associations before replacing automatic generation.
2. In `web/firebase.json`, set `hosting.appAssociation` to `"NONE"` for manual association. Add this exact rewrite before the existing rewrites. Serving the file from a visible directory allows the `**/.*` exclusion to stay in effect.

```json
{ "source": "/.well-known/assetlinks.json", "destination": "/assetlinks.json" }
```

3. Confirm the served endpoint returns HTTP 200 with JSON content type, the Play statement and no redirects on a Hosting preview, then repeat on the live host after owner deployment. Confirm the normal tournament page still works without the app.
4. Install the candidate through Play internal testing. On Android 12 or later, request verification, wait for the verifier and check the host has state `verified`. Test an actual published code in place of `CODE`.

```sh
adb shell pm verify-app-links --re-verify com.chunkymonkey.chess.tournament
adb shell pm get-app-links com.chunkymonkey.chess.tournament
adb shell am start -W -a android.intent.action.VIEW -c android.intent.category.BROWSABLE -d "https://chess-tournament-manager-cea30.web.app/t/$CODE"
```

Try a cold launch and another link while the first event is open. Back should return to Following. Both privacy URLs should stay in the browser. An explicit component launch can check the app's routing logic but cannot demonstrate domain verification.

[Android website association requirements](https://developer.android.com/training/app-links/configure-assetlinks) · [Firebase Hosting configuration](https://firebase.google.com/docs/hosting/full-config)
