package com.tabgrinder.brucetrigger;

/** Presentation-only sampling policy; source pixels are never resampled in place. */
final class MirrorSampling {
  static final int AUTO = 0;
  static final int CRISP = 1;
  static final int SMOOTH = 2;

  private MirrorSampling() {}

  static int validMode(int mode) {
    return mode >= AUTO && mode <= SMOOTH ? mode : AUTO;
  }

  static boolean useFilter(double scale) {
    return scale > 0 && !Double.isInfinite(scale) && (scale < 1f || scale != Math.floor(scale));
  }
}
