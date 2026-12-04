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

## 3. Thats it

Theres nothing to change in the handheld app. Once its paired, it asks the PC for all of its addresses (home and Tailscale) and switches between them by itself. It tries the home one first, so at home downloads go straight over your wifi at full speed, and when that doesnt answer it uses Tailscale. The library screen says which one its using ("Connected over home network" or "Connected over Tailscale").

The app picks up the Tailscale address the next time it connects to the PC at home, so open it once at home after setting Tailscale up, before you head out. The installer's firewall rule already allows Tailscale addresses (100.64.0.0/10).

If you pair while away from home, use the PC's Tailscale address with the port, like `100.101.102.103:8765`.

## If the PC runs another VPN

If the PC is also on a VPN like ProtonVPN, leave Tailscale going through it rather than excluding Tailscale with split tunnelling. Tailscale runs as a Windows service, and a VPN's split tunnelling can lock a service out completely (it gets stuck and never connects). Going through the VPN still works fine away from home, and at home the app uses your wifi address anyway.

## Tips

- With MagicDNS turned on in the Tailscale admin console, you can type the PC's name instead of its number, like `media-pc:8765`.
- The PC has to be on and not asleep, with Tailscale and Wireless ROM Transfer Tool running. Ticking "Start with Windows" in the app's setup helps.
- Downloads over mobile data use your data allowance. ROMs for later systems can be gigabytes each.
- If it worked at home but not away, check Tailscale says "Connected" on both devices and that the PC shows in the handheld's Tailscale list.
