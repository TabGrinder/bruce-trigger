package com.tabgrinder.brucetrigger;

import java.util.Locale;

/**
 * Identity and board policy for a USB-only companion application. Firmware release labels are
 * descriptive, NOT an allowlist or capabilities. A serial response is self-reported; it is not
 * cryptographic authentication.
 */
final class FirmwareCompatibility {
  private FirmwareCompatibility() {}

  /** Bounded printable label, not a version-number parser. Allows hashes, dates and forks. */
  static boolean validVersion(String label) {
    if (label == null || label.length() < 1 || label.length() > 72) return false;
    if (label.equalsIgnoreCase("unknown") || label.equalsIgnoreCase("none")) return false;
    if (label.charAt(0) == ' ' || label.charAt(label.length() - 1) == ' ') return false;
    // Avoid accepting a punctuation-only banner ("Bruce !!!") as a version.
    // Version names may be arbitrary, but they must still contain identifying text.
    boolean hasIdentifier = false;
    for (int i = 0; i < label.length(); i++) {
      char c = label.charAt(i);
      if (c < 0x20 || c > 0x7e || c == '\\' || c == '|' || c == '<' || c == '>') return false;
      if ((c >= '0' && c <= '9') || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z'))
        hasIdentifier = true;
    }
    return hasIdentifier;
  }

  /**
   * Accept old, stable, beta and named Bruce version strings (e.g. Bruce v1.17, Bruce vb8207a0,
   * Bruce beta 2026-11-19, Bruce custom-fork/a1b2c3d). Reject unrelated serial banners, ANSI codes
   * and overlong responses. An exact 'Bruce' banner is an unversioned candidate, not proof of
   * support.
   */
  static String parseBruceVersionLine(String line) {
    if (line == null || line.length() > 80) return null;
    if (line.equalsIgnoreCase("Bruce")) return "unreported";
    if (!line.regionMatches(true, 0, "Bruce ", 0, 6)) return null;
    String label = line.substring(6).trim();
    if (label.length() > 1
        && label.charAt(0) == 'v'
        && (Character.isDigit(label.charAt(1)) || looksLikeHash(label.substring(1)))) {
      label = label.substring(1);
    }
    return validVersion(label) ? label : null;
  }

  private static boolean looksLikeHash(String value) {
    if (value.length() < 7 || value.length() > 40) return false;
    for (int i = 0; i < value.length(); i++) {
      char c = value.charAt(i);
      if (!(c >= '0' && c <= '9' || c >= 'a' && c <= 'f' || c >= 'A' && c <= 'F')) return false;
    }
    return true;
  }

  private static String boardKey(String board) {
    if (board == null || board.length() > 96) return "";
    // Never treat arbitrary USB class names, untrusted delimiters or control
    // characters as firmware board identities.
    if (!board.matches("[A-Za-z0-9 ._+\\-]{1,96}")) return "";
    return board.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
  }

  /** T-Embed native drawing profiles. */
  static boolean supportsIdentity(String version, String board) {
    if (!validVersion(version)) return false;
    String b = boardKey(board);
    return b.equals("lilygotembedcc1101") || b.equals("lilygotembedcc1101plus");
  }

  // Field report: this T-Embed build rebooted in display start before producing geometry.
  static boolean menuRequired(String version, String board) {
    if (!supportsIdentity(version, board)) return false;
    String revision = "1603cf3c6d3472dfe4bf5af7f0dd2abdf82bcac7";
    return version.length() >= 7 && revision.startsWith(version.toLowerCase(Locale.ROOT));
  }

  static boolean useMenuDisplay(String version, String board, String themePath) {
    return menuRequired(version, board) || themePath == null || !themePath.isEmpty();
  }

  /** Cardputer native drawing requires runtime capability checks. */
  static boolean cardputerMirrorCandidate(String version, String board) {
    if (!validVersion(version)) return false;
    switch (boardKey(board)) {
      case "m5stackcardputer":
      case "m5stackcardputerv11":
      case "m5stackcardputeradv":
      case "m5stackcardputeradvance":
      case "cardputer":
      case "cardputerv11":
      case "cardputeradv":
      case "cardputeradvance":
        return true;
      default:
        return false;
    }
  }

  /** Navigation is a separate capability from the restricted drawing bridge. */
  static boolean supportsNavigationIdentity(String version, String board) {
    if (!validVersion(version)) return false;
    String b = boardKey(board);
    if (supportsIdentity(version, board)) return true;
    switch (b) {
      case "m5stackcardputer":
      case "m5stackcardputerv11":
      case "m5stackcardputeradv":
      case "m5stackcardputeradvance":
      case "cardputer":
      case "cardputerv11":
      case "cardputeradv":
      case "cardputeradvance":
      case "lilygotdeck":
      case "lilygotdeckpro":
      case "lilygotdeckplus":
      case "tdeck":
      case "tdeckpro":
      case "tdeckplus":
      case "m5stackcores3":
      case "m5stackcores3se":
      case "cores3":
      case "cores3se":
        return true;
      default:
        return false;
    }
  }
}
