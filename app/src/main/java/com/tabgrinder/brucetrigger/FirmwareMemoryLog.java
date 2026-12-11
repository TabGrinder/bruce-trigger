package com.tabgrinder.brucetrigger;

import java.util.ArrayDeque;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Bounded observations of stock printMemoryUsage, never a VM-memory estimate. */
final class FirmwareMemoryLog {
  private static final Pattern PSRAM = Pattern.compile("PSRAM: \\[Free: ([0-9]{1,10}), max alloc: ([0-9]{1,10})\\],");
  private static final Pattern RAM = Pattern.compile("RAM: \\[Free: ([0-9]{1,10}), max alloc: ([0-9]{1,10})\\]");
  private final ArrayDeque<String> entries = new ArrayDeque<>();
  private String phase, owner = "Unknown";
  private long psFree, psBlock;
  private int state;
  void line(String line, String command) {
    if (line.equals("init interpreter:") || line.equals("context created:") || line.equals("deinit interpreter:")) {
      if (line.equals("init interpreter:")) owner = command == null ? "Unknown" : DisplayText.deviceName(command);
      phase = line.substring(0, line.length() - 1); state = 1; return;
    }
    if (state == 0) return;
    Matcher fields = (state == 1 ? PSRAM : RAM).matcher(line);
    if (!fields.matches()) { if (!line.isEmpty()) state = 0; return; }
    long free = Long.parseLong(fields.group(1)), block = Long.parseLong(fields.group(2));
    if (free > 0xffffffffL || block > free) { state = 0; return; }
    if (state == 1) { psFree = free; psBlock = block; state = 2; }
    else {
      if (entries.size() == 6) entries.removeFirst();
      entries.addLast(owner + " / " + phase + ": RAM free=" + free + ", largest=" + block
          + "; PSRAM free=" + psFree + ", largest=" + psBlock);
      state = 0;
    }
  }
  String summary() { return entries.isEmpty() ? "No stock memory reports observed" : String.join("\n", entries); }
  void reset() { entries.clear(); state = 0; owner = "Unknown"; phase = null; }
}
