package com.tabgrinder.brucetrigger;

import java.nio.charset.StandardCharsets;

/** Host simulations: version-independent identity and USB session safety. */
public final class FirmwareVariantRegressionTest {
  private static int count = 0;

  private static void check(boolean v, String msg) {
    count++;
    if (!v) throw new AssertionError(msg);
  }

  private static UsbSerialSession session(String banner, String board) {
    UsbSerialSession s = new UsbSerialSession();
    s.open(0);
    byte[] b = s.begin("info", 600);
    check(b != null, "read-only info sent");
    s.written(b.length, b.length, 601);
    s.receive((banner + "\nDevice: " + board + "\n# ").getBytes(StandardCharsets.US_ASCII), 602);
    return s;
  }

  public static void main(String[] args) {
    for (String banner :
        new String[] {
          "Bruce v1.16.1",
          "Bruce v1.17",
          "Bruce vb8207a0",
          "Bruce 1.17-beta",
          "Bruce beta 2026-11-19",
          "Bruce custom-fork/a1b2c3d",
          "Bruce v2.0.0-rc1",
          "BRUCE v1.17",
          "Bruce nightly #51",
          "Bruce variant",
          "Bruce very-old",
          "Bruce"
        }) {
      String v = FirmwareCompatibility.parseBruceVersionLine(banner);
      check(v != null, "parse valid Bruce banner: " + banner);
      if (banner.equals("Bruce variant")) check(v.equals("variant"), "v in word is not stripped");
      if (banner.equals("Bruce very-old")) check(v.equals("very-old"), "variant label preserved");
      UsbSerialSession x = session(banner, "M5Stack Cardputer ADV");
      check(x.verified, "Cardputer navigation identity independent of firmware release: " + banner);
      check(x.begin("nav next", 900) != null, "nav allowed for " + banner);
      check(
          x.beginMirror(true, "0123456789abcdef", 900) == null,
          "capture cannot overlap a pending navigation write: " + banner);
      check(
          x.beginProbe("0123456789abcdef", 900) == null,
          "probe cannot overlap a pending navigation write");
      UsbSerialSession idle = session(banner, "M5Stack Cardputer ADV");
      check(
          idle.beginProbe("0123456789abcdef", 900) != null,
          "an idle recognized Cardputer can negotiate capabilities independent of its version"
              + " label");
    }
    for (String banner :
        new String[] {"Bruce vb8207a0", "Bruce custom-fork/a1b2c3d", "Bruce v0.9.0"}) {
      UsbSerialSession x = session(banner, "LILYGO T-Embed CC1101 Plus");
      check(x.verified, "TEmbed version independent: " + banner);
      check(
          FirmwareCompatibility.supportsIdentity(x.version, x.board),
          "existing bridge identity preserved");
      check(
          x.beginMirror(true, "0123456789abcdef", 900) == null,
          "mirror still requires capability probe; no automatic capture");
    }
    for (String banner :
        new String[] {
          "SomeOtherFirmware v1.17",
          "Bruce v1.17\u001b[31m",
          "Bruce " + new String(new char[90]).replace('\0', 'A'),
          "Bruce|evil",
          "Brucesomething 1.17",
          "# Bruce v1.17"
        }) {
      check(
          FirmwareCompatibility.parseBruceVersionLine(banner) == null,
          "reject false/unbounded banner");
    }
    for (String banner : new String[] {"Bruce !!!", "Bruce ---", "Bruce ???", "Bruce ~~"}) {
      check(
          FirmwareCompatibility.parseBruceVersionLine(banner) == null,
          "punctuation-only firmware banner rejected: " + banner);
      UsbSerialSession bad = session(banner, "M5Stack Cardputer ADV");
      check(
          !bad.verified && bad.stage == UsbSerialSession.Stage.BLOCKED,
          "punctuation-only firmware identity does not unlock navigation");
    }
    for (String b :
        new String[] {"Device: fake", "M5StickC Plus2", "ESP32 board", "M5Stack Other"}) {
      UsbSerialSession s = session("Bruce v1.17", b);
      check(!s.verified, "unreviewed board stays blocked: " + b);
    }
    for (String twoLines :
        new String[] {
          "Bruce v1.17\nBruce vb8207a0\nDevice: Cardputer\n# ",
          "Bruce v1.17\nDevice: Cardputer\nDevice: T-Deck\n# "
        }) {
      UsbSerialSession s = new UsbSerialSession();
      s.open(0);
      byte[] b = s.begin("info", 600);
      s.written(b.length, b.length, 601);
      s.receive(twoLines.getBytes(StandardCharsets.US_ASCII), 602);
      check(
          !s.verified && s.stage == UsbSerialSession.Stage.BLOCKED,
          "conflicting identities rejected");
    }
    for (String b :
        new String[] {
          "M5Stack Cardputer",
          "M5Stack Cardputer ADV",
          "LILYGO T-Deck",
          "LILYGO T-Deck Pro",
          "M5Stack CoreS3",
          "M5Stack CoreS3 SE",
          "LILYGO T-Embed CC1101"
        }) {
      UsbSerialSession s = session("Bruce custom-branch/nightly", b);
      check(s.verified, "reviewed family navigation: " + b);
    }
    System.out.println(
        "PASS " + count + " firmware variants and safe capability gates (host simulations)");
  }
}
