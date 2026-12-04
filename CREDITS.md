# Credits

Wireless ROM Transfer Tool is a small personal project, and it only works because of a lot of other peoples work. Huge thanks to everyone below.

**Not affiliated.** This project is not affiliated with, endorsed by, sponsored by or connected to any of the projects, teams, companies or developers named on this page. Their names and trademarks belong to their owners and are only used to say what this tool works with. If something here is wrong or you want it changed, open an issue and Ill fix it.

## Projects this tool works with

**ES-DE (EmulationStation Desktop Edition)** by Leon Styhre and the ES-DE contributors. The tool reads ES-DE's systems files, game lists and downloaded media on the PC, and writes them in ES-DE's own layout on the handheld. https://es-de.org

**ROCKNIX** and its contributors. The media layout code came over from ROCKNIX Sync, which follows how ROCKNIX's EmulationStation keeps images and videos. https://rocknix.org

**Tailscale** by Tailscale Inc. Not bundled. The guide [Away from home with Tailscale](docs/away-from-home-with-tailscale.md) shows how to use it so the handheld can reach the PC from anywhere. https://tailscale.com

**Syncthing** by the Syncthing Foundation and contributors, and **Syncthing-Fork** for Android, started by Catfriend1 and kept going by its current maintainers. Not bundled. The guide [Syncing saves with Syncthing](docs/syncing-saves-with-syncthing.md) shows how to keep saves in step between the PC and the handheld. https://syncthing.net and https://f-droid.org/packages/com.github.catfriend1.syncthingfork

**No-Intro** naming. Regions like "(USA, Europe)" are read from No-Intro style file names. https://no-intro.org

**Retroid**, makers of the Retroid Pocket handhelds Ive tested on. https://www.goretroid.com

## Bundled with the PC app

The Windows installer includes these, each under its own licence:

| Component | By | Licence |
|---|---|---|
| Python | Python Software Foundation | PSF License |
| Qt and PySide6 (Qt for Python) | The Qt Company and Qt contributors | LGPL-3.0 |
| cryptography | The Python Cryptographic Authority | Apache-2.0 or BSD-3-Clause |
| OpenSSL (inside Python and cryptography) | The OpenSSL Project | Apache-2.0 |
| cffi and pycparser | The cffi and pycparser authors | MIT-0 and BSD-3-Clause |
| Unidecode | Tomaz Solc, from Sean M. Burke's Text::Unidecode | GPL-2.0-or-later |
| Microsoft Visual C++ runtime | Microsoft | Visual C++ Redistributable licence |

Qt and PySide6 are used as separate libraries under the LGPL-3.0. They sit as their own files in the install folder, so they can be swapped for your own builds. Their source is at https://code.qt.io and https://code.qt.io/cgit/pyside/pyside-setup.git.

## Used to build it

**PyInstaller** (GPL-2.0-or-later with its bootloader exception) packs the PC app. https://pyinstaller.org

**Inno Setup** by Jordan Russell and Martijn Laan (Inno Setup License) makes the Windows installer. https://jrsoftware.org/isinfo.php

**Android SDK, Gradle and the Android Gradle Plugin** (Apache-2.0) build the handheld app. The handheld app has no third-party libraries in it. https://developer.android.com

**Claude Code** by Anthropic. I built this with its help.

## This project's licence

Wireless ROM Transfer Tool is free software under the GNU General Public License v3.0, see [LICENSE](LICENSE). It comes with no warranty.
