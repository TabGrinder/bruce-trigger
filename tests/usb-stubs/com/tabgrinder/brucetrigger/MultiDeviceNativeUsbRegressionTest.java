package com.tabgrinder.brucetrigger;

import android.content.Context;
import android.hardware.usb.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Native-USB and board identity policy. Does NOT certify physical device compatibility. */
public final class MultiDeviceNativeUsbRegressionTest {
  static int count;

  static void ok(boolean value, String why) {
    count++;
    if (!value) throw new AssertionError(why);
  }

  static UsbEndpoint in() {
    return new UsbEndpoint(128, 2, 64);
  }

  static UsbEndpoint out() {
    return new UsbEndpoint(0, 2, 64);
  }

  static UsbDevice device(int controlId, int dataId) {
    return new UsbDevice(
        new UsbInterface(controlId, 2, 2, new UsbEndpoint(128, 3, 16)),
        new UsbInterface(dataId, 10, 0, in(), out()),
        new UsbInterface(dataId + 1, 255, 255, new UsbEndpoint(128, 2, 64)));
  }

  static UsbSerialSession identified(String board) {
    UsbSerialSession s = new UsbSerialSession();
    s.open(0);
    byte[] info = s.begin("info", 600);
    ok(info != null, "info request");
    s.written(info.length, info.length, 601);
    s.receive(("Bruce v1.17\nDevice: " + board + "\n# ").getBytes(StandardCharsets.US_ASCII), 602);
    return s;
  }

