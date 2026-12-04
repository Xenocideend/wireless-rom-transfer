# The PC app

The PC app shares your ES-DE ROM library with your handhelds. It runs on Windows 10 or 11 and sits in the system tray.

## What you need

- ES-DE set up on the PC, with your ROMs in its ROM folder. Scraped game lists and media are optional but the handheld shows them if theyre there.
- The PC and the handheld on the same home network. For away from home, see [Away from home with Tailscale](away-from-home-with-tailscale.md).

## Installing

1. Download `WirelessRomTransfer-Setup-<version>.exe` from the Releases page on GitHub.
2. Run it. Windows asks for admin rights, which the installer only needs to add a firewall rule.
3. The firewall rule lets the app accept connections from your home network and from Tailscale (100.64.0.0/10) only, on private networks. Public wifi networks are left blocked.
4. Tick "Open Wireless ROM Transfer Tool" at the end.

Windows SmartScreen might warn about an unknown publisher, since the installer isnt code signed. Choose "More info" then "Run anyway" if you trust where you got it.

## First-run setup

The first time it opens, a setup walks through four steps.

1. **Where your library is.** It looks for ES-DE and fills in the ROM folder, the ES-DE folder, the media folder and ES-DE's systems files (es_systems.xml) from ES-DE's own settings. Check them, or use Browse to pick them. If you added your own systems in ES-DE's custom_systems folder, that file is picked up too.
2. **Network.** The port (8765 unless you change it), whether the app starts with Windows (hidden in the tray), and whether the server starts by itself when the app opens. It also shows if the firewall rule is there, with a button to add it if not.
3. **Scanning your library.** It reads every system folder, game list and media folder. A big library takes a minute or two (about 30,000 games took me around 70 seconds).
4. **Pair a handheld.** The server starts and shows this PC's addresses. Press "Show a pairing code" and type the address and code into the handheld app. This step is optional, you can pair later.

If ROCKNIX Sync's old Handheld app server was set up on this PC, the first run copies its certificate, paired handhelds and library folders over, so handhelds that were already paired keep working. ROCKNIX Sync's own files arent changed.

## Everyday use

Closing the window doesnt stop anything, the app keeps running in the tray. Right-click the tray icon to open it, show a pairing code, start or stop the server, or quit.

The main window shows:

- whether the server is running, its port and its certificate (the handheld shows the same one when it pairs, so you can check theyre talking to each other and not something else)
- the addresses to type on a handheld
- a pairing code button. Each code lasts five minutes, works once, and stops working after five wrong tries
- the library, with when it was last scanned and a "Scan library again" button. Rescan after adding games so handhelds can see them
- paired handhelds, with when each was last used, and a button to remove one (it then needs pairing again)
- a log of requests from handhelds

While the server runs, the PC wont go to sleep by itself, so a long download doesnt get cut off. The screen can still turn off.

"Settings and setup…" runs the setup again with your current settings filled in, to change folders, the port or starting with Windows.

## Where it keeps its files

Settings, the library scan, the certificate and paired handhelds are in `%APPDATA%\wireless-rom-transfer`. Uninstalling leaves that folder, so a reinstall keeps your pairings. Delete it by hand if you want a clean start (every handheld then needs pairing again).

## Uninstalling

Use "Installed apps" in Windows Settings. The uninstaller stops the app, removes the firewall rule and removes the start-with-Windows entry.
