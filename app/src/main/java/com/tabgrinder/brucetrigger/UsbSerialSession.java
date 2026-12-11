package com.tabgrinder.brucetrigger;

/** Main-thread USB command state. One request, no replay, no inference from USB receipts. */
final class UsbSerialSession {
  enum Stage {
    CLOSED,
    OPEN,
    WRITING,
    WAITING,
    BLOCKED
  }

  Stage stage = Stage.CLOSED;
  boolean verified;
  boolean externalInterpreter;
  boolean bootObserved;
  private boolean writeUncertain;
  private boolean externalStop, externalExitSeen, externalPromptSeen, externalDeinitSeen;
  private boolean observedExternalExit, observedExternalDeinit;
  String interpreterStopOutcome = "Not requested";
  String menuJson, themePath, themeDigest;
  long themeReplies, digestReplies;
  private String digestCandidate, themeCandidate;
  static final String THEME_QUERY = "settings themeFile";
  long menuReplies;
  String version = "Unknown", board = "Unknown", pending, lastCommand = "None";
  String status = "USB disconnected", failure = "None";
  long receivedBytes, writes, prompts, unsolicited, late, openedAt, deadline, nextAt;
  final UsbMirrorBridge mirror = new UsbMirrorBridge();
  final FirmwareMemoryLog memory = new FirmwareMemoryLog();
  private long receivedAt;
  private boolean completed, completedReadOnly, receivedLine;
  private long queryAt;
  private long menuReplyAt = -1;
  // A logger can outlive its Android USB owner. Parse and discard its packets
  // while establishing a new CLI session; they grant neither identity nor a
  // usable screen. Bounds are independent of the eight-read USB queue.
  static final int QUARANTINE_PACKETS_PER_SECOND = 16384;
  static final int QUARANTINE_BYTES_PER_SECOND = 1024 * 1024;
  static final long ROOT_PROOF_MAX_AGE_MS = 2000;
  private final WindowBudget quarantine =
      new WindowBudget(QUARANTINE_PACKETS_PER_SECOND, QUARANTINE_BYTES_PER_SECOND, 1000);
  boolean observedNativeCapture;
  long quarantinedNativePackets, quarantinedNativeBytes;
  private boolean nativeCaptureOwned;
  private boolean versionSeen, boardSeen, identityConflict;
  private final FrameDecoder decoder =
      new FrameDecoder(
          new FrameDecoder.Sink() {
            public void frame(byte[] b) {
              if (stage == Stage.CLOSED || stage == Stage.BLOCKED) return;
              if (!FrameValidator.valid(b) || b.length > 128 || (b[2] & 255) == 98) {
                block("Invalid native screen packet. Capture state is unknown; no replay.");
                return;
              }
              if (!mirror.acceptsFrames(receivedAt)) {
                observedNativeCapture = true;
                // An acknowledged stop has a separate drain contract. Quarantine must
                // not conceal a logger that continues after that contract expired.
                if (nativeCaptureOwned) {
                  block(
                      "Native screen stream continued after capture stopped. Reconnect and prepare"
                          + " the mirror from the main menu.");
                  return;
                }
                if (!quarantine.allow(b.length, receivedAt)) {
                  block(
                      "Unowned native screen stream exceeded its processing budget. No capture or"
                          + " command was replayed.");
                  return;
                }
                quarantinedNativePackets++;
                quarantinedNativeBytes += b.length;
                return;
              }
              if (mirror.active) nativeCaptureOwned = true;
            }

            public void malformed() {
              block("Malformed serial response. Commands stopped; no replay.");
            }

            public void line(String line) {
              receivedLine = true;
              consume(line);
            }
          });

  void open(long now) {
    close();
    stage = Stage.OPEN;
    openedAt = now;
    nextAt = now + 500;
    receivedBytes = writes = prompts = unsolicited = late = 0;
    failure = "None";
    lastCommand = "None";
    version = board = "Unknown";
    status = "USB open · verify Bruce before control";
    menuJson = null;
    menuReplies = 0;
    queryAt = 0;
    menuReplyAt = -1;
    quarantinedNativePackets = quarantinedNativeBytes = 0;
    bootObserved = false;
    interpreterStopOutcome = "Not requested";
    memory.reset();
  }

  void close() {
    menuJson = themePath = themeDigest = digestCandidate = themeCandidate = null;
    themeReplies = digestReplies = 0;
    stage = Stage.CLOSED;
    verified = false;
    externalInterpreter = false;
    pending = null;
    mirror.reset();
    writeUncertain = false;
    observedNativeCapture = nativeCaptureOwned = false;
    quarantine.reset();
    externalStop = externalExitSeen = externalPromptSeen = externalDeinitSeen = false;
    observedExternalExit = observedExternalDeinit = false;
    versionSeen = boardSeen = identityConflict = false;
    decoder.reset();
    status = "USB disconnected";
  }

