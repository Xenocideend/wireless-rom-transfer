package com.xenocideend.wirelessromtransfer;

import android.app.Presentation;
import android.content.Context;
import android.os.Bundle;
import android.view.Display;

/** Game details and its video on the handheld's other screen, so the game list keeps the main one. */
public final class DetailsPresentation extends Presentation {
    private final CoverLoader covers;
    private final VideoCache videos;
    private DetailsView details;
    private GameItem pendingGame;
    private boolean pendingWanted;

    public DetailsPresentation(Context context, Display display, CoverLoader covers, VideoCache videos) {
        super(context, display, R.style.AppTheme);
        this.covers = covers;
        this.videos = videos;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.details);
        details = new DetailsView(findViewById(android.R.id.content), covers, videos, true);
        details.show(pendingGame, pendingWanted);
    }

    public void show(GameItem game, boolean wanted) {
        pendingGame = game;
        pendingWanted = wanted;
        if (details != null) {
            details.show(game, wanted);
        }
    }

    @Override
    public void dismiss() {
        if (details != null) {
            details.stopVideo();
        }
        super.dismiss();
    }
}
