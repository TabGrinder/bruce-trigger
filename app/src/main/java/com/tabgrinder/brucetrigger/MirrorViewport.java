package com.tabgrinder.brucetrigger;

/** Fits native pixels inside a view without cropping or changing the source bitmap. */
final class MirrorViewport {
  float left, top, right, bottom, scale;
  boolean filtered;

  boolean fit(
      int sourceWidth,
      int sourceHeight,
      int viewWidth,
      int viewHeight,
      int paddingLeft,
      int paddingTop,
      int paddingRight,
      int paddingBottom,
      int mode) {
    left = top = right = bottom = scale = 0;
    filtered = false;
    if (sourceWidth < 1 || sourceHeight < 1 || viewWidth < 1 || viewHeight < 1) return false;
    int x = Math.max(0, paddingLeft), y = Math.max(0, paddingTop);
    long width = (long) viewWidth - x - Math.max(0, paddingRight);
    long height = (long) viewHeight - y - Math.max(0, paddingBottom);
    if (width < 1 || height < 1) return false;
    double fit = Math.min(width / (double) sourceWidth, height / (double) sourceHeight);
    mode = MirrorSampling.validMode(mode);
    if (mode == MirrorSampling.CRISP && fit >= 1) fit = Math.floor(fit);
    double drawnWidth = sourceWidth * fit, drawnHeight = sourceHeight * fit;
    double originX = (width - drawnWidth) / 2, originY = (height - drawnHeight) / 2;
    boolean integerScale = !MirrorSampling.useFilter(fit);
    // Even a whole-number scale loses its exact pixel grid when an odd margin
    // places the origin between destination pixels. Keep at most a one-pixel
    // asymmetry in the black borders instead.
    if (integerScale) {
      originX = Math.floor(originX);
      originY = Math.floor(originY);
    }
    left = (float) (x + originX);
    top = (float) (y + originY);
    right = (float) (x + originX + drawnWidth);
    bottom = (float) (y + originY + drawnHeight);
    scale = (float) fit;
    filtered = mode == MirrorSampling.SMOOTH || !integerScale;
    return true;
  }
}
