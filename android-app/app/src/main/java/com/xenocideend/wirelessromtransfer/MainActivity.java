package com.xenocideend.wirelessromtransfer;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Display;
import android.view.KeyEvent;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Browse the PC's library by system, see what is already here, and queue downloads. */
public class MainActivity extends GamepadActivity implements DownloadService.Listener, DisplayManager.DisplayListener, GameAdapter.Marks {
    /** Per system, games added on the PC after this time (seconds) count as new for as long as the app runs. */
    private static final Map<String, Long> NEW_SINCE = new HashMap<>();

    private final ExecutorService work = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final CoverLoader covers = new CoverLoader();
    private final List<String> systemNames = new ArrayList<>();
    private final Map<String, String> fullNames = new java.util.concurrent.ConcurrentHashMap<>();
    private final LibraryFilter filter = new LibraryFilter();
    private final Selection selection = new Selection();
    private VideoCache videos;
    private Set<String> wanted;
    private List<GameItem> games = new ArrayList<>();
    private List<GameItem> shown = new ArrayList<>();
    private AppSettings settings;
    private Api api;
    private String system = "";
    private GameItem current;
    private int seenFinished = -1;
    private String queuedSignature = "";

    private ListView systemsView;
    private GridView gamesView;
    private EditText search;
    private TextView connection;
    private TextView empty;
    private TextView filterSummary;
    private TextView selectionSummary;
    private TextView downloadStatus;
    private ProgressBar downloadProgress;
    private Button viewToggle;
    private Button selectShown;
    private View detailsPanel;
    private View gamesColumn;
    private ScreenFit.Panes panes = ScreenFit.Panes.THREE;
    /** With room for one pane only, whether it's the games (true) or the systems list. */
    private boolean gamesPaneShown = true;
    /** Once per run, since the screen is rebuilt when the screen size changes. */
    private static boolean askedForNotifications;
    private DetailsView inlineDetails;
    private DetailsPresentation presentation;
    private GameAdapter adapter;
    private ArrayAdapter<String> systemsAdapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        settings = new AppSettings(this);
        DownloadService.init(this);
        videos = new VideoCache(getCacheDir());
        wanted = settings.wanted();
        systemsView = findViewById(R.id.systems);
        gamesView = findViewById(R.id.games);
        search = findViewById(R.id.search);
        connection = findViewById(R.id.connection);
        empty = findViewById(R.id.empty);
        filterSummary = findViewById(R.id.filter_summary);
        selectionSummary = findViewById(R.id.selection_summary);
        downloadStatus = findViewById(R.id.download_status);
        downloadProgress = findViewById(R.id.download_progress);
        viewToggle = findViewById(R.id.view_toggle);
        selectShown = findViewById(R.id.select_shown);
        detailsPanel = findViewById(R.id.details_panel);
        gamesColumn = findViewById(R.id.games_column);
        inlineDetails = new DetailsView(detailsPanel, covers, videos, true);
        findViewById(R.id.systems_back).setOnClickListener(v -> showSystemsPane());

        systemsAdapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_activated_1, new ArrayList<>());
        systemsView.setAdapter(systemsAdapter);
        systemsView.setOnItemClickListener((parent, view, position, id) -> chooseSystem(position));
        adapter = new GameAdapter(this, covers, this);
        gamesView.setAdapter(adapter);
        gamesView.setOnItemClickListener((parent, view, position, id) -> {
            toggleTick(adapter.getItem(position));
            showDetails(adapter.getItem(position));
        });
        gamesView.setOnItemLongClickListener((parent, view, position, id) -> {
            showDetails(adapter.getItem(position));
            showActions(adapter.getItem(position));
            return true;
        });
        gamesView.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                showDetails(adapter.getItem(position));
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                filter.query = s.toString();
                applyFilter();
            }
        });
        setUpChoices();
        filter.sort = LibraryFilter.Sort.valueOf(settings.sort());
        filter.show = LibraryFilter.Show.valueOf(settings.show());
        setRows(settings.listView());
        findViewById(R.id.filters).setOnClickListener(v -> showFilters());
        viewToggle.setOnClickListener(v -> setRows(!settings.listView()));
        selectShown.setOnClickListener(v -> tickShown());
        findViewById(R.id.whole_system).setOnClickListener(v -> wholeSystem());
        findViewById(R.id.download).setOnClickListener(v -> downloadTicked());
        findViewById(R.id.downloads).setOnClickListener(v -> startActivity(new Intent(this, DownloadsActivity.class)));
        findViewById(R.id.settings).setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        findViewById(R.id.refresh).setOnClickListener(v -> loadSystems());
        fitScreen();
    }

    private void setUpChoices() {
        Spinner show = findViewById(R.id.show);
        List<String> showLabels = new ArrayList<>();
        for (LibraryFilter.Show option : LibraryFilter.Show.values()) {
            showLabels.add(option.label);
        }
        show.setTag("Show");
        show.setAdapter(spinnerAdapter(showLabels));
        show.setSelection(LibraryFilter.Show.valueOf(settings.show()).ordinal());
        show.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                filter.show = LibraryFilter.Show.values()[position];
                settings.saveShow(filter.show.name());
                applyFilter();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });
        Spinner sort = findViewById(R.id.sort);
        List<String> sortLabels = new ArrayList<>();
        for (LibraryFilter.Sort option : LibraryFilter.Sort.values()) {
            sortLabels.add(option.label);
        }
        sort.setTag("Sort");
        sort.setAdapter(spinnerAdapter(sortLabels));
        sort.setSelection(LibraryFilter.Sort.valueOf(settings.sort()).ordinal());
        sort.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                filter.sort = LibraryFilter.Sort.values()[position];
                settings.saveSort(filter.sort.name());
                applyFilter();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });
    }

    private ArrayAdapter<String> spinnerAdapter(List<String> labels) {
        ArrayAdapter<String> spinner = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, labels);
        spinner.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        return spinner;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (SetupActivity.isNeeded(settings)) {
            startActivity(new Intent(this, SetupActivity.class));
            return;
        }
        // asked only once setup is done, so Android's prompt doesn't cover the setup pages
        if (!askedForNotifications && Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            askedForNotifications = true;
            requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
        api = Api.fromSettings(settings);
        covers.setApi(api);
        videos.setApi(api);
        ((TextView) findViewById(R.id.title)).setText("Library on " + settings.pcName());
        DownloadService.addListener(this);
        getSystemService(DisplayManager.class).registerDisplayListener(this, main);
        updatePresentation();
        updateSummary();
        loadSystems();
    }

    @Override
    protected void onPause() {
        super.onPause();
        DownloadService.removeListener(this);
        getSystemService(DisplayManager.class).unregisterDisplayListener(this);
        inlineDetails.stopVideo();
        if (presentation != null) {
            presentation.dismiss();
            presentation = null;
        }
    }

    // second screen

    private Display otherScreen() {
        Display mine = getDisplay();
        for (Display display : getSystemService(DisplayManager.class).getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)) {
            if (mine == null || display.getDisplayId() != mine.getDisplayId()) {
                return display;
            }
        }
        return null;
    }

    private void updatePresentation() {
        Display other = otherScreen();
        if (presentation != null && (other == null || presentation.getDisplay().getDisplayId() != other.getDisplayId())) {
            presentation.dismiss();
            presentation = null;
        }
        if (other != null && presentation == null) {
            presentation = new DetailsPresentation(this, other, covers, videos);
            try {
                presentation.show();
            } catch (RuntimeException e) {
                presentation = null;
            }
        }
        showPanes();
    }

    // fitting the screen

    @Override
    public void onConfigurationChanged(Configuration changed) {
        super.onConfigurationChanged(changed);
        fitScreen();
    }

    private void fitScreen() {
        float width = ScreenFit.widthDp(this);
        float height = ScreenFit.heightDp(this);
        panes = ScreenFit.panes(width);
        boolean narrow = ScreenFit.stackRows(width, height);
        findViewById(R.id.pad_hint).setVisibility(ScreenFit.isShort(height) ? View.GONE : View.VISIBLE);
        ScreenFit.stack(findViewById(R.id.header), narrow);
        ScreenFit.stack(findViewById(R.id.search_row), narrow);
        ScreenFit.stack(findViewById(R.id.bottom_bar), narrow);
        showPanes();
    }

    /** Shows as many of systems, games and details side by side as fit. Details go to the other screen when there is one. */
    private void showPanes() {
        boolean one = panes == ScreenFit.Panes.ONE;
        systemsView.setVisibility(!one || !gamesPaneShown ? View.VISIBLE : View.GONE);
        gamesColumn.setVisibility(!one || gamesPaneShown ? View.VISIBLE : View.GONE);
        findViewById(R.id.systems_back).setVisibility(one ? View.VISIBLE : View.GONE);
        boolean inline = panes == ScreenFit.Panes.THREE && presentation == null;
        if (!inline) {
            inlineDetails.stopVideo();
        }
        detailsPanel.setVisibility(inline ? View.VISIBLE : View.GONE);
        catchBack(one && gamesPaneShown);
        showDetails(current);
    }

    private void showGamesPane() {
        if (!gamesPaneShown) {
            gamesPaneShown = true;
            showPanes();
        }
    }

    private void showSystemsPane() {
        gamesPaneShown = false;
        showPanes();
        int index = systemNames.indexOf(system);
        // a list that was just hidden can't take focus until it's laid out again
        systemsView.post(() -> {
            systemsView.requestFocus();
            if (index >= 0) {
                systemsView.setSelection(index);
            }
        });
    }

    private void showDetailsDialog(GameItem game) {
        View view = getLayoutInflater().inflate(R.layout.details, null);
        DetailsView details = new DetailsView(view, covers, videos, true);
        details.show(game, wanted.contains(game.id()));
        AlertDialog dialog = Gamepad.show(new AlertDialog.Builder(this).setView(view).setPositiveButton("Close", null), game.name);
        dialog.setOnDismissListener(shown -> details.stopVideo());
    }

    @Override public void onDisplayAdded(int displayId) { updatePresentation(); }
    @Override public void onDisplayRemoved(int displayId) { updatePresentation(); }
    @Override public void onDisplayChanged(int displayId) {}

    // library

    private void loadSystems() {
        connection.setText("Connecting…");
        Api current = api;
        work.execute(() -> {
            try {
                JSONArray list = current.systems();
                List<String> names = new ArrayList<>();
                List<String> labels = new ArrayList<>();
                for (int i = 0; i < list.length(); i++) {
                    JSONObject entry = list.getJSONObject(i);
                    names.add(entry.getString("name"));
                    fullNames.put(entry.getString("name"), entry.optString("fullname", entry.getString("name")));
                    labels.add(entry.optString("fullname", entry.getString("name")) + "  (" + entry.optInt("games") + ")");
                }
                String route = PcAddresses.describe(Api.workingAddress());
                PairActivity.learnAddresses(settings, current);
                main.post(() -> {
                    connection.setText("Connected over " + route);
                    systemNames.clear();
                    systemNames.addAll(names);
                    systemsAdapter.clear();
                    systemsAdapter.addAll(labels);
                    int index = Math.max(0, names.indexOf(system.isEmpty() ? settings.lastSystem() : system));
                    if (!names.isEmpty()) {
                        systemsView.setItemChecked(index, true);
                        systemsView.setSelection(index);
                        chooseSystem(index);
                    }
                });
            } catch (Exception e) {
                main.post(() -> {
                    connection.setText(problem(e));
                    empty.setVisibility(View.VISIBLE);
                    empty.setText(problem(e));
                });
            }
        });
    }

    private String fullName(String name) {
        String full = fullNames.get(name);
        return full == null ? name : full;
    }

    private static String problem(Exception e) {
        if (e instanceof Api.ApiException && ((Api.ApiException) e).status == 401) {
            return "The PC no longer knows this handheld. Pair again in Settings.";
        }
        return "Can't reach the PC: " + e.getMessage();
    }

    private void chooseSystem(int position) {
        if (position < 0 || position >= systemNames.size()) {
            return;
        }
        system = systemNames.get(position);
        settings.saveLastSystem(system);
        showGamesPane();
        current = null;
        showDetails(null);
        empty.setVisibility(View.VISIBLE);
        empty.setText("Loading " + system + "…");
        String chosen = system;
        Api current = api;
        work.execute(() -> {
            try {
                JSONArray list = current.games(chosen);
                long newSince = newSince(chosen);
                List<GameItem> loaded = new ArrayList<>();
                for (int i = 0; i < list.length(); i++) {
                    GameItem game = new GameItem(chosen, list.getJSONObject(i));
                    game.isNew = game.added > newSince;
                    loaded.add(game);
                }
                main.post(() -> {
                    if (chosen.equals(system)) {
                        games = loaded;
                        selection.refresh(loaded);
                        applyFilter();
                        if (!search.hasFocus() && !shown.isEmpty()) {
                            gamesView.requestFocus();
                            gamesView.setSelection(0);
                            showDetails(shown.get(0));
                        }
                    }
                });
                applyStatuses(current, chosen, loaded);
            } catch (Exception e) {
                main.post(() -> empty.setText(problem(e)));
            }
        });
    }

    /** The time after which this system's games count as new. The first visit ever shows none as new. */
    private long newSince(String chosen) {
        synchronized (NEW_SINCE) {
            Long since = NEW_SINCE.get(chosen);
            if (since == null) {
                long stored = settings.lastSeen(chosen);
                since = stored == 0 ? Long.MAX_VALUE : stored;
                NEW_SINCE.put(chosen, since);
                settings.saveLastSeen(chosen, System.currentTimeMillis() / 1000);
            }
            return since;
        }
    }

    /** Reads this handheld's folders for the system and asks the PC which games are already here. */
    private void applyStatuses(Api current, String chosen, List<GameItem> loaded) {
        try {
            JSONObject roms = new JSONObject();
            for (Map.Entry<String, Long> entry : DeviceScanner.romFiles(new File(settings.romRoot(), chosen)).entrySet()) {
                roms.put(entry.getKey(), entry.getValue());
            }
            JSONObject media = new JSONObject();
            if (!settings.mediaRoot().isEmpty()) {
                for (Map.Entry<String, Long> entry : DeviceScanner.mediaFiles(new File(settings.mediaRoot(), chosen)).entrySet()) {
                    media.put(entry.getKey(), entry.getValue());
                }
            }
            JSONArray listed = new JSONArray();
            if (!settings.gamelistRoot().isEmpty()) {
                for (String path : DeviceScanner.gamelistPaths(new File(settings.gamelistRoot(), chosen + "/gamelist.xml"))) {
                    listed.put(path);
                }
            }
            JSONObject statuses = current.status(chosen, roms, media, listed);
            main.post(() -> {
                for (GameItem game : loaded) {
                    JSONObject status = statuses.optJSONObject(game.key);
                    game.status = status == null ? "" : status.optString("status");
                    game.statusLabel = status == null ? "" : status.optString("label");
                }
                if (chosen.equals(system)) {
                    applyFilter();
                    showDetails(current());
                }
            });
        } catch (Exception e) {
            main.post(() -> connection.setText("Couldn't check what's on this handheld: " + e.getMessage()));
        }
    }

    private GameItem current() {
        return current;
    }

    private void applyFilter() {
        shown = filter.apply(games, wanted);
        adapter.show(shown);
        empty.setVisibility(shown.isEmpty() ? View.VISIBLE : View.GONE);
        if (games.isEmpty()) {
            empty.setText("No games in this system.");
        } else {
            empty.setText(filter.narrowed() || filter.show != LibraryFilter.Show.ALL
                ? "No games match. Try another Show choice or clear the filters." : "No games match.");
        }
        filterSummary.setVisibility(filter.narrowed() ? View.VISIBLE : View.GONE);
        filterSummary.setText("Filters: " + filter.describe() + "   (" + shown.size() + " of " + games.size() + " shown)");
        updateSummary();
    }

    private void showDetails(GameItem game) {
        current = game;
        boolean isWanted = game != null && wanted.contains(game.id());
        if (presentation != null) {
            presentation.show(game, isWanted);
        } else if (detailsPanel.getVisibility() == View.VISIBLE) {
            inlineDetails.show(game, isWanted);
        }
    }

    // marks for the adapter

    @Override public boolean ticked(GameItem game) { return selection.contains(game); }
    @Override public boolean wanted(GameItem game) { return wanted.contains(game.id()); }
    @Override public boolean queued(GameItem game) { return DownloadService.isQueued(game, DownloadQueue.Action.DOWNLOAD); }

    // view and choices

    private void setRows(boolean rows) {
        int keep = current == null ? -1 : shown.indexOf(current);
        settings.saveListView(rows);
        adapter.setRows(rows);
        if (rows) {
            gamesView.setNumColumns(1);
            gamesView.setVerticalSpacing(dp(4));
        } else {
            gamesView.setNumColumns(GridView.AUTO_FIT);
            gamesView.setColumnWidth(dp(150));
            gamesView.setVerticalSpacing(dp(10));
        }
        viewToggle.setText(rows ? "Grid" : "List");
        if (keep >= 0) {
            gamesView.setSelection(keep);
        }
    }

    private int dp(int value) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics());
    }

    private void showFilters() {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), 0);
        Spinner genre = addChoice(form, "Genre", withAny(LibraryFilter.genres(games)), filter.genre);
        List<String> playerChoices = new ArrayList<>(Collections.singletonList("Any"));
        for (int count = 1; count <= 4; count++) {
            playerChoices.add(count + "+ players");
        }
        Spinner players = addChoice(form, "Players", playerChoices, filter.minPlayers == 0 ? "Any" : filter.minPlayers + "+ players");
        List<String> years = new ArrayList<>();
        for (int year : LibraryFilter.years(games)) {
            years.add(String.valueOf(year));
        }
        Spinner from = addChoice(form, "From year", withAny(years), filter.yearFrom == 0 ? "Any" : String.valueOf(filter.yearFrom));
        Spinner to = addChoice(form, "To year", withAny(years), filter.yearTo == 0 ? "Any" : String.valueOf(filter.yearTo));
        Spinner region = addChoice(form, "Region", withAny(LibraryFilter.regions(games)), filter.region);
        ScrollView scroll = new ScrollView(this);
        scroll.setDefaultFocusHighlightEnabled(false);
        scroll.addView(form);
        genre.post(genre::requestFocus);
        Gamepad.show(new AlertDialog.Builder(this)
            .setView(scroll)
            .setPositiveButton("Apply", (dialog, which) -> {
                filter.genre = anyToEmpty(genre);
                filter.minPlayers = players.getSelectedItemPosition();
                filter.yearFrom = parseYear(anyToEmpty(from));
                filter.yearTo = parseYear(anyToEmpty(to));
                filter.region = anyToEmpty(region);
                applyFilter();
            })
            .setNeutralButton("Clear", (dialog, which) -> {
                filter.clearNarrowing();
                applyFilter();
            })
            .setNegativeButton("Cancel", null), "Filter " + fullName(system));
    }

    private static List<String> withAny(List<String> values) {
        List<String> out = new ArrayList<>(Collections.singletonList("Any"));
        out.addAll(values);
        return out;
    }

    private Spinner addChoice(LinearLayout form, String label, List<String> values, String chosen) {
        TextView title = new TextView(this);
        title.setText(label);
        title.setTextColor(getColor(R.color.muted));
        title.setPadding(0, dp(8), 0, 0);
        form.addView(title);
        Spinner spinner = new Spinner(this);
        spinner.setTag(label);
        spinner.setAdapter(spinnerAdapter(values));
        spinner.setSelection(Math.max(0, values.indexOf(chosen.isEmpty() ? "Any" : chosen)));
        form.addView(spinner);
        return spinner;
    }

    private static String anyToEmpty(Spinner spinner) {
        Object value = spinner.getSelectedItem();
        return value == null || "Any".equals(value) ? "" : value.toString();
    }

    private static int parseYear(String text) {
        try {
            return text.isEmpty() ? 0 : Integer.parseInt(text);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    // ticking and queueing

    private void toggleTick(GameItem game) {
        if (game == null) {
            return;
        }
        selection.toggle(game);
        adapter.notifyDataSetChanged();
        updateSummary();
    }

    private void tickShown() {
        if (selection.containsAll(shown)) {
            selection.removeAll(shown);
        } else {
            selection.addAll(shown);
        }
        adapter.notifyDataSetChanged();
        updateSummary();
    }

    private long freeBytes() {
        try {
            return new StatFs(settings.romRoot()).getAvailableBytes();
        } catch (IllegalArgumentException e) {
            return -1;
        }
    }

    private void updateSummary() {
        selectionSummary.setText(selection.summary(freeBytes()));
        selectShown.setText(selection.containsAll(shown) ? "Untick shown" : "Tick shown");
    }

    private void downloadTicked() {
        List<GameItem> chosen = selection.games();
        if (chosen.isEmpty() && current != null) {
            chosen = Collections.singletonList(current);
        }
        queueDownloads(chosen);
    }

    private void wholeSystem() {
        List<GameItem> missing = new ArrayList<>();
        List<GameItem> notComplete = Selection.toDownload(games);
        for (GameItem game : notComplete) {
            if (game.status.isEmpty() || "NOT_ON_DEVICE".equals(game.status)) {
                missing.add(game);
            }
        }
        String name = fullName(system);
        if (notComplete.isEmpty()) {
            Gamepad.show(new AlertDialog.Builder(this).setMessage("Every game in " + name + " is already on this handheld.")
                .setPositiveButton("OK", null), name);
            return;
        }
        String missingChoice = "The " + missing.size() + " missing games, " + GameItem.humanSize(Selection.totalBytes(missing));
        String[] choices = missing.size() == notComplete.size() ? new String[] {missingChoice} : new String[] {
            missingChoice,
            "Those and the part-done ones: " + notComplete.size() + " games, " + GameItem.humanSize(Selection.totalBytes(notComplete)),
        };
        Gamepad.show(new AlertDialog.Builder(this)
            .setItems(choices, (dialog, which) -> queueDownloads(which == 0 ? missing : notComplete))
            .setNegativeButton("Cancel", null), "Get all of " + name);
    }

    private void queueDownloads(List<GameItem> candidates) {
        List<GameItem> chosen = new ArrayList<>();
        for (GameItem game : Selection.toDownload(candidates)) {
            if (!DownloadService.isQueued(game, DownloadQueue.Action.DOWNLOAD)) {
                chosen.add(game);
            }
        }
        if (chosen.isEmpty()) {
            selection.removeAll(candidates);
            adapter.notifyDataSetChanged();
            updateSummary();
            downloadStatus.setText("Nothing to download: tick games with X, or they're already here or waiting.");
            return;
        }
        long needed = Selection.totalBytes(chosen) + DownloadService.waitingDownloadBytes();
        long free = freeBytes();
        String space = free < 0 ? null : Selection.spaceProblem(needed, free);
        if (space == null) {
            startDownloads(chosen, candidates);
            return;
        }
        Gamepad.show(new AlertDialog.Builder(this)
            .setMessage(space + " Games that don't fit will stop with a message and the rest will still come.")
            .setPositiveButton("Queue anyway", (dialog, which) -> startDownloads(chosen, candidates))
            .setNegativeButton("Cancel", null), "Not enough space");
    }

    /** Queues chosen and unticks every candidate, including ones that were already here. */
    private void startDownloads(List<GameItem> chosen, List<GameItem> candidates) {
        int added = DownloadService.enqueue(this, chosen, DownloadQueue.Action.DOWNLOAD);
        selection.removeAll(candidates);
        adapter.notifyDataSetChanged();
        updateSummary();
        downloadStatus.setText("Queued " + added + (added == 1 ? " game" : " games") + ". START shows the downloads.");
    }

    // per-game actions

    private void toggleWanted(GameItem game) {
        if (game == null) {
            return;
        }
        boolean now = !wanted.contains(game.id());
        settings.setWanted(game.id(), now);
        wanted = settings.wanted();
        adapter.notifyDataSetChanged();
        showDetails(game);
        downloadStatus.setText(now ? "Starred " + game.name + " for later." : "Unstarred " + game.name + ".");
    }

    private void showActions(GameItem game) {
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        if (game != null) {
            if (presentation == null && detailsPanel.getVisibility() != View.VISIBLE) {
                labels.add("Details");
                actions.add(() -> showDetailsDialog(game));
            }
            labels.add(selection.contains(game) ? "Untick" : "Tick");
            actions.add(() -> toggleTick(game));
            labels.add(wanted.contains(game.id()) ? "Unstar (take off wanted)" : "Star as wanted");
            actions.add(() -> toggleWanted(game));
            if (!game.onDevice()) {
                labels.add("Download this game now");
                actions.add(() -> queueDownloads(Collections.singletonList(game)));
            }
            if (!game.status.isEmpty() && !"NOT_ON_DEVICE".equals(game.status)) {
                labels.add("Remove from this handheld…");
                actions.add(() -> confirmRemove(game));
            }
        }
        labels.add(selection.containsAll(shown) ? "Untick everything shown" : "Tick everything shown");
        actions.add(this::tickShown);
        if (selection.count() > 0) {
            labels.add("Clear all ticks (" + selection.count() + ")");
            actions.add(() -> {
                selection.clear();
                adapter.notifyDataSetChanged();
                updateSummary();
            });
        }
        labels.add("Get the whole system…");
        actions.add(this::wholeSystem);
        labels.add("Filters…");
        actions.add(this::showFilters);
        Gamepad.show(new AlertDialog.Builder(this)
            .setItems(labels.toArray(new String[0]), (dialog, which) -> actions.get(which).run())
            .setNegativeButton("Close", null), game == null ? fullName(system) : game.name);
    }

    private void confirmRemove(GameItem game) {
        Gamepad.show(new AlertDialog.Builder(this)
            .setMessage("This deletes its ROM files (" + GameItem.humanSize(game.size) + "), its pictures and video, "
                + "and its entry in ES-DE's game list on this handheld. It can't be undone, but you can download it "
                + "again from the PC. Save files are not touched.")
            .setPositiveButton("Remove", (dialog, which) -> {
                DownloadService.enqueue(this, Collections.singletonList(game), DownloadQueue.Action.REMOVE);
                selection.removeAll(Collections.singletonList(game));
                adapter.notifyDataSetChanged();
                updateSummary();
                downloadStatus.setText("Removing " + game.name + "…");
            })
            .setNegativeButton("Keep it", null), "Remove " + game.name + "?");
    }

    // downloads

    @Override
    public void onDownloads(DownloadService.Snapshot snapshot) {
        downloadProgress.setVisibility(snapshot.running && snapshot.bytesTotal > 0 ? View.VISIBLE : View.GONE);
        if (snapshot.running && snapshot.bytesTotal > 0) {
            downloadProgress.setProgress((int) (snapshot.bytesDone * 1000 / snapshot.bytesTotal));
            String more = snapshot.waiting > 0 ? " (" + snapshot.waiting + " more waiting)" : "";
            downloadStatus.setText("Downloading " + snapshot.current + ": " + GameItem.humanSize(snapshot.bytesDone)
                + " of " + GameItem.humanSize(snapshot.bytesTotal) + more);
        } else if (snapshot.paused && snapshot.waiting > 0) {
            downloadStatus.setText("Downloads paused, " + snapshot.waiting + " waiting. START to see them.");
        } else if (!snapshot.lastLine.isEmpty()) {
            downloadStatus.setText(snapshot.lastLine);
        }
        StringBuilder signature = new StringBuilder();
        for (DownloadQueue.Item item : snapshot.items) {
            if (!item.finished()) {
                signature.append(item.id()).append('\n');
            }
        }
        if (!signature.toString().equals(queuedSignature)) {
            queuedSignature = signature.toString();
            adapter.notifyDataSetChanged();
        }
        if (seenFinished >= 0 && snapshot.finishedCount != seenFinished && !system.isEmpty()) {
            String chosen = system;
            List<GameItem> loaded = games;
            work.execute(() -> applyStatuses(api, chosen, loaded));
            main.post(this::updateSummary);
        }
        seenFinished = snapshot.finishedCount;
    }

    // controller buttons

    private static boolean isDpad(int code) {
        return code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN
            || code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT;
    }

    @Override
    protected void onPadBack() {
        if ((panes == ScreenFit.Panes.ONE && gamesPaneShown) || gamesView.hasFocus() || search.hasFocus()) {
            showSystemsPane();
        } else {
            finish();
        }
    }

    @Override
    protected boolean onPadKey(KeyEvent event) {
        int code = event.getKeyCode();
        boolean down = pressed(event);
        View focused = getCurrentFocus();
        // the screen itself holds focus at launch so the search box doesn't pop the keyboard up
        if ((focused == null || focused.getId() == R.id.root) && isDpad(code)) {
            if (down && !(shown.isEmpty() || !gamesView.isShown() ? systemsView : gamesView).requestFocus()) {
                findViewById(R.id.settings).requestFocus();
            }
            return true;
        }
        switch (code) {
            case KeyEvent.KEYCODE_BUTTON_X:
                if (down && gamesView.hasFocus()) {
                    int position = gamesView.getSelectedItemPosition();
                    // straight after launch nothing is selected yet (touch mode), so tick the game on show
                    toggleTick(position >= 0 && position < shown.size() ? shown.get(position) : current);
                }
                return true;
            case KeyEvent.KEYCODE_BUTTON_Y:
                if (down) downloadTicked();
                return true;
            case KeyEvent.KEYCODE_BUTTON_R2:
                if (down) toggleWanted(current);
                return true;
            case KeyEvent.KEYCODE_BUTTON_L2:
                if (down) setRows(!settings.listView());
                return true;
            case KeyEvent.KEYCODE_BUTTON_SELECT:
                if (down) showActions(current);
                return true;
            case KeyEvent.KEYCODE_BUTTON_START:
                if (down) startActivity(new Intent(this, DownloadsActivity.class));
                return true;
            case KeyEvent.KEYCODE_BUTTON_L1:
            case KeyEvent.KEYCODE_BUTTON_R1:
                if (down && !systemNames.isEmpty()) {
                    int step = code == KeyEvent.KEYCODE_BUTTON_R1 ? 1 : -1;
                    int next = (systemNames.indexOf(system) + step + systemNames.size()) % systemNames.size();
                    systemsView.setItemChecked(next, true);
                    systemsView.setSelection(next);
                    chooseSystem(next);
                }
                return true;
            default:
                return false;
        }
    }
}
