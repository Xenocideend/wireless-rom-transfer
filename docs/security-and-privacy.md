# Security and privacy

The PC app runs a server on your computer, so heres exactly what it lets a handheld do.

## Only paired handhelds get in

A handheld has to pair with a 6 digit code shown on the PC. A code lasts five minutes, works once, and is cancelled after five wrong guesses. Pairing gives the handheld a long random token. The PC only keeps a hash of each token, so even someone who copied the PC's paired devices file couldnt use it to connect. Removing a handheld in the PC app cuts it off straight away.

## The connection is encrypted and pinned

Everything goes over HTTPS with a certificate the PC app makes for itself the first time it runs. When a handheld pairs, it remembers that certificate's fingerprint and from then on only talks to a server with exactly that certificate. The PC app and the handheld both show the fingerprint while pairing so you can check they match.

## The server can only read the library

A paired handheld can list the library, see covers, videos and details, and download games and their media. It cant write, delete or change anything on the PC, and it cant read anything outside the ROM, ES-DE game list and media folders. Files are only handed out through IDs the server makes for the files in a download plan, which expire after a day, never by a path the handheld chooses.

## The firewall rule is narrow

The installer's firewall rule only covers this app, only on networks Windows treats as Private, and only from addresses on your local network or Tailscale (100.64.0.0/10). On public wifi the PC stays closed.

## Nothing leaves your devices

No accounts, no analytics, no tracking, and nothing is sent anywhere except between your PC and your handhelds. The app doesnt check for updates online.

## On the handheld

The handheld app only writes inside ES-DE's ROM, game list and media folders, and it checks every path against those folders before writing or deleting. Removing a game deletes its ROM, media and game list entry, never its saves.

If you find a security problem, please open an issue on GitHub (or for something sensitive, contact me through my GitHub profile first).