  boolean idle(long now) {
    return stage == Stage.OPEN && now >= nextAt && !mirror.draining(now);
  }

  boolean canControl(long now) {
    return verified && idle(now);
  }

  byte[] begin(String command, long now) {
    byte[] bytes = CommandPolicy.encode(command);
    if (bytes == null || !idle(now) || (!verified && !"info".equals(command))) return null;
    decoder.discardText();
    versionSeen = boardSeen = identityConflict = false;
    pending = lastCommand = command;
    stage = Stage.WRITING;
    deadline = now + 6500;
    status = "Sending " + command;
    return bytes;
  }

  boolean canQueryMenu(long now) {
    return verified
        && !externalInterpreter
        && !mirror.busy()
        && stage == Stage.OPEN
        && !mirror.draining(now)
        && now >= queryAt;
  }

  byte[] beginMenuQuery(long now) {
    if (!canQueryMenu(now)) return null;
    menuJson = null;
    menuReplyAt = -1;
    return readOnly("optionsJSON", now);
  }

  byte[] beginThemeQuery(boolean digest, long now) {
    if (!canQueryMenu(now) || mirror.active) return null;
    if (digest) {
      if (!validManifest(themePath)) return null;
      digestCandidate = null;
      return readOnly("md5 \"" + themePath + "\"", now);
    }
    themeCandidate = null;
    return readOnly(THEME_QUERY, now);
  }

  static boolean validManifest(String path) {
    if (path == null
        || path.length() > 180
        || !path.toLowerCase(java.util.Locale.ROOT).endsWith("/theme.json")
        || !path.matches("/[A-Za-z0-9_ ./+()-]+")) return false;
    for (String segment : path.substring(1).split("/", -1))
      if (segment.isEmpty() || segment.equals(".") || segment.equals("..")) return false;
    return true;
  }

  private byte[] readOnly(String command, long now) {
    decoder.discardText();
    pending = lastCommand = command;
    stage = Stage.WRITING;
    deadline = now + 6500;
    status = "Reading Bruce display metadata";
    return (command + "\n").getBytes(java.nio.charset.StandardCharsets.US_ASCII);
  }

  void written(int actual, int expected, long now) {
    if (stage != Stage.WRITING) return;
    if (actual != expected) {
      writeUncertain = true;
      block("USB write was incomplete. Execution is unknown; disconnect before retrying.");
      return;
    }
    decoder.discardText();
    writes++;
    stage = Stage.WAITING;
    deadline = now + (mirror.busy() ? 12000 : 6000);
    if (mirror.busy()) mirror.written();
    status = "USB delivered " + pending + " · waiting for firmware";
  }

  void receive(byte[] bytes, long now) {
    if (stage == Stage.CLOSED || bytes == null) return;
    receivedBytes += bytes.length;
    if (expirePartialFrame(now)) return;
    receivedAt = now;
    completed = completedReadOnly = receivedLine = false;
    // Parse every read, including pre-receipt bytes, so a binary fragment cannot
    // turn into CLI text across a write. consume() excludes WRITING replies;
    // written() discards stale text, while retaining the binary parser state.
    decoder.accept(bytes);
    if (stage == Stage.OPEN
        && !completedReadOnly
        && (completed || receivedLine && !mirror.acceptsFrames(now)))
      nextAt = Math.max(nextAt, now + 120);
    if (completed)
      queryAt = now + 40; // Read-only root metadata does not add another navigation cooldown.
  }

  byte[] beginProbe(String nonce, long now) {
    if (!verified
        || externalInterpreter
        || observedNativeCapture
        || !idle(now)
        || !UsbMirrorBridge.supportsNative(version, board)) return null;
    byte[] header = mirror.beginProbe(nonce);
    if (header == null) return null;
    decoder.discardText();
    pending = lastCommand = "Check Bruce JavaScript capabilities";
    stage = Stage.WRITING;
    deadline = now + 6500;
    status = "Checking local firmware interfaces";
    return header;
  }

  byte[] beginMirror(boolean start, String nonce, long now) {
    if (!verified
        || externalInterpreter
        || start && observedNativeCapture
        || !idle(now)
        || now < mirror.drainUntil
        || !mirror.probeMirrorReady
        || !UsbMirrorBridge.supportsNative(version, board)) return null;
    byte[] header = mirror.begin(start, nonce);
    if (header == null) return null;
    decoder.discardText();
    pending = lastCommand = start ? "USB mirror start (stock JS)" : "USB mirror stop (stock JS)";
    stage = Stage.WRITING;
    deadline = now + 6500;
    status = "Sending " + pending;
    return header;
  }

