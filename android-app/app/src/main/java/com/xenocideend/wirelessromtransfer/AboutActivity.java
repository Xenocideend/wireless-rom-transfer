package com.xenocideend.wirelessromtransfer;

import android.content.pm.PackageManager;
import android.os.Bundle;
import android.widget.TextView;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** The app's version, licence, credits and the not-affiliated notice. */
public class AboutActivity extends GamepadActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_about);
        ((TextView) findViewById(R.id.version)).setText("Version " + version());
        ((TextView) findViewById(R.id.credits)).setText(readCredits());
        startFocusOn(findViewById(R.id.scroll));
    }

    private String version() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return "?";
        }
    }

    private String readCredits() {
        try (InputStream in = getResources().openRawResource(R.raw.credits)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "The credits couldn't be read: " + e.getMessage();
        }
    }
}
