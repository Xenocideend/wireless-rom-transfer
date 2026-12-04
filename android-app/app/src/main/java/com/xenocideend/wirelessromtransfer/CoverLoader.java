package com.xenocideend.wirelessromtransfer;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Fetches cover art from the PC in the background and keeps recent ones in memory. */
public final class CoverLoader {
    private final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(48 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount();
        }
    };
    private final ExecutorService pool = Executors.newFixedThreadPool(4);
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile Api api;

    public void setApi(Api api) {
        this.api = api;
        cache.evictAll();
    }

    public void load(String system, GameItem game, ImageView view, int maxWidth) {
        String id = system + "/" + game.key + "@" + maxWidth;
        view.setTag(id);
        Bitmap cached = cache.get(id);
        view.setImageBitmap(cached);
        if (cached != null || !game.hasCover || api == null) {
            return;
        }
        Api current = api;
        pool.execute(() -> {
            Bitmap bitmap = null;
            try {
                byte[] bytes = current.cover(system, game.key);
                if (bytes != null) {
                    bitmap = decode(bytes, maxWidth);
                }
            } catch (Exception ignored) {
                // a missing cover just leaves the tile blank
            }
            if (bitmap != null) {
                cache.put(id, bitmap);
            }
            Bitmap result = bitmap;
            main.post(() -> {
                if (id.equals(view.getTag())) {
                    view.setImageBitmap(result);
                }
            });
        });
    }

    static Bitmap decode(byte[] bytes, int maxWidth) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = 1;
        while (bounds.outWidth / (options.inSampleSize * 2) >= maxWidth) {
            options.inSampleSize *= 2;
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
    }
}
