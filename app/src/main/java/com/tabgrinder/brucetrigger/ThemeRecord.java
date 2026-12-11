package com.tabgrinder.brucetrigger;

import java.nio.charset.StandardCharsets;

/** Maps firmware DRAWIMAGE metadata to a catalog lookup key, never to device storage. */
final class ThemeRecord {
  static String key(byte[] record, int w, int h) {
    if (!FrameValidator.valid(record)
        || record[2] != 18
        || record.length > 128
        || FrameDecoder.u16(record, 7) > 1
        || (record[11] != 0 && record[11] != 2)) return null;
    String board;
    if (w == 240 && h == 135) board = "adv";
    else if (w == 320 && h == 170) board = "cc1101";
    else return null;
    String path = new String(record, 12, record.length - 12, StandardCharsets.US_ASCII);
    if (!path.startsWith("/") || path.contains("//")) return null;
    String[] parts = path.substring(1).split("/", -1);
    if (parts.length < 3) return null;
    for (String part : parts)
      if (part.isEmpty()
          || part.equals(".")
          || part.equals("..")
          || !part.matches("[A-Za-z0-9_. -]+")) return null;
    int p = parts.length - 3;
    return board + "/" + parts[p] + "/" + parts[p + 1] + "/" + parts[p + 2];
  }
}
