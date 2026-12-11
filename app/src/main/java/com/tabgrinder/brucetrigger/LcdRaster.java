package com.tabgrinder.brucetrigger;

/**
 * Integer LCD raster rules for one-pixel lines, rectangles and triangles.
 *
 * Coordinates are signed 16-bit wire values. The rules follow the TFT_eSPI
 * primitives in Bruce 1603cf3; unlike Canvas strokes, both line endpoints are
 * pixels and a width of one draws one column. Clipping preserves the original
 * Bresenham phase and bounds line work by the visible major axis, not the
 * distance to an off-screen endpoint. Triangle work is bounded by panel rows.
 * Reference: BruceDevices/firmware, lib/TFT_eSPI/TFT_eSPI.cpp.
 */
final class LcdRaster {
  interface Sink {
    void rectangle(int left, int top, int right, int bottom);
  }

  private LcdRaster() {}

  static void fill(int x, int y, int w, int h, int panelWidth, int panelHeight, Sink sink) {
    if (w <= 0 || h <= 0) return;
    int left = Math.max(0, x), top = Math.max(0, y);
    int right = (int) Math.min(panelWidth, (long) x + w);
    int bottom = (int) Math.min(panelHeight, (long) y + h);
    if (left < right && top < bottom) sink.rectangle(left, top, right, bottom);
  }

  static void rectangle(int x, int y, int w, int h, int panelWidth, int panelHeight,
      Sink sink) {
    if (w <= 0 || h <= 0) return;
    fill(x, y, w, 1, panelWidth, panelHeight, sink);
    if (h > 1) fill(x, y + h - 1, w, 1, panelWidth, panelHeight, sink);
    if (h > 2) {
      fill(x, y + 1, 1, h - 2, panelWidth, panelHeight, sink);
      if (w > 1) fill(x + w - 1, y + 1, 1, h - 2, panelWidth, panelHeight, sink);
    }
  }

  static void line(int x0, int y0, int x1, int y1, int panelWidth, int panelHeight,
      Sink sink) {
    boolean steep = Math.abs(y1 - y0) > Math.abs(x1 - x0);
    if (steep) {
      int swap = x0; x0 = y0; y0 = swap;
      swap = x1; x1 = y1; y1 = swap;
    }
    if (x0 > x1) {
      int swap = x0; x0 = x1; x1 = swap;
      swap = y0; y0 = y1; y1 = swap;
    }
    int first = Math.max(0, x0);
    int last = Math.min((steep ? panelHeight : panelWidth) - 1, x1);
    if (first > last) return;
    int dx = x1 - x0, dy = Math.abs(y1 - y0), direction = y0 < y1 ? 1 : -1;
    if (dx == 0) {
      if (steep) fill(y0, first, 1, 1, panelWidth, panelHeight, sink);
      else fill(first, y0, 1, 1, panelWidth, panelHeight, sink);
      return;
    }
    // Advance to the first visible major coordinate analytically. Rounding
    // matches err < 0 (rather than <= 0) in the stock integer rasterizer.
    long skipped = (long) first - x0;
    long advances = (skipped * dy + (dx - 1L) / 2) / dx;
    int minor = y0 + direction * (int) advances;
    long error = (dx >> 1) - skipped * dy + advances * dx;
    int runStart = first;
    for (int major = first; major <= last; major++) {
      error -= dy;
      if (error < 0 || major == last) {
        int length = major - runStart + 1;
        if (steep) fill(minor, runStart, 1, length, panelWidth, panelHeight, sink);
        else fill(runStart, minor, length, 1, panelWidth, panelHeight, sink);
        runStart = major + 1;
        minor += direction;
        error += dx;
      }
    }
  }

  static void triangle(int x0, int y0, int x1, int y1, int x2, int y2,
      int panelWidth, int panelHeight, Sink sink) {
    if (y0 > y1) {
      int swap = y0; y0 = y1; y1 = swap;
      swap = x0; x0 = x1; x1 = swap;
    }
    if (y1 > y2) {
      int swap = y1; y1 = y2; y2 = swap;
      swap = x1; x1 = x2; x2 = swap;
    }
    if (y0 > y1) {
      int swap = y0; y0 = y1; y1 = swap;
      swap = x0; x0 = x1; x1 = swap;
    }
    if (y0 == y2) {
      int left = Math.min(x0, Math.min(x1, x2));
      int right = Math.max(x0, Math.max(x1, x2));
      fill(left, y0, right - left + 1, 1, panelWidth, panelHeight, sink);
      return;
    }
    int first = Math.max(y0, 0), last = Math.min(y2, panelHeight - 1);
    for (int y = first; y <= last; y++) {
      int a;
      if (y < y1 || y1 == y2) {
        a = x0 + (int) (((long) x1 - x0) * (y - y0) / (y1 - y0));
      } else {
        a = x1 + (int) (((long) x2 - x1) * (y - y1) / (y2 - y1));
      }
      int b = x0 + (int) (((long) x2 - x0) * (y - y0) / (y2 - y0));
      fill(Math.min(a, b), y, Math.abs(b - a) + 1, 1, panelWidth, panelHeight, sink);
    }
  }
}
