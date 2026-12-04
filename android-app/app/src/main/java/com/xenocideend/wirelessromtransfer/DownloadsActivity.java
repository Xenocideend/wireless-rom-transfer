package com.xenocideend.wirelessromtransfer;

import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** The download queue: what's running, waiting, finished or failed, with pause, reorder and remove. */
public class DownloadsActivity extends GamepadActivity implements DownloadService.Listener {
    private final List<DownloadQueue.Item> items = new ArrayList<>();
    private DownloadService.Snapshot last;
    private String chosenKey;
    private ListView list;
    private Button pause;
    private TextView summary;
    private ProgressBar progress;
    private final BaseAdapter adapter = new BaseAdapter() {
        @Override public int getCount() { return items.size(); }
        @Override public DownloadQueue.Item getItem(int position) { return items.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View view = convertView != null ? convertView : getLayoutInflater().inflate(R.layout.item_download, parent, false);
            DownloadQueue.Item item = getItem(position);
            boolean removing = item.action == DownloadQueue.Action.REMOVE;
            ((TextView) view.findViewById(R.id.name)).setText((removing ? "Remove: " : "") + item.name);
            TextView detail = view.findViewById(R.id.detail);
            detail.setText(item.system + "  ·  " + GameItem.humanSize(item.size) + "  ·  " + describe(item));
            int color = item.state == DownloadQueue.State.FAILED ? R.color.warning
                : item.state == DownloadQueue.State.DONE ? R.color.on_device
                : item.state == DownloadQueue.State.RUNNING ? R.color.accent : R.color.muted;
            detail.setTextColor(getColor(color));
            return view;
        }
    };

    private String describe(DownloadQueue.Item item) {
        switch (item.state) {
            case RUNNING:
                if (last != null && last.bytesTotal > 0 && item.name.equals(last.current)) {
                    return "Downloading " + GameItem.humanSize(last.bytesDone) + " of " + GameItem.humanSize(last.bytesTotal);
                }
                return item.action == DownloadQueue.Action.REMOVE ? "Removing" : "Starting";
            case DONE:
                return item.message.isEmpty() ? "Done" : item.message;
            case FAILED:
                return "Didn't work: " + item.message;
            default:
                return item.message.isEmpty() ? "Waiting" : item.message;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_downloads);
        DownloadService.init(this);
        list = findViewById(R.id.items);
        pause = findViewById(R.id.pause);
        summary = findViewById(R.id.summary);
        progress = findViewById(R.id.progress);
        list.setAdapter(adapter);
        list.setEmptyView(findViewById(R.id.empty));
        list.setOnItemClickListener((parent, view, position, id) -> choose(position));
        list.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                choose(position);
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });
        pause.setOnClickListener(v -> togglePause());
        findViewById(R.id.clear_finished).setOnClickListener(v -> DownloadService.clearFinished());
        findViewById(R.id.cancel_all).setOnClickListener(v -> DownloadService.cancelAll());
        findViewById(R.id.back).setOnClickListener(v -> finish());
        findViewById(R.id.move_up).setOnClickListener(v -> moveUp());
        findViewById(R.id.remove).setOnClickListener(v -> removeChosen());
        boolean narrow = ScreenFit.narrow(this);
        ScreenFit.stack(findViewById(R.id.header), narrow);
        ScreenFit.stack(findViewById(R.id.footer), narrow);
    }

    @Override
    protected void onResume() {
        super.onResume();
        DownloadService.addListener(this);
        list.requestFocus();
    }

    @Override
    protected void onPause() {
        super.onPause();
        DownloadService.removeListener(this);
    }

    private void togglePause() {
        if (last != null && last.paused) {
            DownloadService.resume(this);
        } else {
            DownloadService.pause();
        }
    }

    private static String keyOf(DownloadQueue.Item item) {
        return item.action + "|" + item.id();
    }

    /** The row picked by tap or by moving onto it, followed by game rather than position as the list changes. */
    private void choose(int position) {
        if (position >= 0 && position < items.size()) {
            chosenKey = keyOf(items.get(position));
            list.setItemChecked(position, true);
        }
    }

    private int chosenIndex() {
        for (int i = 0; chosenKey != null && i < items.size(); i++) {
            if (chosenKey.equals(keyOf(items.get(i)))) {
                return i;
            }
        }
        return -1;
    }

    private DownloadQueue.Item chosen() {
        int index = chosenIndex();
        return index < 0 ? null : items.get(index);
    }

    private void moveUp() {
        DownloadQueue.Item item = chosen();
        if (item != null) {
            DownloadService.moveUp(item);
        }
    }

    private void removeChosen() {
        DownloadQueue.Item item = chosen();
        if (item != null) {
            DownloadService.remove(item);
        }
    }

    @Override
    public void onDownloads(DownloadService.Snapshot snapshot) {
        last = snapshot;
        items.clear();
        items.addAll(snapshot.items);
        adapter.notifyDataSetChanged();
        list.clearChoices();
        int index = chosenIndex();
        if (index >= 0) {
            list.setItemChecked(index, true);
            if (list.hasFocus() && list.getSelectedItemPosition() != index) {
                list.setSelection(index);
            }
        }
        pause.setText(snapshot.paused ? "Go on" : "Pause");
        int done = 0;
        int failed = 0;
        for (DownloadQueue.Item item : items) {
            if (item.state == DownloadQueue.State.DONE) done++;
            if (item.state == DownloadQueue.State.FAILED) failed++;
        }
        String state = snapshot.paused ? "Paused." : snapshot.running ? "Working." : "Idle.";
        summary.setText(state + "  " + snapshot.waiting + " waiting, " + done + " done, " + failed + " didn't work.  "
            + GameItem.humanSize(DownloadService.waitingDownloadBytes()) + " still to come.");
        progress.setVisibility(snapshot.running && snapshot.bytesTotal > 0 ? View.VISIBLE : View.GONE);
        if (snapshot.bytesTotal > 0) {
            progress.setProgress((int) (snapshot.bytesDone * 1000 / snapshot.bytesTotal));
        }
    }

    @Override
    protected boolean onPadKey(KeyEvent event) {
        boolean down = pressed(event);
        switch (event.getKeyCode()) {
            case KeyEvent.KEYCODE_BUTTON_X:
                if (down) moveUp();
                return true;
            case KeyEvent.KEYCODE_BUTTON_Y:
                if (down) removeChosen();
                return true;
            case KeyEvent.KEYCODE_BUTTON_START:
                if (down) togglePause();
                return true;
            default:
                return false;
        }
    }
}
