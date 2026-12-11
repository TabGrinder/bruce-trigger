package com.tabgrinder.brucetrigger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** The disk representation used by Pocket Buffer's editor.js. */
final class PocketDocument {
  static final int MAX_DISK = 631;
  final String text;
  final boolean crlf;

  private PocketDocument(String text, boolean crlf) {
    this.text = text;
    this.crlf = crlf;
  }

  static PocketDocument read(byte[] bytes) throws IOException {
    if (bytes.length > MAX_DISK) throw new IOException("File exceeds 631 disk bytes.");
    StringBuilder text = new StringBuilder();
    int lines = 1, column = 0;
    boolean lf = false, crlf = false;
    for (int i = 0; i < bytes.length; i++) {
      int c = bytes[i] & 255;
      if (c == 13 && i + 1 < bytes.length && bytes[i + 1] == 10) {
        i++;
        c = 10;
        crlf = true;
      } else if (c == 10) lf = true;
      if (c == 10) {
        lines++;
        column = 0;
      } else if (c == 9 || (c >= 32 && c <= 126)) column++;
      else
        throw new IOException("Only printable ASCII, tabs and uniform LF or CRLF are supported.");
      text.append((char) c);
      if (lines > 120 || column > 160 || text.length() > 512 || (lf && crlf))
        throw new IOException("Mixed newlines or Pocket Buffer document limits exceeded.");
    }
    return new PocketDocument(text.toString(), crlf);
  }

  static byte[] encode(String text, boolean crlf) throws IOException {
    if (text.length() > 512
        || text.indexOf('\r') >= 0
        || !StandardCharsets.US_ASCII.newEncoder().canEncode(text))
      throw new IOException("Use up to 512 ASCII characters with logical newlines.");
    byte[] data = (crlf ? text.replace("\n", "\r\n") : text).getBytes(StandardCharsets.US_ASCII);
    read(data);
    return data;
  }

  static void checkName(String name) throws IOException {
    String low = name.toLowerCase(Locale.ROOT);
    if (name.isEmpty()
        || name.length() + "/Notes/".length() > 90
        || name.endsWith(".")
        || name.endsWith(" ")
        || low.endsWith(".tmp")
        || low.endsWith(".bak")
        || low.equals("nano.bjs"))
      throw new IOException("Invalid or reserved Pocket Buffer filename.");
    for (int i = 0; i < name.length(); i++) {
      char c = name.charAt(i);
      if (c < 32 || c > 126 || "/\\:*?\"<>|~".indexOf(c) >= 0)
        throw new IOException("Use a single printable ASCII filename.");
    }
  }
}
