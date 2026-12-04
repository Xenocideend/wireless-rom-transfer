package com.xenocideend.wirelessromtransfer;

import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.VideoView;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Fills a details panel (on this screen or the second one) for the chosen game, with its video if it has one. */
public final class DetailsView {
    private static final ExecutorService VIDEO_WORK = Executors.newSingleThreadExecutor();
    /** Wait this long on a game before fetching its video, so scrolling past doesn't download every one. */
    private static final long VIDEO_DELAY_MS = 700;

    private final View root;
    private final CoverLoader covers;
    private final VideoCache videos;
    private final boolean playVideos;
    private volatile int shownCount;

    public DetailsView(View root, CoverLoader covers, VideoCache videos, boolean playVideos) {
        this.root = root;
        this.covers = covers;
        this.videos = videos;
        this.playVideos = playVideos;
    }

    public void show(GameItem game, boolean wanted) {
        TextView name = root.findViewById(R.id.details_name);
        TextView score = root.findViewById(R.id.details_score);
        TextView status = root.findViewById(R.id.details_status);
        TextView meta = root.findViewById(R.id.details_meta);
        TextView desc = root.findViewById(R.id.details_desc);
        ImageView cover = root.findViewById(R.id.details_cover);
        stopVideo();
        int mine = ++shownCount;
        if (game == null) {
            name.setText("Pick a game");
            score.setText("");
            status.setText("");
            meta.setText("");
            desc.setText("");
            cover.setImageDrawable(null);
            return;
        }
        name.setText(game.name);
        String stars = game.stars();
        score.setText((stars.isEmpty() ? "No score" : stars) + (wanted ? "     ♥ Wanted" : ""));
        status.setText(game.statusLabel + (game.isNew ? (game.statusLabel.isEmpty() ? "" : "  ·  ") + "New on the PC" : ""));
        status.setTextColor(root.getContext().getColor(game.onDevice() ? R.color.on_device : R.color.muted));
        String line = game.metaLine();
        meta.setText(game.publisher.isEmpty() || game.publisher.equals(game.developer) ? line : line + "  ·  " + game.publisher);
        desc.setText(game.desc.isEmpty() ? "No description on the PC." : game.desc);
        covers.load(game.system, game, cover, 900);
        if (playVideos && game.hasVideo) {
            VIDEO_WORK.execute(() -> {
                try {
                    Thread.sleep(VIDEO_DELAY_MS);
                } catch (InterruptedException e) {
                    return;
                }
                if (mine != shownCount) {
                    return;
                }
                File file = videos.fetch(game);
                if (file != null) {
                    root.post(() -> {
                        if (mine == shownCount) {
                            play(file);
                        }
                    });
                }
            });
        }
    }

    private void play(File file) {
        VideoView video = root.findViewById(R.id.details_video);
        ImageView cover = root.findViewById(R.id.details_cover);
        video.setOnPreparedListener(player -> {
            player.setLooping(true);
            player.setVolume(0f, 0f);
            cover.setVisibility(View.INVISIBLE);
            video.start();
        });
        video.setOnErrorListener((player, what, extra) -> {
            stopVideo();
            return true;
        });
        video.setVisibility(View.VISIBLE);
        video.setVideoPath(file.getPath());
    }

    public void stopVideo() {
        VideoView video = root.findViewById(R.id.details_video);
        video.stopPlayback();
        video.setVisibility(View.GONE);
        root.findViewById(R.id.details_cover).setVisibility(View.VISIBLE);
    }
}
