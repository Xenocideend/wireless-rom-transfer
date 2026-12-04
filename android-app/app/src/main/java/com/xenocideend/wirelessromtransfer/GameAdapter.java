package com.xenocideend.wirelessromtransfer;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** The games of one system as cover tiles or list rows, with on-handheld, new, wanted and ticked marks. */
public final class GameAdapter extends BaseAdapter {
    public interface Marks {
        boolean ticked(GameItem game);
        boolean wanted(GameItem game);
        boolean queued(GameItem game);
    }

    private final LayoutInflater inflater;
    private final CoverLoader covers;
    private final Context context;
    private final Marks marks;
    private List<GameItem> shown = new ArrayList<>();
    private boolean rows;

    public GameAdapter(Context context, CoverLoader covers, Marks marks) {
        this.context = context;
        this.inflater = LayoutInflater.from(context);
        this.covers = covers;
        this.marks = marks;
    }

    public void show(List<GameItem> games) {
        this.shown = games;
        notifyDataSetChanged();
    }

    public void setRows(boolean rows) {
        this.rows = rows;
        notifyDataSetInvalidated();
    }

    @Override
    public int getCount() {
        return shown.size();
    }

    @Override
    public GameItem getItem(int position) {
        return shown.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public int getViewTypeCount() {
        return 2;
    }

    @Override
    public int getItemViewType(int position) {
        return rows ? 1 : 0;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        View view = convertView != null ? convertView
            : inflater.inflate(rows ? R.layout.item_game_row : R.layout.item_game, parent, false);
        GameItem game = getItem(position);
        ((TextView) view.findViewById(R.id.name)).setText(game.name);
        ((TextView) view.findViewById(R.id.score)).setText(game.stars());
        TextView meta = view.findViewById(R.id.meta);
        if (meta != null) {
            meta.setText(game.metaLine());
        }
        TextView status = view.findViewById(R.id.status);
        boolean queued = marks.queued(game);
        if (queued) {
            status.setText("Waiting to download");
        } else {
            status.setText(game.statusLabel.isEmpty() ? GameItem.humanSize(game.size) : game.statusLabel);
        }
        status.setTextColor(context.getColor(game.onDevice() ? R.color.on_device
            : queued ? R.color.accent
            : game.status.isEmpty() || "NOT_ON_DEVICE".equals(game.status) ? R.color.muted : R.color.warning));
        boolean ticked = marks.ticked(game);
        view.setActivated(ticked);
        view.findViewById(R.id.badge_ticked).setVisibility(ticked ? View.VISIBLE : View.GONE);
        view.findViewById(R.id.badge_new).setVisibility(game.isNew ? View.VISIBLE : View.GONE);
        view.findViewById(R.id.badge_wanted).setVisibility(marks.wanted(game) ? View.VISIBLE : View.GONE);
        covers.load(game.system, game, (ImageView) view.findViewById(R.id.cover), rows ? 160 : 360);
        return view;
    }
}
