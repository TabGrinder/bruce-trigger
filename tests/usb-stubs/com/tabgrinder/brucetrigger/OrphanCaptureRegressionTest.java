package com.tabgrinder.brucetrigger;

import android.hardware.usb.UsbDeviceConnection;
import android.os.Handler;
import java.util.Arrays;

/**
 * Reconnect and foreground-loss regressions from the previous USB diagnostics. The real
 * parser/controller run against deterministic USB doubles, not hardware.
 */
public final class OrphanCaptureRegressionTest {
  private static int checks;
  private static final String ROOT =
      "{\"width\":240,\"height\":135,\"menu\":\"main_menu\",\"menu_title\":\"Main"
          + " Menu\",\"options\":[{\"n\":0,\"label\":\"WiFi\"}],\"active\":0}";
  private static final String NONCE = UsbMirrorRegressionTest.NONCE;
  private static final byte[] CLEAR = UsbMirrorRegressionTest.CLEAR;

  private static void check(boolean value, String reason) {
    checks++;
    if (!value) throw new AssertionError(reason);
  }

  private static byte[] b(String text) {
    return UsbRegressionTest.bytes(text);
  }

  private static byte[] join(byte[]... chunks) {
    return UsbMirrorRegressionTest.join(chunks);
  }

  private static byte[] textFrame(String text) {
    byte[] payload = b(text), frame = new byte[13 + payload.length];
    frame[0] = (byte) 0xaa;
    frame[1] = (byte) frame.length;
    frame[2] = 17;
    System.arraycopy(payload, 0, frame, 13, payload.length);
    return frame;
  }

