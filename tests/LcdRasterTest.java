package com.tabgrinder.brucetrigger;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.Arrays;

/** Compares Java LCD pixels with separately compiled pinned upstream C++ output. */
public final class LcdRasterTest {
  private static int fixtures;

  public static void main(String[] args) throws Exception {
    String fixturePath = args.length == 0 ? "tests/fixtures/lcd-raster.csv" : args[0];
    for (String row : Files.readAllLines(Paths.get(fixturePath))) {
      if (row.startsWith("#") || row.isEmpty()) continue;
      String[] fields = row.split(",");
      int[] n = new int[9];
      for (int i = 0; i < n.length; i++) n[i] = Integer.parseInt(fields[i]);
      byte[] pixels = new byte[n[0] * n[1]];
      final int[] rectangles = {0};
      LcdRaster.Sink sink =
          (left, top, right, bottom) -> {
            if (left < 0
                || top < 0
                || right > n[0]
                || bottom > n[1]
                || right <= left
                || bottom <= top) throw new AssertionError("Output escaped the panel");
            rectangles[0]++;
            for (int y = top; y < bottom; y++)
              Arrays.fill(pixels, y * n[0] + left, y * n[0] + right, (byte) 1);
          };
      if (n[2] == 1) LcdRaster.rectangle(n[3], n[4], n[5], n[6], n[0], n[1], sink);
      if (n[2] == 11) LcdRaster.line(n[3], n[4], n[5], n[6], n[0], n[1], sink);
      if (n[2] == 8) LcdRaster.triangle(n[3], n[4], n[5], n[6], n[7], n[8], n[0], n[1], sink);
      if (n[2] == 7) {
        LcdRaster.line(n[3], n[4], n[5], n[6], n[0], n[1], sink);
        LcdRaster.line(n[5], n[6], n[7], n[8], n[0], n[1], sink);
        LcdRaster.line(n[7], n[8], n[3], n[4], n[0], n[1], sink);
      }
      StringBuilder hash = new StringBuilder();
      for (byte value : MessageDigest.getInstance("SHA-256").digest(pixels))
        hash.append(String.format(java.util.Locale.ROOT, "%02x", value & 255));
      if (!fields[9].equals(hash.toString()))
        throw new AssertionError("C++ pixel mismatch: " + row);
      if (rectangles[0] > Math.max(n[0], n[1]) * 3)
        throw new AssertionError("Off-screen input caused unbounded output");
      fixtures++;
    }
    if (fixtures != 952) throw new AssertionError("Missing upstream fixtures: " + fixtures);
    final int[] operations = {0};
    LcdRaster.Sink bounded = (left, top, right, bottom) -> operations[0]++;
    LcdRaster.triangle(-32768, -32768, 32767, -32768, 0, 32767, 240, 135, bounded);
    if (operations[0] > 135) throw new AssertionError("Triangle traversed off-screen rows");
    LcdRaster.Sink unexpected =
        (left, top, right, bottom) -> {
          throw new AssertionError("Empty shape wrote a pixel");
        };
    LcdRaster.fill(0, 0, 0, 20, 240, 135, unexpected);
    LcdRaster.fill(-32768, -32768, 1, 1, 240, 135, unexpected);
    LcdRaster.rectangle(0, 0, 20, 0, 240, 135, unexpected);
    System.out.println(
        "PASS " + fixtures + " independent upstream C++ pixel fixtures and clipping bounds");
  }
}
