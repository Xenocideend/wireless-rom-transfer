# Troubleshooting

## The handheld says it cant reach the PC

- Check the PC app says the server is running. If its off, press "Start server".
- Check the address. It has to be one the PC app lists, with the port, like `192.168.1.20:8765`. An address that changed since pairing (some routers hand out new ones) needs "Pair with a PC again" on the handheld. Setting a fixed address for the PC in your router stops that happening.
- Check the firewall. Run the PC app's setup again ("Settings and setup…"). The Network step says whether the rule is there and can add it. Windows has to treat your home network as Private, not Public (Windows Settings, Network and internet, your connection, Network profile type).
- Check the handheld is on the same wifi, or that Tailscale is connected on both (see [Away from home with Tailscale](away-from-home-with-tailscale.md)).
- Some routers keep wifi devices apart ("AP isolation" or "client isolation", often on guest networks). The handheld cant reach the PC through those.

## "Port 8765 is already in use"

Something else is using that port. Usually its the older ROCKNIX Sync with its Handheld app server still running, so close it (or stop the server in its Handheld app tab, on versions that still have one). Or pick another port in the setup's Network step and pair the handheld again with the new port.

## "The PC no longer knows this handheld"

The handheld was removed from the PC app's paired list, or the PC app's data folder was deleted. Pair again from the handheld's Settings.

## The certificate shown when pairing doesnt match the PC app

Stop there and dont pair. Something between the handheld and the PC might be pretending to be it. Check youre on your own network and typed the right address.

## A game isnt on the PC's list

Press "Scan library again" in the PC app. The game also needs to be in a system folder ES-DE knows about, with a file type that system accepts in ES-DE's systems file.

## A download stops with an error

Downloads pick up where they left off, so press START twice (or Pause then Go on) on the download list to try again. If it says theres no space, free some up on the SD card. A game that keeps failing might have changed or moved on the PC since the library was last scanned, so rescan on the PC.

## Downloads seem stuck on "Waiting"

The download list might be paused. Open it (START) and check the button says Pause. If it says Go on, the list is paused, so press it.

## Games download but dont show in ES-DE

ES-DE reads its game lists when it starts, so restart ES-DE (newer versions can also rescan from the Utilities menu). Also check the folders in the handheld app's Settings match the ROM folder and ES-DE folder ES-DE uses.

## Still stuck

Open an issue on GitHub with what you tried and what the app said. The PC app keeps a log in `%APPDATA%\wireless-rom-transfer\app.log` that helps.