  private static void direct() {
    UsbSerialSession s = new UsbSerialSession();
    s.open(0);
    byte[][] pieces = new byte[13][];
    pieces[0] = UsbMirrorRegressionTest.GEOMETRY;
    for (int i = 1; i < pieces.length; i++) pieces[i] = CLEAR;
    byte[] stream = join(pieces);
    s.receive(Arrays.copyOf(stream, 64), 11);
    check(
        s.stage == UsbSerialSession.Stage.OPEN && !s.verified && s.writes == 0,
        "the first 64 bytes of an old logger do not close or verify a new connection");
    check(
        s.observedNativeCapture && s.quarantinedNativePackets == 12 && !s.mirror.active,
        "only complete validated packets are counted; no native capture is adopted");
    byte[] info = s.begin("info", 500);
    check(info != null, "unowned binary traffic does not move the initial identity deadline");
    s.written(info.length, info.length, 501);
    s.receive(
        join(Arrays.copyOfRange(stream, 64, stream.length), b(UsbRegressionTest.identity)), 502);
    check(
        s.verified && s.stage == UsbSerialSession.Stage.OPEN && s.quarantinedNativePackets == 13,
        "a binary fragment survives info and its write receipt before genuine identity arrives");
    check(!s.mirror.active, "quarantined frames cannot grant a usable screen");
    for (int i = 0; i < 50; i++) s.receive(CLEAR, 600 + i * 10);
    check(
        s.canControl(1100),
        "continuous valid orphan drawing cannot starve navigation after identity");
    check(
        s.beginProbe(NONCE, 1100) == null && s.beginMirror(true, NONCE, 1100) == null,
        "observed capture must be prepared before capability or display startup scripts");

    byte[] opaque = textFrame("Bruce v1.17\nDevice: M5Stack Cardputer\n# ");
    for (int cut = 1; cut < opaque.length; cut++) {
      s = new UsbSerialSession();
      s.open(0);
      s.receive(Arrays.copyOf(opaque, cut), 100);
      info = s.begin("info", 600);
      check(info != null, "info accepted across native fragment " + cut);
      s.receive(Arrays.copyOfRange(opaque, cut, opaque.length), 601);
      check(
          s.stage == UsbSerialSession.Stage.WRITING && !s.verified,
          "pre-write native payload remains opaque at split " + cut);
      s.written(info.length, info.length, 602);
      s.receive(b("# "), 603);
      check(
          s.stage == UsbSerialSession.Stage.BLOCKED && !s.verified,
          "drawn identity text cannot supply missing info fields at split " + cut);
    }
    s = new UsbSerialSession();
    s.open(0);
    s.begin("info", 600);
    s.receive(new byte[] {(byte) 0xaa, 1}, 601);
    check(
        s.stage == UsbSerialSession.Stage.BLOCKED,
        "malformed bytes are parsed even before a write receipt");
    s = new UsbSerialSession();
    s.open(0);
    s.receive(new byte[] {(byte) 0xaa, 5}, 100);
    s.tick(2100);
    check(
        s.stage == UsbSerialSession.Stage.BLOCKED && s.failure.contains("Incomplete screen packet"),
        "orphan quarantine retains the existing binary-fragment deadline");
    s = new UsbSerialSession();
    s.open(0);
    s.begin("info", 600);
    byte[] longLine = new byte[2049];
    Arrays.fill(longLine, (byte) 'x');
    s.receive(longLine, 601);
    check(
        s.stage == UsbSerialSession.Stage.BLOCKED,
        "oversized CLI lines remain bounded while writing");
    s.receive(b("ESP-ROM:esp32s3\n"), 602);
    check(!s.bootObserved, "a rejected-line suffix cannot manufacture reboot evidence");
    for (byte[] invalid :
        new byte[][] {
          new byte[] {(byte) 0xaa, 8, 99, 0, 0, 0, 1, 0},
          new byte[] {(byte) 0xaa, 11, 98, 0, 0, 0, 0, 0, 0, 0, 0},
          textFrame(new String(new char[116]).replace('\0', 'x'))
        }) {
      s = new UsbSerialSession();
      s.open(0);
      s.receive(invalid, 20);
      check(
          s.stage == UsbSerialSession.Stage.BLOCKED && s.quarantinedNativePackets == 0,
          "invalid geometry, extension envelopes and oversized native records are not quarantined"
              + " as valid");
    }
    s = new UsbSerialSession();
    s.open(0);
    for (int i = 0; i < UsbSerialSession.QUARANTINE_PACKETS_PER_SECOND; i++) s.receive(CLEAR, 20);
    check(
        s.stage == UsbSerialSession.Stage.OPEN,
        "documented processing window accepts its exact packet limit");
    s.receive(CLEAR, 20);
    check(
        s.stage == UsbSerialSession.Stage.BLOCKED && s.failure.contains("processing budget"),
        "an unowned packet flood cannot bypass the fixed processing budget");
    s = new UsbSerialSession();
    s.open(0);
    byte[] large = textFrame(new String(new char[115]).replace('\0', 'x'));
    int max = UsbSerialSession.QUARANTINE_BYTES_PER_SECOND / large.length;
    for (int i = 0; i < max; i++) s.receive(large, 20);
    s.receive(large, 20);
    check(
        s.stage == UsbSerialSession.Stage.BLOCKED && s.quarantinedNativeBytes == 1048576,
        "byte budget independently bounds large valid packets without accumulating their payloads");
    s.open(2000);
    s.receive(CLEAR, 2010);
    check(
        s.quarantinedNativePackets == 1, "a new explicit connection resets the bounded quarantine");
  }

