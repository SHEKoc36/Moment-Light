# Moment Light

[中文](README.md) · [Android releases](https://github.com/SHEKoc36/Moment-Light/releases) · [Report an issue](https://github.com/SHEKoc36/Moment-Light/issues)

Capture an idea on Android and choose when to see it again. Action notes can move from pending to in progress to done. Saved thoughts can resurface without needing a completion status. The interface is in Chinese. Android 8.0 or newer is required.

## Install and use

Download the APK attached to a release. Launch **灵感胶囊 · 开源版**. Use the app directly or add its Quick Settings tile. An optional overlay opens a small capture window over other apps.

Notes stay in local SQLite storage. This package requests no Internet permission. The feedback link opens your browser. Notifications, calendar access and the overlay are optional. Boot events restore reminders. Automatic backup is disabled. Save important notes before uninstalling or clearing storage.

The package ID is `io.github.shekoc36.momentlight`. Different package IDs have independent storage. Optional task and desktop integration settings appear only with a matching, same-signed companion named `io.github.shekoc36.infiniteprogress`. This release works independently and includes no companion app.

## Build on Windows

Use PowerShell 7, JDK 21, Python 3, Android SDK Platform 35 and Build Tools 35.0.0. Set `JAVA_HOME` and `ANDROID_HOME`. No external project directory is needed.

```powershell
./tests/run-policy-tests.ps1
python -X utf8 tests/verify-migration.py
./build.ps1
./tests/build-standalone-tests.ps1
```

The debug APK is written to `build/Moment-Light-Debug.apk`. The separate test APK runs against isolated fixtures. See the [CI workflow](.github/workflows/android.yml).

For your own signed builds, set `MOMENT_KEYSTORE` and `MOMENT_STORE_PASS` for a single-entry keystore with matching key and store passwords. Run `./build.ps1 -Configuration Release`. Keep signing material outside version control.

[MIT License](LICENSE).
