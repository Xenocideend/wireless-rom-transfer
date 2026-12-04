package com.xenocideend.wirelessromtransfer;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import java.io.File;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** First-run setup: what the app does, file access, where games go, and pairing with the PC. */
public class SetupActivity extends GamepadActivity {
    static final int WELCOME = 0;
    static final int FILES = 1;
    static final int FOLDERS = 2;
    static final int PAIR = 3;
    static final int DONE = 4;
    /** Start on the welcome page even when everything is already set up. */
    static final String FROM_START = "from_start";

    private final ExecutorService work = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private AppSettings settings;
    private int page;
    private boolean askedForFiles;
    private TextView step;
    private TextView heading;
    private TextView body;
    private TextView message;
    private Button next;
    private EditText romRoot;
    private EditText esdeHome;
    private EditText address;
    private EditText code;

    /** The first step still to do, or DONE. A fresh install starts at the welcome page. */
    static int firstMissingStep(boolean filesAllowed, boolean hasRomRoot, boolean paired) {
        if (!hasRomRoot && !paired) {
            return WELCOME;
        }
        if (!filesAllowed) {
            return FILES;
        }
        if (!hasRomRoot) {
            return FOLDERS;
        }
        return paired ? DONE : PAIR;
    }

    static boolean isNeeded(AppSettings settings) {
        return firstMissingStep(Environment.isExternalStorageManager(), !settings.romRoot().isEmpty(), settings.isPaired()) != DONE;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_setup);
        settings = new AppSettings(this);
        step = findViewById(R.id.step);
        heading = findViewById(R.id.heading);
        body = findViewById(R.id.body);
        message = findViewById(R.id.message);
        next = findViewById(R.id.next);
        romRoot = findViewById(R.id.rom_root);
        esdeHome = findViewById(R.id.esde_home);
        address = findViewById(R.id.address);
        code = findViewById(R.id.code);
        romRoot.setText(settings.romRoot());
        esdeHome.setText(settings.esdeHome());
        address.setText(settings.address());
        findViewById(R.id.grant).setOnClickListener(v -> {
            askedForFiles = true;
            startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + getPackageName())));
        });
        findViewById(R.id.find).setOnClickListener(v -> findFolders());
        findViewById(R.id.pair).setOnClickListener(v -> pair());
        findViewById(R.id.back).setOnClickListener(v -> onPadBack());
        next.setOnClickListener(v -> next());
        catchBack(true);
        int start = firstMissingStep(Environment.isExternalStorageManager(), !settings.romRoot().isEmpty(), settings.isPaired());
        if (getIntent().getBooleanExtra(FROM_START, false) || start == DONE) {
            start = WELCOME;
        }
        showPage(savedInstanceState == null ? start : savedInstanceState.getInt("page", start));
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt("page", page);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (page != FILES) {
            return;
        }
        if (askedForFiles && Environment.isExternalStorageManager()) {
            askedForFiles = false;
            showPage(FOLDERS);
        } else {
            showPage(FILES);
        }
    }

    @Override
    protected boolean onPadKey(KeyEvent event) {
        if (event.getKeyCode() != KeyEvent.KEYCODE_BUTTON_START) {
            return false;
        }
        if (pressed(event)) {
            next();
        }
        return true;
    }

    /** Back a page, or out of the app from the first one when setup isn't finished (the library can't open yet). */
    @Override
    protected void onPadBack() {
        if (page > WELCOME) {
            showPage(page - 1);
        } else if (isNeeded(settings)) {
            finishAffinity();
        } else {
            finish();
        }
    }

    private void showPage(int shown) {
        page = shown;
        boolean filesAllowed = Environment.isExternalStorageManager();
        step.setText(page > WELCOME && page < DONE ? "Step " + page + " of 3" : "");
        message.setText("");
        findViewById(R.id.grant).setVisibility(page == FILES && !filesAllowed ? View.VISIBLE : View.GONE);
        findViewById(R.id.folders).setVisibility(page == FOLDERS ? View.VISIBLE : View.GONE);
        findViewById(R.id.pairing).setVisibility(page == PAIR ? View.VISIBLE : View.GONE);
        findViewById(R.id.back).setVisibility(page > WELCOME ? View.VISIBLE : View.GONE);
        next.setText(page == WELCOME ? "Start" : page == DONE ? "Open the library" : "Next");
        View focus = next;
        switch (page) {
            case WELCOME:
                heading.setText("Get games from your PC");
                body.setText("This app shows the game library on your PC and downloads the games you pick, with their "
                    + "pictures, videos and game list entries, into ES-DE's folders on this handheld.\n\n"
                    + "You need Wireless ROM Transfer Tool running on the PC, and this handheld on the same Wi-Fi "
                    + "(or Tailscale when you're away from home). Setup takes three short steps.");
                break;
            case FILES:
                heading.setText("Allow access to files");
                body.setText(filesAllowed ? "File access is on."
                    : "Games go into ES-DE's folders, which Android only lets an app write to with access to all files. "
                    + "Press the button, turn on \"Allow access to manage all files\", then come back.");
                if (!filesAllowed) {
                    focus = findViewById(R.id.grant);
                }
                break;
            case FOLDERS:
                heading.setText("Where games go");
                body.setText("Check the folders below. They're filled in for you when ES-DE's folders can be found.");
                if (romRoot.getText().toString().isEmpty() && filesAllowed) {
                    findFolders();
                }
                break;
            case PAIR:
                heading.setText("Pair with your PC");
                body.setText("On the PC, open Wireless ROM Transfer Tool and press Show a pairing code. Type the "
                    + "address it shows and the code here. Away from home, use the PC's Tailscale address (100.x.x.x).");
                if (settings.isPaired()) {
                    message.setText("Already paired with " + settings.pcName() + ". Pair again only if you want a different PC.");
                } else {
                    focus = address.getText().toString().isEmpty() ? address : code;
                }
                break;
            default:
                heading.setText("All set");
                body.setText("Games go to " + settings.romRoot()
                    + (settings.esdeHome().isEmpty() ? "" : "\nPictures and game lists go to " + settings.esdeHome())
                    + "\nPaired with " + settings.pcName() + " at " + settings.address()
                    + "\n\nScreen size and these folders can be changed later in Settings.");
                break;
        }
        startFocusOn(focus);
    }

    private void next() {
        switch (page) {
            case FILES:
                if (!Environment.isExternalStorageManager()) {
                    message.setText("Allow access to files first. Press the button above.");
                    return;
                }
                break;
            case FOLDERS: {
                String roms = AppSettings.trimSlash(romRoot.getText().toString());
                String esde = AppSettings.trimSlash(esdeHome.getText().toString());
                String problem = SettingsActivity.folderProblem(roms, esde);
                if (problem != null) {
                    message.setText(problem);
                    return;
                }
                settings.saveFolders(roms, esde);
                break;
            }
            case PAIR:
                if (!settings.isPaired()) {
                    message.setText("Pair with the PC first, using the code it shows.");
                    return;
                }
                break;
            case DONE:
                finish();
                return;
            default:
                break;
        }
        showPage(page + 1);
    }

    private void findFolders() {
        if (!Environment.isExternalStorageManager()) {
            message.setText("Allow access to files first.");
            return;
        }
        List<File> roots = SettingsActivity.storageRoots(this);
        String roms = StorageFinder.findRomRoot(roots);
        romRoot.setText(roms);
        esdeHome.setText(StorageFinder.findEsdeHome(roots));
        message.setText(roms.isEmpty() ? "No ROMs folder found. Type it in, for example /storage/XXXX-XXXX/ROMs."
            : "Found them. Check they look right, then press Next.");
    }

    private void pair() {
        String typed = PairActivity.normaliseAddress(address.getText().toString());
        String pin = code.getText().toString().trim();
        if (typed.isEmpty() || pin.length() != 6) {
            message.setText("Type the PC's address and the 6-digit code.");
            return;
        }
        Button pair = findViewById(R.id.pair);
        pair.setEnabled(false);
        message.setText("Pairing…");
        work.execute(() -> {
            try {
                Api.Pairing result = PairActivity.pairNow(settings, typed, pin);
                String library;
                try {
                    int systems = Api.fromSettings(settings).systems().length();
                    library = " Its library has " + systems + (systems == 1 ? " system." : " systems.");
                } catch (Exception e) {
                    library = " Paired, but the library didn't load yet: " + e.getMessage();
                }
                String found = library;
                main.post(() -> {
                    pair.setEnabled(true);
                    code.setText("");
                    message.setText("Paired with " + result.pcName + "." + found
                        + "\nCheck the PC shows the same certificate: " + Fingerprint.shortForm(result.fingerprint));
                    startFocusOn(next);
                });
            } catch (Exception e) {
                main.post(() -> {
                    pair.setEnabled(true);
                    message.setText(PairActivity.pairProblem(e));
                });
            }
        });
    }
}
