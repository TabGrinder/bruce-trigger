package com.tabgrinder.brucetrigger;

import org.json.*;

/**
 * Bounded stock optionsJSON snapshot. It describes menus, not a live framebuffer or tool output.
 */
final class RemoteMenu {
  final int width, height, active;
  final String type, title;
  final String[] labels;

  private RemoteMenu(int w, int h, int a, String k, String t, String[] labels) {
    width = w;
    height = h;
    active = a;
    type = k;
    title = t;
    this.labels = labels;
  }

  boolean root() {
    return type.equals("main_menu") && title.equals("Main Menu");
  }

  String artworkKey() {
    if (!root()) return null;
    String name = labels[active].toLowerCase(java.util.Locale.ROOT);
    if (name.equals("js interpreter")) return "interpreter";
    if (name.equals("wire tools")) return "wire";
    if (name.equals("nrf24")) return "nrf";
    return name;
  }

  static boolean isRoot(String text) {
    RemoteMenu result = parse(text);
    return result != null && result.root();
  }

  static RemoteMenu parse(String text) {
    if (text == null || text.length() > 2048) return null;
    try {
      JSONTokener tokener = new JSONTokener(text);
      Object root = tokener.nextValue();
      if (!(root instanceof JSONObject) || tokener.nextClean() != 0) return null;
      JSONObject o = (JSONObject) root;
      int w = integer(o, "width"), h = integer(o, "height"), a = integer(o, "active");
      String k = string(o, "menu"), t = string(o, "menu_title");
      if (w < 1
          || h < 1
          || w > 1024
          || h > 1024
          || (long) w * h > 1048576
          || !(k.equals("main_menu") || k.equals("sub_menu") || k.equals("regular_menu")))
        return null;
      JSONArray options = o.getJSONArray("options");
      if (options.length() < 1 || options.length() > 40 || a < 0 || a >= options.length())
        return null;
      String[] labels = new String[options.length()];
      for (int i = 0; i < options.length(); i++) {
        JSONObject item = options.getJSONObject(i);
        if (integer(item, "n") != i) return null;
        labels[i] = string(item, "label");
      }
      return new RemoteMenu(w, h, a, k, t, labels);
    } catch (JSONException | IllegalArgumentException ex) {
      return null;
    }
  }

  private static int integer(JSONObject o, String name) throws JSONException {
    Object value = o.get(name);
    if (!(value instanceof Integer)) throw new IllegalArgumentException("Integer required");
    return (Integer) value;
  }

  private static String string(JSONObject o, String name) throws JSONException {
    Object v = o.get(name);
    if (!(v instanceof String)) throw new IllegalArgumentException("Text required");
    String s = (String) v;
    if (s.length() > 80) throw new IllegalArgumentException("Text too long");
    for (int i = 0; i < s.length(); i++)
      if (s.charAt(i) < 32 || s.charAt(i) == 127)
        throw new IllegalArgumentException("Control character");
    return s;
  }
}
