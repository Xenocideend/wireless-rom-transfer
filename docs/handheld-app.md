# The handheld app

The handheld app browses the library on your PC and downloads games into ES-DE's folders on the handheld, with their covers, videos and game list entries. It needs Android 11 or newer and ES-DE set up on the handheld.

## Installing

1. Download `wireless-rom-transfer.apk` from the Releases page on GitHub, onto the handheld.
2. Open it and allow installing from that source when Android asks.

If you used the older ROCKNIX Sync handheld app, this one installs next to it. Once the new one works, uninstall the old one.

## First-run setup

1. **Allow access to files.** ES-DE's folders are shared storage, so Android only lets the app write there with "All files access". Press the button, turn it on, and come back. The app only ever writes in the ROM, game list and media folders, and never touches saves.
2. **Where games go.** It finds ES-DE's ROMs folder (usually on the SD card) and ES-DE's own folder. Check them and press Next.
3. **Pair with your PC.** On the PC app press "Show a pairing code". Type the address it shows (like `192.168.1.20:8765`) and the 6 digit code. The app then shows the PC's certificate, which should match what the PC app shows.

Setup only comes back if something it needs goes missing. Settings has "Run setup again" if you want it.

## Browsing and downloading

The left side lists the PC's systems, the middle shows that system's games as covers or a list, and the details (cover, video, description, score) show on the right, or on the second screen on a dual screen handheld like the Retroid Pocket Duo.

Each game shows whether its on the handheld already, partly there, or not there. Tick the games you want and press Download, or use "Whole system" to get everything thats missing from a system. Downloads keep going in the background with a notification, survive the app closing, and pick up where they left off if the connection drops.

Other things you can do:

- search, sort (by name, best score, oldest, biggest, or newest on the PC), show only whats missing, starred or new, and filter by genre, players, years or region
- star games to come back to later
- remove a game from the handheld (its ROM, media and game list entry, not its saves)
- see and reorder the download list, pause it, or take things off it

## Controller buttons

Everything works with a controller, and each screen shows its buttons along the bottom.

In the library:

| Button | Does |
|---|---|
| D-pad | move |
| A | tick the game, or press the button youre on |
| X | tick |
| Y | download the ticked games |
| L1 / R1 | previous / next system |
| L2 | switch between covers and a list |
| R2 | star or unstar |
| SELECT | more options for the game |
| START | the download list |
| B | back to the systems list, then out |

In the download list, A chooses, X moves a game up, Y takes it off the list, START pauses or carries on, and B goes back. In dialogs, A chooses and B closes.

## Screen size

The app fits whatever screen its on. Wide screens show systems, games and details side by side, narrower ones drop the details panel (SELECT then "Details" shows them), and phones held upright show one list at a time. Settings has a Screen size choice (Small, Normal, Large, Extra large) that makes text, covers and buttons bigger or smaller.

## Away from home

The app works anywhere the handheld can reach the PC. With Tailscale on both (see [Away from home with Tailscale](away-from-home-with-tailscale.md)) theres nothing to set: the app learns the PC's home and Tailscale addresses, tries home first, and switches to Tailscale by itself when home doesnt answer. The top of the library says which one its using.
