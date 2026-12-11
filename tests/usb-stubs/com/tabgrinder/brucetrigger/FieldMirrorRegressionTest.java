package com.tabgrinder.brucetrigger;

import java.nio.charset.StandardCharsets;

public final class FieldMirrorRegressionTest {
  private static byte[] ascii(String s) {
    return s.getBytes(StandardCharsets.US_ASCII);
  }

  private static void check(boolean value) {
    if (!value) throw new AssertionError();
  }

  private static void reply(UsbSerialSession session, byte[] command, String reply, long now) {
    check(command != null);
    session.written(command.length, command.length, now);
    for (byte b : ascii(reply + "\r\n# ")) session.receive(new byte[] {b}, now + 1);
  }

  public static void main(String[] args) {
    UsbSerialSession s = new UsbSerialSession();
    s.open(0);
    reply(s, s.begin("info", 600), "Bruce v1603cf3\r\nDevice: Lilygo T-Embed CC1101", 601);
    check(s.verified && FirmwareCompatibility.menuRequired(s.version, s.board));
    check(s.beginProbe("0123456789abcdef", 900) == null);
    s.mirror.probeMirrorReady = true;
    check(s.beginMirror(true, "0123456789abcdef", 900) == null);
    String path = "/Themes/New Folder/theme.json";
    reply(s, s.beginThemeQuery(false, 1000), "themeFile = " + path, 1001);
    check(s.themeReplies == 1 && path.equals(s.themePath));
    byte[] hash = s.beginThemeQuery(true, 1100);
    check(new String(hash, StandardCharsets.US_ASCII).equals("md5 \"" + path + "\"\n"));
    reply(s, hash, "aabbccddeeff00112233445566778899", 1101);
    check(s.digestReplies == 1 && s.themeDigest.equals("aabbccddeeff00112233445566778899"));
    reply(s, s.beginMenuQuery(1300), "{\"active\":0}", 1301);
    check(s.menuReplies == 1 && s.menuJson.equals("{\"active\":0}"));
    check(s.begin("nav next", 1500) != null);
    s.open(2000);
    check(!s.verified && s.themeDigest == null && s.themePath == null && s.menuJson == null);
    reply(s, s.begin("info", 2700), "Bruce v1.17\r\nDevice: M5Stack Cardputer", 2701);
    reply(s, s.beginThemeQuery(false, 3000), "themeFile = ", 3001);
    check(s.verified && "".equals(s.themePath));
    check(!FirmwareCompatibility.useMenuDisplay(s.version, s.board, s.themePath));
    check(FirmwareCompatibility.useMenuDisplay("1603cf3", "LILYGO T-Embed CC1101 Plus", ""));
    check(FirmwareCompatibility.useMenuDisplay(s.version, s.board, path));
    check(FirmwareCompatibility.useMenuDisplay(s.version, s.board, null));
    for (String path2 :
        new String[] {
          "/a/../b/theme.json",
          "/a//b/theme.json",
          "/a/\"/theme.json",
          "/a/theme.json\n",
          "/secrets/key",
          "/x|y/theme.json"
        }) {
      reply(
          s,
          s.beginThemeQuery(false, 4000 + s.themeReplies * 150),
          "themeFile = " + path2.trim(),
          4001 + s.themeReplies * 150);
      check(!UsbSerialSession.validManifest(path2));
    }
    System.out.println(
        "PASS reported Cardputer/LilyGO identities, capture exclusion, metadata framing and session"
            + " isolation.");
  }
}
