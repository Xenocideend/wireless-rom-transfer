# Building from source

## PC app

You need Python 3.12 on Windows.

```
pip install -r requirements.txt
python -m wireless_rom_transfer
```

Add `--tray` to start it hidden in the tray. Tests run with `python -m pytest`.

To build the installer you also need Inno Setup 6:

```
winget install JRSoftware.InnoSetup
python packaging/build_windows.py
```

That makes the app icon, packs the app with PyInstaller into `build/dist`, and builds the installer into `build/installer`. The version comes from `wireless_rom_transfer/__init__.py`.

## Handheld app

You need JDK 17 or newer and the Android SDK (Android Studio brings both). Put your SDK path in `android-app/local.properties` as `sdk.dir=...` if Android Studio hasnt.

```
cd android-app
gradlew assembleDebug
gradlew testDebugUnitTest
```

The APK lands in `android-app/app/build/outputs/apk/debug`. Install it with `adb install -r app-debug.apk` or copy it to the handheld.

## How its laid out

- `wireless_rom_transfer/`: the PC app. `library_server.py` is the HTTPS server, `library_scanner.py` reads the library, and `ui/` is the window, setup and tray.
- `android-app/`: the handheld app, plain Java with no libraries.
- `packaging/`: the build script, the installer script and the icon.
- `docs/`: these guides.

Pull requests are welcome. By sending one you agree to it being shared under the GPL-3.0 like the rest of the project.
