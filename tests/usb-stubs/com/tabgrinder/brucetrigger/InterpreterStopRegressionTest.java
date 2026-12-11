package com.tabgrinder.brucetrigger;

import java.nio.charset.StandardCharsets;

/** Exercises stop acknowledgement ordering against the real session state machine. */
public final class InterpreterStopRegressionTest {
  private static int checks;

  private static void check(boolean value, String reason) {
    checks++;
    if (!value) throw new AssertionError(reason);
  }

  private static byte[] bytes(String s) {
    return s.getBytes(StandardCharsets.US_ASCII);
  }

  private static UsbSerialSession running() {
    UsbSerialSession s = UsbMirrorRegressionTest.verified();
    s.mirror.active = true;
    s.externalInterpreter = true;
    return s;
  }

  public static void main(String[] args) {
    String[] evidence = {"# ", "Exiting interpreter...\n", "deinit interpreter:\n"};
    for (int[] order :
        new int[][] {{0, 1, 2}, {0, 2, 1}, {1, 0, 2}, {1, 2, 0}, {2, 0, 1}, {2, 1, 0}}) {
      UsbSerialSession s = running();
      byte[] stop = s.beginExternalStop(1000);
      check(
          stop != null && new String(stop, StandardCharsets.US_ASCII).equals("js exit\n"),
          "only the stock exit command is sent");
      check(s.beginExternalStop(1001) == null, "stop cannot be queued twice");
      check(s.beginProbe("0123456789abcdef", 1001) == null, "another interpreter cannot overlap");
      s.written(stop.length, stop.length, 1002);
      s.receive(bytes(evidence[order[0]]), 1003);
      check(
          s.externalInterpreter && s.stage == UsbSerialSession.Stage.WAITING,
          "one acknowledgement alone cannot unlock control");
      s.receive(bytes(evidence[order[1]]), 1004);
      check(
          s.externalInterpreter && s.stage == UsbSerialSession.Stage.WAITING,
          "two of three independent completion signals cannot unlock control");
      s.receive(bytes(evidence[order[2]]), 1005);
      check(
          !s.externalInterpreter && s.verified && s.stage == UsbSerialSession.Stage.OPEN,
          "cleanup, exit banner and prompt retain the verified USB link in any order");
      check(
          s.mirror.active && s.interpreterStopOutcome.contains("observed"),
          "capture ownership and exit evidence survive");
      check(
          s.begin("nav next", 2000) != null,
          "navigation resumes without a new connection or replay");
    }
    UsbSerialSession s = running();
    byte[] stop = s.beginExternalStop(1000);
    s.written(1, stop.length, 1001);
    s.receive(bytes("Exiting interpreter...\ndeinit interpreter:\n# "), 1002);
    check(
        s.stage == UsbSerialSession.Stage.BLOCKED && !s.verified,
        "short write is never unlocked by later output");
    check(s.beginExternalStop(2000) == null, "ambiguous writes are never replayed");
    s = running();
    stop = s.beginExternalStop(1000);
    s.written(stop.length, stop.length, 1001);
    s.receive(bytes("# "), 1100);
    s.tick(8000);
    check(
        s.stage == UsbSerialSession.Stage.BLOCKED && s.externalInterpreter,
        "prompt without exit reaches a bounded timeout");
    s = running();
    stop = s.beginExternalStop(1000);
    s.written(stop.length, stop.length, 1001);
    s.receive(bytes("Exiting interpreter...\n# "), 1100);
    check(
        s.externalInterpreter
            && s.externalStopPending()
            && s.stage == UsbSerialSession.Stage.WAITING,
        "the stock premature exit banner and serial prompt do not prove VM cleanup");
    s.tick(8000);
    s.receive(bytes("deinit interpreter:\n"), 8001);
    check(
        s.externalInterpreter
            && s.externalStopPending()
            && s.stage == UsbSerialSession.Stage.BLOCKED,
        "late cleanup cannot release a blocked recovery fence");
    s = running();
    stop = s.beginExternalStop(1000);
    s.receive(bytes("deinit interpreter:\n"), 1001);
    s.written(stop.length, stop.length, 1002);
    s.receive(bytes("Exiting interpreter...\n# "), 1003);
    check(
        s.externalInterpreter && s.stage == UsbSerialSession.Stage.WAITING,
        "pre-write cleanup cannot acknowledge a new stop request");
    s.receive(bytes("deinit interpreter: stale suffix\n"), 1004);
    check(
        s.externalInterpreter && s.stage == UsbSerialSession.Stage.WAITING,
        "only the exact cleanup label is accepted");
    s.receive(bytes("deinit interpreter:\n"), 1005);
    check(
        !s.externalInterpreter && s.stage == UsbSerialSession.Stage.OPEN,
        "fresh exact cleanup completes the pending request once");
    s = UsbMirrorRegressionTest.verified();
    check(s.beginExternalStop(1000) == null, "unobserved interpreter cannot be stopped implicitly");
    s = running();
    s.mirror.step = UsbMirrorBridge.Step.INPUT;
    check(s.beginExternalStop(1000) == null, "upload cannot be interrupted by another command");
    for (boolean cleanupFirst : new boolean[] {false, true}) {
      s = UsbMirrorRegressionTest.verified();
      s.receive(bytes("deinit interpreter:\nExiting interpreter...\n"), 900);
      s.receive(bytes("Entering interpreter...\n"), 1000);
      check(s.externalInterpreter, "a new observed interpreter discards older completion evidence");
      s.receive(bytes(cleanupFirst ? "deinit interpreter:\n" : "Exiting interpreter...\n"), 1100);
      check(
          s.externalInterpreter,
          "one natural-return signal does not release an external interpreter");
      s.receive(bytes(cleanupFirst ? "Exiting interpreter...\n" : "deinit interpreter:\n"), 1200);
      check(!s.externalInterpreter, "natural cleanup and exit can arrive in either order");
      s.receive(bytes("Entering interpreter...\nExiting interpreter...\n"), 1300);
      check(
          s.externalInterpreter,
          "completion of an older script cannot acknowledge a later interpreter");
      s.block("fixture framing failure");
      s.receive(bytes("deinit interpreter:\n"), 1400);
      check(
          s.externalInterpreter && s.stage == UsbSerialSession.Stage.BLOCKED,
          "late natural-return telemetry cannot release a blocked observation");
    }
    System.out.println(
        "PASS " + checks + " explicit interpreter stop and retained-connection assertions");
  }
}
