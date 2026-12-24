# Stock Shout

## 1. Get your token
Upstox developer apps page > Analytics tab > generate an Analytics Token.
It is read-only and valid for one year. Never share it or put it in the code.

## 2. Build
Android Studio: open this folder, let it sync, press Run with your phone connected.
Or GitHub: upload these files (including .github) to a private repo,
open Actions > Build APK, then download the artifact and install the APK.

## 3. Use
Paste the token, enter DIXON and 12500, tap Add alert.
Tap Test voice and raise the alarm volume.
In Android settings set this app's battery use to Unrestricted.

## Limits
- Checks the price about every 3 seconds, so a very brief spike can be missed.
- Weekdays only; exchange holidays are not detected.
- After a phone restart, open the app and tap Start watching.
- Do not rely on it as your only stop-loss.
