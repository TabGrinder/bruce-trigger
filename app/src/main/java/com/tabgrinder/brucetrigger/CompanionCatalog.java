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
            if (file.startsWith("menu/"))
              images.put(e.board + "/" + e.item + "/" + file, e.prefix + "/" + file);
          }
      }
    } catch (JSONException e) {
      throw new IOException("Cannot read the bundled catalog.", e);
    }
  }

  String image(String key) {
    return images.get(key);
  }
}
