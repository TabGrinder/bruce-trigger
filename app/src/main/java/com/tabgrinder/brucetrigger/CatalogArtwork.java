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
      return decode(file, w);
    } catch (IOException | RuntimeException e) {
      return null;
    }
  }

  Bitmap menuImage(RemoteMenu menu, String path, String digest) {
    String key = menu.artworkKey();
    if (key == null) return null;
    String board =
        menu.width == 240 && menu.height == 135
            ? "adv"
            : menu.width == 320 && menu.height == 170 ? "cc1101" : "";
    try {
      CompanionCatalog.Entry theme = CompanionCatalog.load(assets).theme(board, path, digest);
      if (theme == null || theme.menuImages == null) return null;
      String file = theme.menuImages.optString(key);
      if (file.isEmpty() || !theme.files.contains(file)) return null;
      return decode(theme.prefix + "/" + file, menu.width);
    } catch (IOException | RuntimeException e) {
      return null;
    }
  }

  private Bitmap decode(String file, int w) throws IOException {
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
  }
}
