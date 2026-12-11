package com.tabgrinder.brucetrigger;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.Bundle;
import java.nio.charset.StandardCharsets;

/** Device test of every indexed DRAWIMAGE path using Android's asset and bitmap decoders. */
public final class ContentInstrumentation extends Instrumentation {
  @Override
  public void onCreate(Bundle args) {
    super.onCreate(args);
    start();
  }

  @Override
  public void onStart() {
    Bundle result = new Bundle();
    try {
      Context context = getTargetContext();
      CompanionCatalog catalog = CompanionCatalog.load(context.getAssets());
      CatalogArtwork artwork = new CatalogArtwork(context.getAssets());
      int pictures = 0, shortRecords = 0;
      for (CompanionCatalog.Entry e : catalog.entries) {
        if (!e.theme()) continue;
        boolean adv = e.board.equals("adv");
        int width = adv ? 240 : 320, height = adv ? 135 : 170;
        for (String leaf : e.files) {
          if (!leaf.startsWith("menu/")) continue;
          byte[] path = (e.path() + "/" + leaf).getBytes(StandardCharsets.US_ASCII);
          byte[] record = new byte[12 + path.length];
          record[0] = (byte) 170;
          record[1] = (byte) record.length;
          record[2] = 18;
          record[8] = 1;
          System.arraycopy(path, 0, record, 12, path.length);
          Bitmap bitmap = artwork.resolve(record, width, height);
          if (bitmap == null || bitmap.getWidth() != width || bitmap.getHeight() != height - 30)
            throw new AssertionError(e.path() + "/" + leaf);
          if (artwork.resolve(record, adv ? 320 : 240, adv ? 170 : 135) != null)
            throw new AssertionError("Wrong profile resolved");
          if (record.length > 64) {
            byte[] clipped = java.util.Arrays.copyOf(record, 64);
            clipped[1] = 64;
            if (artwork.resolve(clipped, width, height) != bitmap)
              throw new AssertionError("Truncated canonical path");
            clipped[13] = 'X';
            if (artwork.resolve(clipped, width, height) != null)
              throw new AssertionError("Unknown truncated parent");
            shortRecords++;
          }
          pictures++;
        }
      }
      if (pictures != 352 || shortRecords != 10 || catalog.entries.size() != 41)
        throw new AssertionError("Incomplete catalog");
      result.putString(
          "stream",
          "41 catalog entries, 352 Android menu images and 10 clipped canonical paths passed.\n");
      finish(Activity.RESULT_OK, result);
    } catch (Throwable failure) {
      result.putString("stream", android.util.Log.getStackTraceString(failure));
      finish(Activity.RESULT_CANCELED, result);
    }
  }
}