  private static void proof() {
    UsbSerialSession s = UsbMirrorRegressionTest.verified();
    s.receive(CLEAR, 800);
    check(
        s.beginObservedStop(NONCE, ROOT, 1000) == null,
        "no cleanup script without a completed current menu query");
    byte[] q = s.beginMenuQuery(1000);
    s.written(q.length, q.length, 1001);
    s.receive(b(ROOT + "\n# "), 1002);
    check(
        s.beginObservedStop(NONCE, ROOT + " ", 1100) == null,
        "cleanup is bound to the exact root reply");
    check(
        s.beginObservedStop(NONCE, ROOT, 3003) == null,
        "a root decision older than two seconds cannot authorize a script");
    q = s.beginMenuQuery(4000);
    s.written(q.length, q.length, 4001);
    s.receive(b(ROOT + "\n# "), 4002);
    s.externalInterpreter = true;
    check(
        s.beginObservedStop(NONCE, ROOT, 4100) == null,
        "root metadata cannot override a running interpreter observation");
    s.externalInterpreter = false;
    byte[] header = s.beginObservedStop(NONCE, ROOT, 4100);
    check(
        header != null && s.menuJson == null,
        "fresh parsed root proof is consumed by one fixed cleanup request");
    s.written(header.length, header.length, 4101);
    s.receive(b("Reading input data from serial buffer until EOF\n"), 4102);
    byte[] body = s.takeScriptBody();
    check(
        new String(body, java.nio.charset.StandardCharsets.US_ASCII)
            .contains("serial.cmd(\"display stop\")"),
        "recovery uses the reviewed stock-JS stop, never a serial-task display operation");
    s.written(body.length, body.length, 4103);
    s.receive(b("# BT_" + NONCE + "_OFF\n"), 4200);
    check(
        s.mirror.busy() && s.observedNativeCapture,
        "marker and prompt alone cannot clear capture recovery");
    s.receive(b("Exiting interpreter...\n"), 4201);
    check(
        !s.mirror.busy() && !s.observedNativeCapture && !s.mirror.active && s.mirror.draining(4202),
        "matched marker, prompt and interpreter exit clear observation and retain the drain"
            + " interval");
    check(
        s.beginProbe(NONCE, 4300) == null,
        "a capability probe cannot overlap the previous logger drain");
    s.receive(CLEAR, 5300);
    check(
        s.stage == UsbSerialSession.Stage.BLOCKED,
        "reconnect quarantine does not hide a stream continuing beyond our own acknowledged stop");
  }

