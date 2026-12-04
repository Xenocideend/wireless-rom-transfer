# Away from home with Tailscale

At home the handheld reaches the PC over your wifi. To download games from anywhere else (a friends place, a hotel, mobile data) both need to be on the same private network, and Tailscale is the easiest way to do that. It links your devices to each other directly and encrypted, without opening any ports on your router.

Tailscale is made by Tailscale Inc. This project isnt affiliated with them. Their free personal plan covers this. Their own install guides are at https://tailscale.com/kb.

## 1. On the PC

1. Download Tailscale for Windows from https://tailscale.com/download and install it.
2. Sign in from the Tailscale icon in the tray. Use any account you like (Google, Microsoft, GitHub and others work), but use the same one on the handheld.
3. Click the tray icon again. Your PC is listed with an address starting with `100.`, like `100.101.102.103`. Thats its Tailscale address.

## 2. On the handheld

1. Install Tailscale from the Google Play Store (it needs Android 8 or newer).
2. Open it and sign in with the same account as the PC.
3. Allow the VPN connection when Android asks. Tailscale uses Android's VPN slot, so it cant run at the same time as another VPN app.
4. The PC should now show in Tailscale's list of devices on the handheld.

## 3. Pair the handheld using the Tailscale address

1. On the PC, open Wireless ROM Transfer Tool. It lists the Tailscale address along with the home one.
2. On the handheld, open the app's Settings and choose "Pair with a PC again".
3. Type the PC's Tailscale address with the port, like `100.101.102.103:8765`, and a new pairing code from the PC.

The Tailscale address works at home too, so you can just use it all the time. The installer's firewall rule already allows Tailscale addresses (100.64.0.0/10).

## Tips

- With MagicDNS turned on in the Tailscale admin console, you can type the PC's name instead of its number, like `media-pc:8765`.
- The PC has to be on and not asleep, with Tailscale and Wireless ROM Transfer Tool running. Ticking "Start with Windows" in the app's setup helps.
- Downloads over mobile data use your data allowance. ROMs for later systems can be gigabytes each.
- If it worked at home but not away, check Tailscale says "Connected" on both devices and that the PC shows in the handheld's Tailscale list.
