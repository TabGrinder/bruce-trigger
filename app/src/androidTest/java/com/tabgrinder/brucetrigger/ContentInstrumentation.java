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
      int pictures = 0, shortRecords = 0, metadataImages = 0;
      String[] labels = {
        "WiFi",
        "BLE",
        "RF",
        "NRF24",
        "LoRa",
        "FM",
        "IR",
        "Ethernet",
        "GPS",
        "RFID",
        "Files",
        "JS Interpreter",
        "Clock",
        "Others",
        "Wire Tools",
        "Config"
      };
      for (CompanionCatalog.Entry e : catalog.entries) {
        if (!e.theme()) continue;
        boolean adv = e.board.equals("adv");
        int width = adv ? 240 : 320, height = adv ? 135 : 170;
        for (String label : labels) {
          RemoteMenu menu = RemoteMenu.parse(snapshot(width, height, label, 0));
          String renamed = "/Themes/renamed folder/theme.json";
          Bitmap expected = artwork.menuImage(menu, e.path() + "/theme.json", null);
          if (expected == null
              || artwork.menuImage(menu, renamed, e.manifestMd5) != expected
              || artwork.menuImage(menu, renamed, null) != null
              || artwork.menuImage(
                      menu, e.path() + "/theme.json", "00000000000000000000000000000000")
                  != null)
            throw new AssertionError("Manifest/menu selection " + e.item + "/" + label);

          String source = e.prefix + "/" + e.menuImages.getString(menu.artworkKey());
          try (java.io.InputStream in = context.getAssets().open(source)) {
            Bitmap original = android.graphics.BitmapFactory.decodeStream(in);
            if (!original.sameAs(expected)) throw new AssertionError(source);
          }
          metadataImages++;
        }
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
      java.util.concurrent.atomic.AtomicReference<Throwable> uiFailure =
          new java.util.concurrent.atomic.AtomicReference<>();
      runOnMainSync(
          () -> {
            try {
              checkMenuPixels(context, artwork);
            } catch (Throwable error) {
              uiFailure.set(error);
            }
          });
      if (uiFailure.get() != null) throw new AssertionError(uiFailure.get());
      if (metadataImages != 352
          || pictures != 352
          || shortRecords != 10
          || catalog.entries.size() != 41) throw new AssertionError("Incomplete catalog");
      result.putString(
          "stream",
          "352 native images, 352 menu selections, 10 clipped paths, actual View WiFi/BLE pixel,"
              + " unknown-theme and disconnect checks passed.\n");
      finish(Activity.RESULT_OK, result);
    } catch (Throwable failure) {
      result.putString("stream", android.util.Log.getStackTraceString(failure));
      finish(Activity.RESULT_CANCELED, result);
    }
  }

  private static String snapshot(int w, int h, String label, int active) {
    return "{\"width\":"
        + w
        + ",\"height\":"
        + h
        + ",\"active\":"
        + active
        + ",\"menu\":\"main_menu\",\"menu_title\":\"Main Menu\",\"options\":[{\"n\":0,\"label\":\""
        + label
        + "\"}]}";
  }

  private static Bitmap pixels(MirrorView view) {
    view.layout(0, 0, 240, 135);
    Bitmap target = Bitmap.createBitmap(240, 135, Bitmap.Config.ARGB_8888);
    view.draw(new android.graphics.Canvas(target));
    return target;
  }

  private static void checkMenuPixels(Context context, CatalogArtwork art) {
    RemoteMenu wifi = RemoteMenu.parse(snapshot(240, 135, "WiFi", 0));
    RemoteMenu ble = RemoteMenu.parse(snapshot(240, 135, "BLE", 0));
    if (RemoteMenu.parse(snapshot(240, 135, "WiFi", 1)) != null)
      throw new AssertionError("Bad active index");
    MirrorView view = new MirrorView(context);
    String file = "/Themes/02_halo/theme.json";
    view.showMenu(wifi, file, null, "");
    Bitmap a = pixels(view);
    Bitmap expected = art.menuImage(wifi, file, null);
    for (int y = 10; y < 90; y += 10)
      for (int x = 10; x < 230; x += 10)
        if (expected.getPixel(x, y) != a.getPixel(x, y + 28))
          throw new AssertionError("ADV WiFi scene pixels");
    view.showMenu(ble, file, null, "");
    if (a.sameAs(pixels(view))) throw new AssertionError("Selection did not change the display");
    view.showMenu(wifi, "/unknown/theme.json", null, "");
    Bitmap fallback = pixels(view);
    if (!"Menu labels".equals(view.menuArtworkStatus())
        || fallback.getPixel(215, 30) == android.graphics.Color.BLACK)
      throw new AssertionError("Unknown artwork must show the selected menu");
    view.clearScreen();
    if (fallback.sameAs(pixels(view))) throw new AssertionError("Stale selection after disconnect");
  }
}