  /**
   * The caller must parse expectedRootJson with RemoteMenu.parseRoot first. Bind that decision to
   * one recent, completed menu reply in this session.
   */
  byte[] beginObservedStop(String nonce, String expectedRootJson, long now) {
    if (!verified
        || externalInterpreter
        || !idle(now)
        || mirror.busy()
        || mirror.active
        || !UsbMirrorBridge.supportsNative(version, board)
        || !"optionsJSON".equals(lastCommand)
        || expectedRootJson == null
        || !expectedRootJson.equals(menuJson)
        || menuReplyAt < 0
        || now < menuReplyAt
        || now - menuReplyAt > ROOT_PROOF_MAX_AGE_MS) return null;
    byte[] header = mirror.beginObservedStop(nonce);
    if (header == null) return null;
    decoder.discardText();
    menuJson = null;
    menuReplyAt = -1;
    pending = lastCommand = "Stop observed USB capture (stock JS)";
    stage = Stage.WRITING;
    deadline = now + 6500;
    status = "Preparing observed capture from the verified main menu";
    return header;
  }

  String quarantineSummary() {
    return "packets="
        + quarantinedNativePackets
        + "; bytes="
        + quarantinedNativeBytes
        + "; buffered=0; screen trusted=false; budget="
        + QUARANTINE_PACKETS_PER_SECOND
        + " packets/"
        + QUARANTINE_BYTES_PER_SECOND
        + " bytes per second";
  }

  byte[] takeScriptBody() {
    if (stage != Stage.WRITING || !verified) return null;
    return mirror.takeBody();
  }

  /**
   * Explicit user request only: stop an observed external interpreter without uploading another
   * one.
   */
  byte[] beginExternalStop(long now) {
    if (!verified
        || !externalInterpreter
        || !idle(now)
        || mirror.busy()
        || externalStop
        || writeUncertain) return null;
    decoder.discardText();
    externalStop = true;
    externalExitSeen = externalPromptSeen = externalDeinitSeen = false;
    interpreterStopOutcome = "Requested; waiting for interpreter cleanup, exit and CLI prompt";
    pending = lastCommand = "js exit";
    stage = Stage.WRITING;
    deadline = now + 6500;
    status = "Stopping the observed JavaScript interpreter";
    return "js exit\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
  }

  boolean externalStopPending() {
    return externalStop;
  }

