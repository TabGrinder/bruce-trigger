package com.tabgrinder.brucetrigger;

/** Exercise normal USB data claims and a single driver handoff. */
public class UsbClaimRegressionProbe {
  public static void main(String[] args) throws Exception {
    for (boolean[] scenario : new boolean[][] {{true, false}, {false, true}, {true, true}})
      try (UsbRegressionTest.Fixture f = new UsbRegressionTest.Fixture()) {
        boolean controlBusy = scenario[0], kernelBound = scenario[1];
        f.port().controlBusy = controlBusy;
        f.port().dataKernelBound = kernelBound;
        f.controller.connect(f.d);
        UsbRegressionTest.until(() -> f.controller.isOpen() || f.port().closed, "claim outcome");
        boolean actual = f.controller.isOpen();
        if (!actual) throw new AssertionError("CDC data interface was not claimed");
        System.out.println(
            "PASS USB claim: control busy="
                + controlBusy
                + ", data kernel-bound="
                + kernelBound
                + ", recovered="
                + actual
                + ", claim calls="
                + f.port().claimLog);
      }
  }
}
