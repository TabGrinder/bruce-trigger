package com.tabgrinder.brucetrigger;

public final class MirrorViewportTest {
  private static int checks;

  private static void check(boolean result, String message) {
    checks++;
    if (!result) throw new AssertionError(message);
  }

  public static void main(String[] args) {
    MirrorViewport viewport = new MirrorViewport();
    check(viewport.fit(240, 135, 721, 405, 0, 0, 0, 0, MirrorSampling.AUTO), "Cardputer fits");
    check(
        viewport.scale == 3
            && viewport.left == 0
            && viewport.top == 0
            && viewport.right == 720
            && viewport.bottom == 405
            && !viewport.filtered,
        "odd horizontal margin leaves the integer pixel grid aligned");
    check(viewport.fit(320, 170, 960, 511, 0, 0, 0, 0, MirrorSampling.AUTO), "LILYGO fits");
    check(
        viewport.scale == 3 && viewport.top == 0 && viewport.bottom == 510 && !viewport.filtered,
        "odd vertical margin leaves the integer pixel grid aligned");
    viewport.fit(240, 135, 1080, 600, 0, 0, 0, 0, MirrorSampling.CRISP);
    check(
        viewport.scale == 4 && viewport.left == 60 && viewport.top == 30 && !viewport.filtered,
        "crisp mode chooses largest full source-pixel blocks");
    viewport.fit(240, 135, 1080, 600, 0, 0, 0, 0, MirrorSampling.AUTO);
    check(viewport.filtered && viewport.scale > 4, "auto uses the available area");
    viewport.fit(240, 135, 120, 80, 0, 0, 0, 0, MirrorSampling.CRISP);
    check(viewport.scale == 0.5f && viewport.filtered, "small view reduces without clipping");
    viewport.fit(320, 170, 640, 340, 0, 0, 0, 0, MirrorSampling.SMOOTH);
    check(viewport.filtered, "smooth is an explicit user choice");
    for (int[] source : new int[][] {{240, 135}, {320, 170}, {135, 240}, {170, 320}}) {
      for (int w : new int[] {1, 80, 239, 240, 320, 480, 719, 720, 1080, 1441, 2560}) {
        for (int h : new int[] {1, 80, 134, 135, 170, 270, 405, 800, 1440}) {
          for (int mode = 0; mode < 3; mode++) {
            int px = w > 10 ? 3 : 0, py = h > 10 ? 2 : 0;
            check(viewport.fit(source[0], source[1], w, h, px, py, px, py, mode), "valid viewport");
            check(
                viewport.left >= px - 0.001
                    && viewport.top >= py - 0.001
                    && viewport.right <= w - px + 0.001
                    && viewport.bottom <= h - py + 0.001,
                "no crop or padding overlap");
            double ratio = (viewport.right - viewport.left) / (viewport.bottom - viewport.top);
            check(
                Math.abs(ratio - source[0] / (double) source[1]) < 0.002, "preserves aspect ratio");
            if (!viewport.filtered) {
              check(
                  viewport.scale == Math.floor(viewport.scale) && viewport.scale >= 1,
                  "unfiltered mode has whole pixel blocks");
              check(
                  viewport.left == Math.floor(viewport.left)
                      && viewport.top == Math.floor(viewport.top),
                  "unfiltered origin lies on destination pixel boundaries");
            }
          }
        }
      }
    }
    check(!viewport.fit(0, 135, 1080, 600, 0, 0, 0, 0, 0), "no missing-source division");
    check(!viewport.fit(240, 135, 0, 600, 0, 0, 0, 0, 0), "no zero-size drawing");
    check(!viewport.fit(240, 135, 10, 10, 5, 5, 5, 5, 0), "empty padded region");
    check(viewport.scale == 0 && !viewport.filtered, "failed fits clear old state");
    viewport.fit(240, 135, 720, 405, 0, 0, 0, 0, 123);
    check(!viewport.filtered && viewport.scale == 3, "unknown persisted mode falls back to auto");
    System.out.println("PASS " + checks + " viewport layout and sampling assertions");
  }
}