  public static void main(String[] args) {
    UsbDevice known = device(0, 1);
    UsbProfile p = UsbProfile.find(known);
    ok(
        p != null && p.data.id == 1 && p.kind.contains("Serial/JTAG"),
        "existing CDC device preserved");
    UsbDevice shifted = device(2, 3);
    ok(
        UsbProfile.find(shifted) != null && UsbProfile.find(shifted).data.id == 3,
        "CDC pair with shifted IDs");
    // An unrelated alt-setting must not invalidate the independently selected CDC pair.
    UsbDevice composite = device(2, 3);
    composite.interfaces[2].alt = 1;
    ok(UsbProfile.find(composite) != null, "unrelated alt-setting ignored");
    UsbDevice tiny = device(0, 1);
    tiny.pid = 0x4001;
    ok(
        UsbProfile.find(tiny) != null && UsbProfile.find(tiny).kind.contains("TinyUSB"),
        "native TinyUSB CDC");
    UsbDevice arduino = device(0, 1);
    arduino.pid = 0x0002;
    ok(
        UsbProfile.find(arduino) != null && UsbProfile.find(arduino).kind.contains("Arduino"),
        "Arduino-ESP32 default native CDC descriptor profile");
    arduino.interfaces[1].eps[1].type = 3;
    ok(UsbProfile.find(arduino) == null, "Arduino PID alone never authorizes non-CDC endpoint");
    for (int pid : new int[] {0x4000, 0x4007}) {
      UsbDevice d = device(0, 1);
      d.pid = pid;
      ok(UsbProfile.find(d) != null, "reserved TinyUSB range");
    }
    for (int pid : new int[] {0x4008, 0x1002, 0x0001}) {
      UsbDevice d = device(0, 1);
      d.pid = pid;
      ok(UsbProfile.find(d) == null, "unrecognized PID denied");
    }
    UsbDevice uart = device(0, 1);
    uart.vid = 0x1a86;
    ok(UsbProfile.find(uart) == null, "USB-UART vendor denied");
    UsbDevice invalid = device(0, 2);
    ok(UsbProfile.find(invalid) == null, "unpaired CDC denied");
    UsbDevice dup = device(0, 1);
    dup.interfaces[2] = new UsbInterface(2, 10, 0, in(), out());
    ok(UsbProfile.find(dup) == null, "ambiguous CDC channels denied");
    UsbDevice duplicateId = device(0, 1);
    duplicateId.interfaces[2].id = 1;
    ok(UsbProfile.find(duplicateId) == null, "duplicate USB interface numbers fail closed");
    UsbDevice negativeId = device(0, 1);
    negativeId.interfaces[2].id = -1;
    ok(UsbProfile.find(negativeId) == null, "negative USB interface number rejected");
    UsbDevice uniqueIds = device(2, 3);
    uniqueIds.interfaces[2].id = 4;
    ok(UsbProfile.find(uniqueIds) != null, "well-formed composite CDC remains supported");
    UsbDevice badControlType = device(0, 1);
    badControlType.interfaces[0].eps[0].type = 2;
    ok(UsbProfile.find(badControlType) == null, "CDC control bulk notification rejected");
    UsbDevice badControlDirection = device(0, 1);
    badControlDirection.interfaces[0].eps[0].direction = 0;
    ok(UsbProfile.find(badControlDirection) == null, "CDC control OUT notification rejected");
    UsbDevice badControlSize = device(0, 1);
    badControlSize.interfaces[0].eps[0].size = 0;
    ok(UsbProfile.find(badControlSize) == null, "CDC control zero notification size rejected");
    UsbDevice badControlCount = device(0, 1);
    badControlCount.interfaces[0] =
        new UsbInterface(0, 2, 2, new UsbEndpoint(128, 3, 16), new UsbEndpoint(128, 3, 16));
    ok(UsbProfile.find(badControlCount) == null, "ambiguous CDC control notifications rejected");
    UsbDevice noNotification = device(0, 1);
    noNotification.interfaces[0].eps = new UsbEndpoint[0];
    ok(
        UsbProfile.find(noNotification) != null,
        "CDC control with no optional interrupt endpoint remains valid");
    UsbDevice badAlt = device(0, 1);
    badAlt.interfaces[1].alt = 1;
    ok(UsbProfile.find(badAlt) == null, "CDC alt-setting denied");
    UsbDevice wrongType = device(0, 1);
    wrongType.interfaces[1].eps[1].type = 3;
    ok(UsbProfile.find(wrongType) == null, "nonbulk write endpoint denied");
    UsbDevice disappearing =
        new UsbDevice(new UsbInterface(0, 2, 2), new UsbInterface(1, 10, 0, in(), out())) {
          @Override
          public int getInterfaceCount() {
            throw new IllegalStateException("USB detached");
          }
        };
    ok(UsbProfile.find(disappearing) == null, "detached descriptors fail closed without UI crash");
    ok(
        UsbDiagnostics.report(Arrays.asList(disappearing)).contains("detect again"),
        "detached diagnostics are safe to display");
    UsbDevice unstableEndpoint = device(0, 1);
    unstableEndpoint.interfaces[1].eps[0] =
        new UsbEndpoint(128, 2, 64) {
          @Override
          public int getType() {
            throw new IllegalStateException("endpoint disappeared");
          }
        };
    ok(UsbProfile.find(unstableEndpoint) == null, "transient endpoint exceptions rejected safely");
    ok(
        !UsbDiagnostics.report(Arrays.asList(known)).contains(known.name),
        "no USB path in diagnostics");
    ok(
        UsbDiagnostics.report(Arrays.asList(known, tiny)).contains("TinyUSB"),
        "profiles in diagnostics");
    // Detaching after profile selection must not invalidate cached descriptor
    // information used by status reporting or worker buffer allocation.
    final boolean[] detached = {false};
    UsbInterface vanishingControl =
        new UsbInterface(0, 2, 2, new UsbEndpoint(128, 3, 16)) {
          @Override
          public int getId() {
            if (detached[0]) throw new IllegalStateException("USB detached");
            return super.getId();
          }
        };
    UsbInterface vanishingData =
        new UsbInterface(
            1,
            10,
            0,
            new UsbEndpoint(128, 2, 64) {
              @Override
              public int getMaxPacketSize() {
                if (detached[0]) throw new IllegalStateException("USB detached");
                return 64;
              }
            },
            new UsbEndpoint(0, 2, 64)) {
          @Override
          public int getId() {
            if (detached[0]) throw new IllegalStateException("USB detached");
            return super.getId();
          }
        };
    UsbDevice vanishingUsb =
        new UsbDevice(vanishingControl, vanishingData) {
          @Override
          public int getVendorId() {
            if (detached[0]) throw new IllegalStateException("USB detached");
            return super.getVendorId();
          }

          @Override
          public int getProductId() {
            if (detached[0]) throw new IllegalStateException("USB detached");
            return super.getProductId();
          }
        };
    UsbProfile previouslySelected = UsbProfile.find(vanishingUsb);
    ok(previouslySelected != null, "CDC profile established before detach");
    detached[0] = true;
    ok(
        previouslySelected.controlId == 0
            && previouslySelected.dataId == 1
            && previouslySelected.inputPacketSize == 64
            && previouslySelected.outputPacketSize == 64
            && "303A:1001".equals(previouslySelected.usbId),
        "cached descriptor metadata remains accessible after detach");
    ok(UsbProfile.find(vanishingUsb) == null, "new device selection after detach fails closed");
    // Random malformed descriptors must never crash the selection path.
    java.util.Random malformedRnd = new java.util.Random(0xB70C2026L);
    for (int k = 0; k < 400; k++) {
      int cls = malformedRnd.nextInt(16), subtype = malformedRnd.nextInt(8);
      int dataCls = malformedRnd.nextInt(16), eps = malformedRnd.nextInt(5);
      UsbEndpoint[] randomEndpoints = new UsbEndpoint[eps];
      for (int j = 0; j < eps; j++)
        randomEndpoints[j] =
            new UsbEndpoint(
                malformedRnd.nextBoolean() ? 0 : 128,
                malformedRnd.nextInt(5),
                malformedRnd.nextInt(700));
      UsbDevice fuzz =
          new UsbDevice(
              new UsbInterface(0, cls, subtype), new UsbInterface(1, dataCls, 0, randomEndpoints));
      UsbProfile result = UsbProfile.find(fuzz);
      if (result != null)
        ok(
            result.input != null && result.output != null && result.inputPacketSize >= 1,
            "valid fuzz discovery is structurally bounded");
    }
    for (String board :
        new String[] {
          "M5Stack Cardputer",
          "Cardputer",
          "M5Stack Cardputer ADV",
          "M5Stack Cardputer v1.1",
          "M5Stack CoreS3 SE",
          "CoreS3",
          "LILYGO T-Deck",
          "LILYGO T-Deck Pro",
          "LILYGO T-Embed CC1101 Plus"
        }) {
      ok(
          FirmwareCompatibility.supportsNavigationIdentity("1.17", board),
          "navigation beta " + board);
      UsbSerialSession s = identified(board);
      ok(s.verified, "known Bruce identity verified: " + board);
      ok(s.begin("nav next", 800) != null, "nav permitted on known board: " + board);
      ok(
          !FirmwareCompatibility.supportsIdentity("1.17", board) || board.contains("CC1101"),
          "graphics whitelist constrained");
    }
    for (String board :
        new String[] {"M5StickC Plus2", "CYD-2432S028", "Other ESP32", "Cardputer Unknown", ""}) {
      ok(
          !FirmwareCompatibility.supportsNavigationIdentity("1.17", board),
          "unknown/USB-UART board denied " + board);
      UsbSerialSession s = identified(board);
      ok(
          !s.verified && s.stage == UsbSerialSession.Stage.BLOCKED,
          "unsupported board fails closed: " + board);
    }
    ok(
        !FirmwareCompatibility.supportsNavigationIdentity("1.17", "Cardputer\nreboot"),
        "control-character identity rejected");
    UsbSerialSession cardputer = identified("M5Stack Cardputer ADV");
    ok(
        cardputer.beginProbe("0123456789abcdef", 1000) != null,
        "Cardputer capability probe authorized");
    ok(
        cardputer.beginMirror(true, "0123456789abcdef", 1000) == null,
        "Cardputer capture not attempted");
    ok(
        !FirmwareCompatibility.supportsIdentity("1.17", "M5Stack CoreS3"),
        "CoreS3 capture not implicitly enabled");
    ok(
        FirmwareCompatibility.supportsIdentity("1.18", "LILYGO T-Embed CC1101 Plus"),
        "firmware version independent");
    ok(
        FirmwareCompatibility.supportsNavigationIdentity("custom-build", "Cardputer"),
        "named versions accepted after Bruce banner is verified");
    ok(
        !FirmwareCompatibility.supportsNavigationIdentity("invalid\nvalue", "Cardputer"),
        "control characters in version are denied");
    // USB-provided identity is self-reported: conflicting values in the same
    // info response must never be resolved by simply trusting the last line.
    for (String reply :
        new String[] {
          "Bruce v1.17\nBruce v1.18\nDevice: Cardputer\n# ",
          "Bruce v1.17\nDevice: Cardputer\nDevice: CoreS3\n# "
        }) {
      UsbSerialSession session = new UsbSerialSession();
      session.open(0);
      byte[] cmd = session.begin("info", 600);
      ok(cmd != null, "conflicting info query can start");
      session.written(cmd.length, cmd.length, 601);
      session.receive(reply.getBytes(StandardCharsets.US_ASCII), 602);
      ok(
          !session.verified && session.stage == UsbSerialSession.Stage.BLOCKED,
          "conflicting Bruce identity blocks commands");
    }
    UsbSerialSession duplicate = new UsbSerialSession();
    duplicate.open(0);
    byte[] cmd = duplicate.begin("info", 600);
    duplicate.written(cmd.length, cmd.length, 601);
    duplicate.receive(
        "Bruce v1.17\nBruce v1.17\nDevice: Cardputer\nDevice: Cardputer\n# "
            .getBytes(StandardCharsets.US_ASCII),
        602);
    ok(duplicate.verified, "identical repeated info lines remain safe");
    // USB picker must not crash when a peripheral disappears during enumeration.
    Context ctx = new Context();
    TransportListener silent =
        new TransportListener() {
          public void state(String x, String y) {}

          public void ready(String a, String n) {}

          public void data(byte[] x) {}

          public void sent(String c) {}

          public void loss() {}
        };
    UsbController picker = new UsbController(ctx, silent);
    UsbDevice good = device(0, 1);
    good.name = "good-device";
    UsbDevice disappears =
        new UsbDevice(new UsbInterface(0, 2, 2), new UsbInterface(1, 10, 0, in(), out())) {
          @Override
          public String getDeviceName() {
            throw new IllegalStateException("unplugged");
          }
        };
    ctx.manager.devices.put("ok", good);
    ctx.manager.devices.put("gone", disappears);
    ok(
        picker.devices().size() == 1 && picker.devices().get(0) == good,
        "picker skips detached USB device without failing entire list");
    ctx.manager.enumerationFailure = true;
    ok(picker.devices().isEmpty(), "Android device-list exception fails closed");
    ctx.manager.enumerationFailure = false;
    ctx.manager.devices.clear();
    final int[] nameReads = {0};
    UsbDevice oneShotName =
        new UsbDevice(new UsbInterface(0, 2, 2), new UsbInterface(1, 10, 0, in(), out())) {
          @Override
          public String getDeviceName() {
            if (++nameReads[0] > 1) throw new IllegalStateException("stale name");
            return "one-shot";
          }
        };
    ctx.manager.devices.put("single", oneShotName);
    ok(
        picker.devices().size() == 1 && nameReads[0] == 1,
        "picker snapshots USB name once and never rereads it in sorter");
    ctx.manager.devices.clear();
    for (int i = 0; i < 48; i++) {
      UsbDevice d = device(0, 1);
      d.name = String.format("device-%03d", 48 - i);
      ctx.manager.devices.put(d.name, d);
    }
    ok(picker.devices().size() == 32, "picker bounds device list to 32 entries");
    ctx.pm.host = false;
    ok(picker.devices().isEmpty(), "picker on phone without USB host returns no devices");
    System.out.println(
        "PASS "
            + count
            + " native USB multi-device candidate assertions (host simulation; no hardware claim)");
  }
}
