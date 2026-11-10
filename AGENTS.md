# NiceTide — agent operating rules

## Verification protocol (non-negotiable)

Never assume an adb/device action worked. Every input command must be followed by
evidence that the intended state was reached **before** the next action.

- After `input tap` / `input swipe` / `input keyevent`: verify with
  `dumpsys window | grep mCurrentFocus` and/or `uiautomator dump` text.
  Coordinates only mean something relative to a verified foreground surface.
- Before tapping known coordinates: dump UI first, confirm expected text is on
  screen (e.g. Today shows "Puerto Penasco", "Updated", tide numbers).
- "Did it work?" is answered with captured evidence — logcat lines, UI text,
  file timestamps, or pixel diffs — never by assuming the command succeeded.
- If a command produces no output, that is a result to investigate, not silence
  to move past.

## Device access (Raab's phone)

- ADB: `192.168.0.39:34213`, platform-tools at
  `C:\Users\Raab\AppData\Local\Android\Sdk\platform-tools\adb.exe`
- Package: `com.nicetide.tides` (debug build; this PC's debug key owns the
  signature — `adb install -r` updates cleanly)
- **Wake/unlock procedure** (phone has no PIN):
  `input keyevent KEYCODE_WAKEUP` then
  `input swipe 720 2600 720 700 300` (swipe UP dismisses the keyguard).
  After wake, `mCurrentFocus` may report `NotificationShade` — that is the
  lockscreen, not a pulled-down shade. Always verify `mCurrentFocus` shows
  `com.nicetide.tides` before sending taps.
- Screen is 1440x3120. Today header icons (left→right): Refresh ≈(120,230),
  Share ≈(1136,230) (opens a chooser — avoid), Settings ≈(1320,230).
- I cannot view screenshots directly. Verify visuals via `uiautomator dump`
  text and screencap + Python pixel-diff (two captures ~5s apart; changing
  pixels in the chart region proves animation is running).

## Build / test

- `./gradlew testDebugUnitTest` and `./gradlew assembleDebug` (Git Bash:
  `cmd //c gradlew.bat ...` if needed)
- Install: `adb -s 192.168.0.39:34213 install -r app/build/outputs/apk/debug/app-debug.apk`
