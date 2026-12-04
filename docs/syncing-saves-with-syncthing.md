# Syncing saves with Syncthing

Wireless ROM Transfer Tool moves games one way, from the PC to the handheld, and never touches saves. To keep your progress in step between the PC and the handheld (play on one, carry on on the other), Syncthing does that nicely. It syncs folders directly between your own devices, with no cloud account.

Syncthing is made by the Syncthing Foundation and its contributors, and the Android app used here, Syncthing-Fork, by its own maintainers. This project isnt affiliated with either. Their docs are at https://docs.syncthing.net.

A word of warning first. Saves are the one thing you cant download again, so before you start, copy your save folders somewhere safe on both devices. And dont play the same game on both devices at the same time, or one save will overwrite the other.

## 1. Install Syncthing on the PC

1. Go to https://syncthing.net/downloads.
2. On Windows, the easiest way is the "Syncthing Windows Setup" installer listed there, which runs Syncthing in the background and starts it with Windows.
3. Open Syncthing's page in your browser at http://127.0.0.1:8384. Thats where you set it up.

## 2. Install Syncthing-Fork on the handheld

The original Syncthing Android app was discontinued in late 2024. Syncthing-Fork is the maintained Android version.

1. Install it from F-Droid: https://f-droid.org/packages/com.github.catfriend1.syncthingfork. If you dont have F-Droid, get it from https://f-droid.org first.
2. Open it and allow the permissions it asks for, including file access and running in the background, so it can sync while the screen is off.

## 3. Connect the two

1. On the handheld, open Syncthing-Fork's menu and find "Show device ID". It shows a long ID and a QR code.
2. On the PC page, click "Add Remote Device" and paste in the handhelds ID (or type it). Give it a name like "Duo".
3. Back on the handheld, a notice asks to accept the PC. Accept it.

At home they find each other over wifi. Away from home they find each other through Syncthing's own relays, or directly if both are on Tailscale (see [Away from home with Tailscale](away-from-home-with-tailscale.md)).

## 4. Share the save folders

Where saves live depends on the emulator. For RetroArch theyre usually here:

| Device | Saves | Save states |
|---|---|---|
| PC | `saves` inside RetroArch's folder (like `C:\RetroArch-Win64\saves`) | `states` in the same place |
| Android | `/storage/emulated/0/RetroArch/saves` | `/storage/emulated/0/RetroArch/states` |

RetroArch's "Directory" settings show the actual folders if youve changed them. Standalone emulators each keep their own, check their settings.

For each folder pair:

1. On the PC page, click "Add Folder". Give it a label like "RetroArch saves" and set the path to the PC folder.
2. On the "Sharing" tab tick the handheld, then save.
3. On the handheld, accept the shared folder when asked, and point it at the matching folder on the handheld.
4. On both sides, open the folder's settings, go to "File Versioning" and pick "Simple File Versioning". If a save ever gets overwritten by mistake, the older copy is kept in a `.stversions` folder.

## Making saves match up

A save only carries across if both devices name it the same, and RetroArch names saves after the game file. Wireless ROM Transfer Tool keeps file names the same as on the PC, apart from accented letters and odd characters, which it changes to their plain versions so nothing breaks on the SD card. If a save doesnt show up on the other device, compare the file names in the two saves folders.

Use the same emulator core for a game on both devices too. Different cores often use different save formats.

Save states are tied to the exact core version, so they might not load if the PC and handheld have different RetroArch versions. In-game saves (the `.srm` files) are much safer to share.
