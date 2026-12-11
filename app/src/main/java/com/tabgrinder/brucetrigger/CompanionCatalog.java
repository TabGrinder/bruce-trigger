package com.tabgrinder.brucetrigger;

import android.content.res.AssetManager;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

final class CompanionCatalog {
  static final class Entry {
    final String board, kind, title, group, item, prefix, controls;
    final List<String> files;

    Entry(JSONObject o) throws JSONException {
      controls = o.getString("controls");
      board = o.getString("board");
      kind = o.getString("kind");
      title = o.getString("title");
      group = o.getString("group");
      item = o.getString("item");
      prefix = o.getString("prefix");
      JSONArray arr = o.getJSONArray("files");
      ArrayList<String> names = new ArrayList<>();
      for (int i = 0; i < arr.length(); i++) names.add(arr.getString(i));
      files = Collections.unmodifiableList(names);
    }

    boolean theme() {
      return kind.equals("Themes");
    }

    String root() {
      return theme() ? "Themes" : "BruceJS";
    }

    String path() {
      return "/" + root() + "/" + group + "/" + item;
    }
  }

  final List<Entry> entries = new ArrayList<>();
  private final Map<String, String> images = new HashMap<>();
  // Non-PSRAM Bruce 1.17 sends at most 52 path bytes after its 12-byte DRAWIMAGE header.
  private final Map<String, String> shortPaths = new HashMap<>();
  private static CompanionCatalog instance;

  static synchronized CompanionCatalog load(AssetManager assets) throws IOException {
    if (instance == null) instance = new CompanionCatalog(assets);
    return instance;
  }

  private CompanionCatalog(AssetManager assets) throws IOException {
    try {
      JSONArray catalog =
          new JSONArray(
              new String(
                  CardFiles.bytes(assets.open("companion/catalog.json"), 65536),
                  StandardCharsets.UTF_8));
      for (int i = 0; i < catalog.length(); i++) {
        Entry e = new Entry(catalog.getJSONObject(i));
        entries.add(e);
        if (e.theme())
          for (String file : e.files) {
            if (!file.startsWith("menu/")) continue;
            String asset = e.prefix + "/" + file;
            images.put(e.board + "/" + e.item + "/" + file, asset);
            String installed = e.path() + "/" + file;
            if (installed.length() > 52) {
              String shortKey = e.board + installed.substring(0, 52);
              // A null value marks ambiguous prefixes, including future catalog additions.
              if (shortPaths.containsKey(shortKey)) shortPaths.put(shortKey, null);
              else shortPaths.put(shortKey, asset);
            }
          }
      }
    } catch (JSONException e) {
      throw new IOException("Cannot read the bundled catalog.", e);
    }
  }

  String image(String key, byte[] frame) {
    String full = images.get(key);
    if (full != null || frame.length != 64) return full;
    String board = key.substring(0, key.indexOf('/'));
    return shortPaths.get(board + new String(frame, 12, 52, StandardCharsets.US_ASCII));
  }
}
