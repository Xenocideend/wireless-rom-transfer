Wireless ROM Transfer Tool lets my Android handhelds pull games straight off my PC over wifi. The PC side is a little tray app that shares my ES-DE library, and the handheld side is an Android app that browses it and downloads what I pick, with the covers, videos and gamelist entries so ES-DE on the handheld shows them right away.

It works at home on the same wifi, and away from home over Tailscale. Only handhelds paired with a 6 digit code from the PC can see anything, the connection is HTTPS pinned to the PC's own certificate, and the server can only read the library (it never writes or deletes anything on the PC).

On the PC, grab the installer from Releases, or build it (see further down). The installer adds a Windows firewall rule that only lets in private networks and Tailscale addresses, and the first time it opens a setup walks through finding ES-DE, the port, a first scan of the library, and pairing a handheld. After that it sits in the tray, and it can start with Windows.

If ROCKNIX Sync's old Handheld app server was set up on the PC, the first run takes over its certificate, paired handhelds and library folders, so nothing needs pairing again. ROCKNIX Sync's own files arent touched.

To run it from source:

```
pip install -r requirements.txt
python -m wireless_rom_transfer
```

Tests run with `python -m pytest`. To build the installer you need Inno Setup 6 (`winget install JRSoftware.InnoSetup`), then:

```
python packaging/build_windows.py
```

It lands in `build/installer`.

The handheld app is in `android-app` (Android 11 or newer). Build it with `gradlew assembleDebug` and install the APK. Its own setup asks for file access, finds the ES-DE folders on the handheld, and pairs with the PC. It works with a controller everywhere (A, B, X, Y, the shoulders and START all do something, and each screen shows which), and it fits any screen size, from phones to the dual screen Retroid Pocket Duo, with a screen size setting on top of that.

The full guides are in [docs](docs/README.md), including setting up [Tailscale](docs/away-from-home-with-tailscale.md) so it works away from home, and [Syncthing](docs/syncing-saves-with-syncthing.md) to keep your saves in step between the PC and the handheld.

Ive used it with my Retroid Pocket Duo. I built it with Claude Code.

It stands on a lot of other peoples work, so see [CREDITS](CREDITS.md). Im not affiliated with ES-DE, ROCKNIX, Tailscale, Syncthing, Retroid or any of the other projects or teams mentioned here. It's free software under the [GPL-3.0](LICENSE).