  private void consume(String line) {
    memory.line(line, lastCommand);
    if (line.contains("Guru Meditation")
        || line.startsWith("ESP-ROM:")
        || line.trim().equals("Rebooting...")
        || line.startsWith("rst:")) {
      bootObserved = true;
      block("Device boot/reset output detected. Reconnect and verify Bruce again.");
      return;
    }
    if (externalStop) {
      if (stage == Stage.WRITING || stage == Stage.BLOCKED) return;
      if ("Exiting interpreter...".equals(line)) externalExitSeen = true;
      // Stock js exit publishes its exit banner from the serial task before the
      // interpreter necessarily frees its context. This exact firmware line is
      // printed only after that cleanup; all three must follow our own write.
      if ("deinit interpreter:".equals(line)) externalDeinitSeen = true;
      if ("# ".equals(line)) {
        externalPromptSeen = true;
        prompts++;
      }
      if (externalExitSeen && externalPromptSeen && externalDeinitSeen && stage == Stage.WAITING) {
        externalInterpreter = externalStop = false;
        pending = null;
        stage = Stage.OPEN;
        completed = true;
        observedExternalExit = observedExternalDeinit = false;
        interpreterStopOutcome = "Interpreter cleanup, exit and CLI prompt observed";
        status = "JavaScript stopped; USB connection retained";
      }
      return;
    }
    if (verified && !mirror.busy() && stage != Stage.BLOCKED) {
      if ("Entering interpreter...".equals(line)) observeExternalStart();
      else if (externalInterpreter) {
        if ("Exiting interpreter...".equals(line)) observedExternalExit = true;
        if ("deinit interpreter:".equals(line)) observedExternalDeinit = true;
        if (observedExternalExit && observedExternalDeinit) {
          externalInterpreter = false;
          observedExternalExit = observedExternalDeinit = false;
        }
      }
    }
    if (stage == Stage.WRITING) return;
    if (stage == Stage.WAITING
        && mirror.busy()
        && !line.startsWith("BT_")
        && (line.contains("SyntaxError:")
            || line.contains("TypeError:")
            || line.contains("ReferenceError:")
            || line.contains("RangeError:")
            || line.contains("InternalError:"))) {
      block("Bruce interpreter rejected the script. Restart Bruce, then reconnect. No replay.");
      return;
    }
    if (stage == Stage.WAITING && mirror.busy()) {
      if ("# ".equals(line)) prompts++;
      mirror.line(line, receivedAt);
      if (mirror.failed) {
        block("Bruce rejected the capture command. No retry was sent.");
        return;
      }
      if (mirror.step == UsbMirrorBridge.Step.BODY) {
        stage = Stage.WRITING;
        deadline = receivedAt + 6500;
        status = "Transferring fixed capture script to RAM";
      } else if (!mirror.busy()) {
        pending = null;
        stage = Stage.OPEN;
        completed = true;
        status =
            mirror.probeFinished && "Check Bruce JavaScript capabilities".equals(lastCommand)
                ? "Firmware capability check complete · " + mirror.probeState()
                : mirror.active
                    ? "Capture script completed · waiting for screen data"
                    : "Capture stop acknowledged";
        if ("Capture stop acknowledged".equals(status)) {
          observedNativeCapture = false;
          nativeCaptureOwned = true;
        } else if (mirror.active) nativeCaptureOwned = true;
      }
      return;
    }
    if ("# ".equals(line)) {
      prompts++;
      if (stage == Stage.BLOCKED) {
        late++;
        return;
      }
      if (stage != Stage.WAITING) {
        unsolicited++;
        return;
      }
      if ("info".equals(pending)) {
        verified =
            versionSeen
                && boardSeen
                && !identityConflict
                && FirmwareCompatibility.supportsNavigationIdentity(version, board);
        if (!verified) {
          block("No supported Bruce device identity was confirmed. USB control remains locked.");
          return;
        }
      }
      if (THEME_QUERY.equals(pending)) {
        if (!java.util.Objects.equals(themeCandidate, themePath)) themeDigest = null;
        themePath = themeCandidate;
        themeReplies++;
        completedReadOnly = true;
      } else if (pending != null && pending.startsWith("md5 ")) {
        themeDigest = digestCandidate;
        digestReplies++;
        completedReadOnly = true;
      }
      if ("optionsJSON".equals(pending)) {
        menuReplies++;
        menuReplyAt = receivedAt;
        completedReadOnly = true;
      }
      status = "Firmware replied to " + pending;
      pending = null;
      stage = Stage.OPEN;
      completed = true;
      return;
    }
    if (stage == Stage.WAITING
        && THEME_QUERY.equals(pending)
        && line.startsWith("themeFile =")
        && line.length() <= 240) {
      themeCandidate = line.substring(11).trim();
    }
    if (stage == Stage.WAITING
        && pending != null
        && pending.startsWith("md5 ")
        && line.matches("[a-fA-F0-9]{32}"))
      digestCandidate = line.toLowerCase(java.util.Locale.ROOT);
    if (stage == Stage.WAITING
        && "optionsJSON".equals(pending)
        && line.startsWith("{")
        && line.endsWith("}")) menuJson = line;
    if (stage == Stage.WAITING && "info".equals(pending)) {
      String observedVersion = FirmwareCompatibility.parseBruceVersionLine(line);
      if (observedVersion != null) {
        if (versionSeen && !version.equals(observedVersion)) identityConflict = true;
        versionSeen = true;
        version = observedVersion;
      }
      if (line.startsWith("Device: ") && line.length() > 8 && line.length() <= 104) {
        String observed = line.substring(8).trim();
        if (boardSeen && !board.equals(observed)) identityConflict = true;
        boardSeen = true;
        board = observed;
      }
    }
  }

  private void observeExternalStart() {
    externalInterpreter = true;
    observedExternalExit = observedExternalDeinit = false;
  }

  void tick(long now) {
    if (expirePartialFrame(now)) return;
    if ((stage == Stage.WRITING || stage == Stage.WAITING) && now >= deadline)
      block(
          "Firmware reply timed out after "
              + lastCommand
              + ". No replay."
              + (mirror.busy() ? " Capture evidence: " + mirror.completionEvidence() : "")
              + " Reconnect after checking the device state.");
  }

  private boolean expirePartialFrame(long now) {
    if (stage != Stage.CLOSED
        && stage != Stage.BLOCKED
        && decoder.isPartial()
        && now - receivedAt >= FrameDecoder.PARTIAL_FRAME_TIMEOUT_MS) {
      decoder.reset();
      block("Incomplete screen packet expired. Reconnect before control; no replay.");
      return true;
    }
    return false;
  }

  void block(String reason) {
    if (stage == Stage.CLOSED || stage == Stage.BLOCKED) return;
    stage = Stage.BLOCKED;
    verified = false;
    pending = null;
    if (failure.equals("None")) failure = reason;
    status = "USB control stopped · " + reason;
  }
}