  private static void controller() throws Exception {
    try (UsbRegressionTest.Fixture f = new UsbRegressionTest.Fixture()) {
      f.open();
      f.verify();
      f.controller.mirror(true);
      UsbMirrorRegressionTest.finish(f, 1, true);
      check(
          !f.ctx.getSharedPreferences("usb_recovery", 0).getBoolean("pending", false),
          "completed startup releases interpreter ownership while the logger remains active");
      check(
          f.ctx.getSharedPreferences("usb_recovery", 0).getBoolean("capture_pending", false),
          "a separate persisted marker records the native logger");
      int writes = f.port().outgoing.size();
      f.controller.closeSafely("App left foreground inside a native module");
      UsbRegressionTest.until(() -> f.port().closed, "logger-only background close");
      check(
          f.port().outgoing.size() == writes && !f.controller.interpreterRecoveryRequired(),
          "background close uploads no stop script into a blocking module and creates no"
              + " interpreter fence");
      check(
          f.controller.diagnostics().contains("native capture left running")
              && !f.controller.diagnostics().contains("restart Bruce"),
          "closure reports the remaining logger accurately");
      UsbController next = new UsbController(f.ctx, new UsbRegressionTest.Listener());
      check(
          next.observedNativeCapture() && !next.interpreterRecoveryRequired(),
          "controller replacement retains capture recovery without inventing an interpreter");
      next.destroy();
    }
    try (UsbRegressionTest.Fixture f = new UsbRegressionTest.Fixture()) {
      f.open();
      f.port().incoming.add(CLEAR);
      UsbRegressionTest.until(
          () -> f.controller.observedNativeCapture(), "orphan observed on real pump");
      check(
          f.port().outgoing.isEmpty() && !f.controller.isReady(),
          "orphan detection sends no automatic command");
      f.verify();
      check(
          !f.controller.probeCapabilities() && !f.controller.mirror(true),
          "controller preparation cannot bypass orphan cleanup");
      check(f.controller.queryMenu(), "navigation/metadata remain usable during quarantine");
      UsbRegressionTest.until(() -> f.port().outgoing.size() == 2, "fresh root query write");
      f.port().incoming.add(b(ROOT + "\n# "));
      UsbRegressionTest.until(() -> f.controller.session.menuReplies == 1, "fresh root reply");
      Handler.advance(150);
      check(
          f.controller.stopObservedCapture(ROOT),
          "explicit validated root preparation queues one fixed stop");
      UsbMirrorRegressionTest.finish(f, 2, false);
      Handler.advance(1200);
      check(
          !f.controller.observedNativeCapture() && !f.controller.interpreterRecoveryRequired(),
          "confirmed orphan cleanup releases both independent markers");
      check(
          f.port().outgoing.size() == 4,
          "orphan recovery contains info, menu query, fixed header/body and no navigation");
    }
    try (UsbRegressionTest.Fixture f = new UsbRegressionTest.Fixture()) {
      f.open();
      f.verify();
      f.port().incoming.add(b("Entering interpreter...\n"));
      UsbRegressionTest.until(
          () -> f.controller.session.externalInterpreter, "external interpreter observed");
      check(
          f.ctx.getSharedPreferences("usb_recovery", 0).getBoolean("pending", false),
          "an observed external interpreter survives controller loss before a disconnect callback");
      long beforeExit = f.controller.session.receivedBytes;
      f.port().incoming.add(b("Exiting interpreter...\n"));
      UsbRegressionTest.until(
          () -> f.controller.session.receivedBytes > beforeExit, "external exit banner received");
      check(
          f.ctx.getSharedPreferences("usb_recovery", 0).getBoolean("pending", false),
          "a premature external exit banner keeps its persisted checkpoint");
      f.port().incoming.add(b("deinit interpreter:\n"));
      UsbRegressionTest.until(
          () -> !f.controller.session.externalInterpreter, "external cleanup observed");
      check(
          !f.ctx.getSharedPreferences("usb_recovery", 0).getBoolean("pending", false),
          "complete natural return clears only this controller's observed interpreter checkpoint");
    }
    try (UsbRegressionTest.Fixture f = new UsbRegressionTest.Fixture()) {
      f.open();
      f.verify();
      check(f.controller.mirror(true), "begin genuinely owned startup");
      UsbRegressionTest.until(() -> f.port().outgoing.size() == 2, "startup header written");
      f.controller.disconnect("Cable removed before interpreter acknowledgement");
      UsbRegressionTest.until(() -> f.port().closed, "unconfirmed startup port closes");
      check(
          f.controller.interpreterRecoveryRequired(),
          "an incomplete interpreter retains its recovery fence");
      f.ctx.manager.connection = new UsbDeviceConnection();
      f.open();
      f.port().incoming.add(CLEAR);
      UsbRegressionTest.until(
          () -> f.controller.observedNativeCapture(), "unowned packets after fenced reconnect");
      f.verify();
      check(
          f.controller.interpreterRecoveryRequired()
              && !f.controller.probeCapabilities()
              && !f.controller.stopObservedCapture(ROOT),
          "frames and successful identity cannot clear an unresolved interpreter fence");
      f.port().incoming.add(b("Entering interpreter...\n"));
      UsbRegressionTest.until(
          () -> f.controller.session.externalInterpreter,
          "external observation while old fence remains");
      f.port().incoming.add(b("deinit interpreter:\nExiting interpreter...\n"));
      UsbRegressionTest.until(
          () -> !f.controller.session.externalInterpreter, "new external observation completes");
      check(
          f.controller.interpreterRecoveryRequired(),
          "an unrelated observed interpreter's cleanup cannot clear a restored unresolved fence");
      f.controller.disconnect("End fenced fixture");
    }
  }

  public static void main(String[] args) throws Exception {
    direct();
    proof();
    controller();
    System.out.println(
        "PASS "
            + checks
            + " orphan capture, parser boundary, foreground cleanup and independent recovery"
            + " assertions; host USB doubles only.");
  }
}
