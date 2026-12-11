package com.tabgrinder.brucetrigger;

import java.nio.charset.StandardCharsets;

/** Fixed, RAM-only stock-JS startup. Never accepts caller-supplied scripts or paths. */
final class UsbMirrorBridge {
  enum Step {
    NONE,
    HEADER,
    INPUT,
    BODY,
    END
  }

  Step step = Step.NONE;
  boolean active, starting, prompt, marker, exited, failed;
  private boolean memoryLifecycleSeen, memoryDeinitialized, exitBanner;
  boolean probing, probeFinished, probeMirrorReady;
  private String expectedMarker;
  private byte[] body;
  private byte[] queued;
  long drainUntil;

  static boolean supportsNative(String version, String board) {
    return !FirmwareCompatibility.menuRequired(version, board)
        && (FirmwareCompatibility.supportsIdentity(version, board)
            || FirmwareCompatibility.cardputerMirrorCandidate(version, board));
  }

  /** Minimal, fixed RAM-only capability handshake. No display or storage commands. */
  byte[] beginProbe(String nonce) {
    if (busy() || active || probeFinished || nonce == null || !nonce.matches("[0-9a-f]{16}"))
      return null;
    probing = true;
    starting = prompt = marker = exited = failed = false;
    memoryLifecycleSeen = memoryDeinitialized = exitBanner = false;
    expectedMarker = "BT_" + nonce + "_PROBE";
    String script =
        "(function(){var s=typeof serial!=='undefined'&&typeof serial.println==='function';"
            + "var m=s&&typeof serial.cmd==='function'&&typeof delay==='function';"
            + "if(s){serial.println('"
            + expectedMarker
            + "'+(m?'_MIRROR':'_FAIL'));}})();\n";
    body = (script + "EOF\n").getBytes(StandardCharsets.US_ASCII);
    step = Step.HEADER;
    return ("js run_from_buffer " + script.length() + "\n").getBytes(StandardCharsets.US_ASCII);
  }

  boolean busy() {
    return step != Step.NONE;
  }

  boolean draining(long now) {
    return now < drainUntil;
  }

  boolean acceptsFrames(long now) {
    return active || (starting && step == Step.END) || draining(now);
  }

  byte[] begin(boolean start, String nonce) {
    return begin(start, nonce, false);
  }

  /**
   * A previous owner may have left the native logger running. The controller permits this fixed
   * stop only after an explicitly prepared root-menu check.
   */
  byte[] beginObservedStop(String nonce) {
    return begin(false, nonce, true);
  }

  private byte[] begin(boolean start, String nonce, boolean observedStop) {
    if (busy()
        || start == active && !(observedStop && !start && !active)
        || nonce == null
        || !nonce.matches("[0-9a-f]{16}")) return null;
    probing = false;
    starting = start;
    prompt = marker = exited = failed = false;
    drainUntil = 0;
    memoryLifecycleSeen = memoryDeinitialized = exitBanner = false;
    expectedMarker = "BT_" + nonce + (start ? "_ON" : "_OFF");
    // Stopping pauses the main UI in the interpreter and gives the async queue
    // time to drain. This is mitigation, not a fix for the stock logger's races.
    String script =
        "(function(){delay("
            + (start ? "100" : "600")
            + ");var ok=serial.cmd(\"display "
            + (start ? "start" : "stop")
            + "\");for(var i=0;i<3;i++){serial.println(\""
            + expectedMarker
            + "\"+(ok?\"\":\"_FAIL\"));delay(10);}})();\n";
    body = (script + "EOF\n").getBytes(StandardCharsets.US_ASCII);
    step = Step.HEADER;
    return ("js run_from_buffer " + script.length() + "\n").getBytes(StandardCharsets.US_ASCII);
  }

  void written() {
    if (step == Step.HEADER) step = Step.INPUT;
    else if (step == Step.BODY) step = Step.END;
  }

  void line(String text, long now) {
    if (step == Step.INPUT && "Reading input data from serial buffer until EOF".equals(text)) {
      queued = body;
      body = null;
      step = Step.BODY;
      return;
    }
    if (step != Step.END) return;
    if (text.equals("init interpreter:") || text.equals("context created:"))
      memoryLifecycleSeen = true;
    if (text.equals("deinit interpreter:")) memoryDeinitialized = true;
    if (text.equals("Exiting interpreter...")) exitBanner = true;
    if (probing) {
      if ((expectedMarker + "_MIRROR").equals(text)) {
        marker = true;
        probeMirrorReady = true;
      } else if ((expectedMarker + "_FAIL").equals(text)) {
        marker = true;
      }
    } else {
      if ((expectedMarker + "_FAIL").equals(text)) failed = true;
      if (expectedMarker.equals(text)) marker = true;
    }
    if ("# ".equals(text)) prompt = true;
    exited = exitBanner && (!memoryLifecycleSeen || memoryDeinitialized);
    if (prompt && marker && exited) {
      boolean wasProbe = probing;
      if (probing) {
        probeFinished = true;
        probing = false;
      } else {
        active = starting;
      }
      step = Step.NONE;
      if (!active && !wasProbe) drainUntil = now + 1000;
    }
  }

  String completionEvidence() {
    return "phase="
        + step
        + "; marker="
        + marker
        + "; interpreter exit="
        + exited
        + "; CLI prompt="
        + prompt
        + "; memory lifecycle="
        + memoryLifecycleSeen
        + "; deinit="
        + memoryDeinitialized;
  }

  byte[] takeBody() {
    byte[] result = queued;
    queued = null;
    return result;
  }

  void reset() {
    step = Step.NONE;
    active = starting = prompt = marker = exited = failed = false;
    memoryLifecycleSeen = memoryDeinitialized = exitBanner = false;
    probing = probeFinished = probeMirrorReady = false;
    body = queued = null;
    expectedMarker = null;
    drainUntil = 0;
  }

  String probeState() {
    return probing
        ? "Checking JavaScript bridge"
        : !probeFinished
            ? "Not checked"
            : probeMirrorReady ? "Serial capture API available" : "No compatible JavaScript bridge";
  }

  String state() {
    return busy()
        ? (probing ? "Probing" : starting ? "Starting" : "Stopping") + " / " + step
        : active ? "Capture requested" : "Off";
  }
}
