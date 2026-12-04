package com.xenocideend.wirelessromtransfer;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;

import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Where games and ES-DE live on this handheld, file access, and pairing again. */
public class SettingsActivity extends GamepadActivity {
    private AppSettings settings;
    private EditText romRoot;
    private EditText esdeHome;
    private TextView storageState;
    private TextView message;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        settings = new AppSettings(this);
        romRoot = findViewById(R.id.rom_root);
        esdeHome = findViewById(R.id.esde_home);
        storageState = findViewById(R.id.storage_state);
        message = findViewById(R.id.message);
        romRoot.setText(settings.romRoot());
        esdeHome.setText(settings.esdeHome());
        findViewById(R.id.find).setOnClickListener(v -> findFolders());
        findViewById(R.id.save).setOnClickListener(v -> save());
        findViewById(R.id.grant).setOnClickListener(v -> startActivity(new Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + getPackageName()))));
        findViewById(R.id.repair).setOnClickListener(v -> {
            settings.forgetPairing();
            startActivity(new Intent(this, PairActivity.class));
        });
        findViewById(R.id.run_setup).setOnClickListener(v ->
            startActivity(new Intent(this, SetupActivity.class).putExtra(SetupActivity.FROM_START, true)));
        findViewById(R.id.about).setOnClickListener(v -> startActivity(new Intent(this, AboutActivity.class)));
        setUpSizeChoice();
        startFocusOn(findViewById(savedInstanceState == null ? R.id.save : R.id.ui_size));
    }

    private void setUpSizeChoice() {
        Spinner size = findViewById(R.id.ui_size);
        List<String> labels = new ArrayList<>();
        for (UiSize option : UiSize.values()) {
            labels.add(option.label);
        }
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        size.setTag("Screen size");
        size.setAdapter(adapter);
        size.setSelection(settings.uiSize().ordinal());
        size.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                UiSize picked = UiSize.values()[position];
                if (picked != settings.uiSize()) {
                    settings.saveUiSize(picked);
                    recreate();
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });
    }

    @Override
    protected boolean onPadKey(KeyEvent event) {
        if (event.getKeyCode() != KeyEvent.KEYCODE_BUTTON_START) {
            return false;
        }
        if (pressed(event)) {
            save();
        }
        return true;
    }

    @Override
    protected void onResume() {
        super.onResume();
        boolean granted = Environment.isExternalStorageManager();
        storageState.setText(granted ? "" : "This app needs access to all files to put games in ES-DE's folders. Press the button below and turn it on.");
        findViewById(R.id.grant).setVisibility(granted ? android.view.View.GONE : android.view.View.VISIBLE);
        ((TextView) findViewById(R.id.pc)).setText(settings.isPaired()
            ? "Paired with " + settings.pcName() + " at " + settings.address() + "  (certificate " + Fingerprint.shortForm(settings.pin()) + ")"
            : "Not paired with a PC yet.");
        if (granted && romRoot.getText().toString().isEmpty()) {
            findFolders();
        }
    }

    private void findFolders() {
        if (!Environment.isExternalStorageManager()) {
            message.setText("Allow access to all files first.");
            return;
        }
        List<File> roots = storageRoots(this);
        String roms = StorageFinder.findRomRoot(roots);
        String esde = StorageFinder.findEsdeHome(roots);
        romRoot.setText(roms);
        esdeHome.setText(esde);
        message.setText(roms.isEmpty() ? "No ROMs folder found. Type it in, for example /storage/XXXX-XXXX/ROMs."
            : "Found the folders. Check them, then press Save.");
    }

    /** Mounted storage, SD cards first and internal storage last. Listing /storage itself is not allowed for apps. */
    static List<File> storageRoots(Context context) {
        List<File> cards = new ArrayList<>();
        File internal = null;
        for (StorageVolume volume : context.getSystemService(StorageManager.class).getStorageVolumes()) {
            File directory = volume.getDirectory();
            if (directory == null || !Environment.MEDIA_MOUNTED.equals(volume.getState())) {
                continue;
            }
            if (volume.isPrimary()) {
                internal = directory;
            } else {
                cards.add(directory);
            }
        }
        if (internal != null) {
            cards.add(internal);
        }
        return cards;
    }

    private void save() {
        String roms = AppSettings.trimSlash(romRoot.getText().toString());
        String esde = AppSettings.trimSlash(esdeHome.getText().toString());
        String problem = folderProblem(roms, esde);
        if (problem != null) {
            message.setText(problem);
            return;
        }
        settings.saveFolders(roms, esde);
        message.setText("Saved.");
        finish();
    }

    /** What's wrong with the typed folders, or null when they'll do. */
    static String folderProblem(String roms, String esde) {
        if (!roms.startsWith("/") || !new File(roms).isDirectory()) {
            return "The ROMs folder must be a folder that exists on this handheld.";
        }
        if (!esde.isEmpty() && !esde.startsWith("/")) {
            return "The ES-DE folder must be a full path, or empty to skip gamelists and media.";
        }
        return null;
    }
}
