package com.tabgrinder.brucetrigger;

import org.json.*;

/**
 * Bounded stock optionsJSON snapshot. It describes menus, not a live framebuffer or tool output.
 */
final class RemoteMenu {
  private RemoteMenu() {}

  static boolean isRoot(String text) {
    if (text == null || text.length() > 2048) return false;
    try {
      JSONTokener tokener = new JSONTokener(text);
      Object root = tokener.nextValue();
      if (!(root instanceof JSONObject) || tokener.nextClean() != 0) return false;
      JSONObject o = (JSONObject) root;
      int w = integer(o, "width"), h = integer(o, "height"), a = integer(o, "active");
      String k = string(o, "menu"), t = string(o, "menu_title");
      if (w < 1
          || h < 1
          || w > 1024
          || h > 1024
          || (long) w * h > 1048576
          || !k.equals("main_menu")
          || !t.equals("Main Menu")) return false;
      JSONArray options = o.getJSONArray("options");
      if (options.length() < 1 || options.length() > 40 || a < 0 || a >= options.length())
        return false;
      for (int i = 0; i < options.length(); i++) {
        JSONObject item = options.getJSONObject(i);
        if (integer(item, "n") != i) return false;
        string(item, "label");
      }
      return true;
    } catch (JSONException | IllegalArgumentException ex) {
      return false;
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
