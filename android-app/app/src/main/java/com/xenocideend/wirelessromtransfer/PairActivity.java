package com.xenocideend.wirelessromtransfer;

import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Pair this handheld with a PC using the code its Handheld app tab shows. */
public class PairActivity extends GamepadActivity {
    private final ExecutorService work = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    @Override
    protected boolean onPadKey(KeyEvent event) {
        if (event.getKeyCode() != KeyEvent.KEYCODE_BUTTON_START) {
            return false;
        }
        if (pressed(event)) {
            findViewById(R.id.pair).performClick();
        }
        return true;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_pair);
        AppSettings settings = new AppSettings(this);
        EditText address = findViewById(R.id.address);
        EditText code = findViewById(R.id.code);
        TextView message = findViewById(R.id.message);
        Button pair = findViewById(R.id.pair);
        address.setText(settings.address());
        startFocusOn(settings.address().isEmpty() ? address : code);
        pair.setOnClickListener(v -> {
            String typed = normaliseAddress(address.getText().toString());
            String pin = code.getText().toString().trim();
            if (typed.isEmpty() || pin.length() != 6) {
                message.setText("Type the PC's address and the 6-digit code.");
                return;
            }
            pair.setEnabled(false);
            message.setText("Pairing…");
            work.execute(() -> {
                try {
                    Api.Pairing result = pairNow(settings, typed, pin);
                    main.post(() -> {
                        message.setText("Paired with " + result.pcName + ". Check the PC shows the same certificate: "
                            + Fingerprint.shortForm(result.fingerprint));
                        pair.setText("Done");
                        pair.setEnabled(true);
                        pair.setOnClickListener(done -> finish());
                    });
                } catch (Exception e) {
                    main.post(() -> {
                        message.setText(pairProblem(e));
                        pair.setEnabled(true);
                    });
                }
            });
        });
    }

    /** Pairs with the PC at a normalised address and remembers it. Talks to the network, so not on the main thread. */
    static Api.Pairing pairNow(AppSettings settings, String address, String code) throws Exception {
        Api.Pairing result = new Api(address, "", "").pair(code, Build.MANUFACTURER + " " + Build.MODEL);
        settings.savePairing(address, result.token, result.fingerprint, result.pcName);
        learnAddresses(settings, new Api(address, result.token, result.fingerprint));
        return result;
    }

    /** Asks the PC for all its addresses, so the app can switch between home wifi and Tailscale by itself. */
    static void learnAddresses(AppSettings settings, Api api) {
        try {
            settings.savePcAddresses(api.addresses());
        } catch (Exception e) {
            // an older PC app doesn't know this request, and then the paired address is all there is
        }
    }

    static String pairProblem(Exception e) {
        boolean refused = e instanceof Api.ApiException && ((Api.ApiException) e).status == 403;
        return refused ? "That code is wrong or has run out. Make a new one on the PC."
            : "Couldn't reach the PC: " + e.getMessage();
    }

    /** "192.168.1.5" becomes "192.168.1.5:8765"; a pasted "https://" is dropped. */
    static String normaliseAddress(String typed) {
        String address = typed.trim().replaceFirst("^https?://", "");
        while (address.endsWith("/")) {
            address = address.substring(0, address.length() - 1);
        }
        if (address.isEmpty()) {
            return "";
        }
        boolean hasPort = address.startsWith("[") ? address.contains("]:") : address.chars().filter(c -> c == ':').count() == 1;
        return hasPort ? address : address + ":8765";
    }
}
