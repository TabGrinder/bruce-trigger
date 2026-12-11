package com.tabgrinder.brucetrigger;

import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.LruCache;
import java.io.IOException;
import java.io.InputStream;

final class CatalogArtwork {
  private final AssetManager assets;
  private final LruCache<String, Bitmap> cache =
      new LruCache<String, Bitmap>(1024 * 1024) {
        @Override
        protected int sizeOf(String path, Bitmap image) {
          return image.getAllocationByteCount();
        }
      };

  CatalogArtwork(AssetManager assets) {
    this.assets = assets;
  }

  Bitmap resolve(byte[] frame, int w, int h) {
    String key = ThemeRecord.key(frame, w, h);
    if (key == null) return null;
    try {
      String file = CompanionCatalog.load(assets).image(key, frame);
      if (file == null) return null;
      Bitmap prior = cache.get(file);
      if (prior != null) return prior;
      try (InputStream in = assets.open(file)) {
        Bitmap image = BitmapFactory.decodeStream(in);
        if (image == null || image.getWidth() != w || image.getHeight() != (w == 240 ? 105 : 140))
          return null;
        image.setDensity(Bitmap.DENSITY_NONE);
        cache.put(file, image);
        return image;
      }
    } catch (IOException | RuntimeException e) {
      return null;
    }
  }
}
