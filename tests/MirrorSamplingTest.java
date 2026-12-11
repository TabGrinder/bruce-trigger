package com.tabgrinder.brucetrigger;

public final class MirrorSamplingTest {
  public static void main(String[] args) {
    for (int i = 1; i <= 12; i++)
      if (MirrorSampling.useFilter(i)) throw new AssertionError("integer scale");
    for (float f : new float[] {0.25f, 0.75f, 1.25f, 1.5f, 2.7f, 3.333f})
      if (!MirrorSampling.useFilter(f)) throw new AssertionError("fractional scale " + f);
    for (float f : new float[] {0, -1, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY})
      if (MirrorSampling.useFilter(f)) throw new AssertionError("invalid scale " + f);
    if (!MirrorSampling.useFilter(Math.nextUp(3f)))
      throw new AssertionError("fractional scale close to integer");
    System.out.println("PASS 24 sampling cases");
  }
}
