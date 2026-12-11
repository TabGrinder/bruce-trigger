package com.tabgrinder.brucetrigger;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

public final class ContentRegressionTest {
  private static int cases;

  private interface Trial {
    void run() throws IOException;
  }

  private static void bad(Trial t) throws Exception {
    try {
      t.run();
    } catch (IOException expected) {
      cases++;
      return;
    }
    throw new AssertionError("Expected rejection.");
  }

  private static void ok(boolean b) {
    if (!b) throw new AssertionError();
    cases++;
  }

  private static byte[] ascii(String s) {
    return s.getBytes(StandardCharsets.US_ASCII);
  }

  private static String repeat(char ch, int n) {
    char[] c = new char[n];
    Arrays.fill(c, ch);
    return new String(c);
  }

  private static class MemTree implements CardFiles.Tree {
    final Map<String, List<CardFiles.Node>> dirs = new HashMap<>();
    final Map<String, byte[]> files = new HashMap<>();
    String failRename, corruptWrite;

    CardFiles.Node root(String name) {
      CardFiles.Node n = new CardFiles.Node(name, name, true);
      dirs.put(n.id, new ArrayList<>());
      return n;
    }

    public List<CardFiles.Node> children(CardFiles.Node n) {
      return dirs.get(n.id);
    }

    public CardFiles.Node create(CardFiles.Node p, String name, boolean d) throws IOException {
      for (CardFiles.Node n : children(p))
        if (n.name.equalsIgnoreCase(name)) throw new IOException("duplicate");
      CardFiles.Node n = new CardFiles.Node(UUID.randomUUID().toString(), name, d);
      children(p).add(n);
      if (d) dirs.put(n.id, new ArrayList<>());
      else files.put(n.id, new byte[0]);
      return n;
    }

    public CardFiles.Node rename(CardFiles.Node n, String name) throws IOException {
      if (name.equals(failRename)) {
        failRename = null;
        throw new IOException("rename refused");
      }
      for (List<CardFiles.Node> nodes : dirs.values())
        if (nodes.remove(n)) {
          CardFiles.Node next = new CardFiles.Node(n.id, name, n.directory);
          nodes.add(next);
          return next;
        }
      throw new IOException("gone");
    }

    public void remove(CardFiles.Node n) {
      for (List<CardFiles.Node> nodes : dirs.values()) nodes.remove(n);
      files.remove(n.id);
    }

    public InputStream read(CardFiles.Node n) {
      return new ByteArrayInputStream(files.get(n.id));
    }

    public OutputStream write(CardFiles.Node n) {
      return new ByteArrayOutputStream() {
        @Override
        public void close() {
          files.put(n.id, n.name.equals(corruptWrite) ? ascii("broken") : toByteArray());
        }
      };
    }
  }

  private static void notes() throws Exception {
    String max = repeat('z', 160) + repeat('\n', 119) + repeat('x', 160);
    ok(PocketDocument.read(PocketDocument.encode(max, true)).text.equals(max));
    String limit =
        repeat('a', 160) + "\n" + repeat('b', 160) + "\n" + repeat('c', 73) + repeat('\n', 117);
    ok(limit.length() == 512 && PocketDocument.encode(limit, true).length == 631);
    ok(PocketDocument.read(ascii("a\r\n\t\r\n")).crlf);
    ok(PocketDocument.read(ascii("")).text.isEmpty());
    for (String s :
        new String[] {"a\rb", "a\n\r\n", repeat('\n', 120), repeat('x', 161), "a\0b", "\u007f"})
      bad(() -> PocketDocument.read(ascii(s)));
    bad(() -> PocketDocument.encode("ñ", false));
    bad(() -> PocketDocument.encode(limit + "x", false));
    for (String n :
        new String[] {"", "../x", "a~b", "x.", "x ", "x.BaK", "x.tmp", "nano.bjs", repeat('A', 84)})
      bad(() -> PocketDocument.checkName(n));
    PocketDocument.checkName(repeat('z', 83));
    MemTree tree = new MemTree();
    CardFiles store = new CardFiles(tree);
    CardFiles.Node root = tree.root("Notes");
    store.saveNote(root, "a.txt", ascii("A"), null);
    bad(() -> store.saveNote(root, "a.txt", ascii("B"), null));
    bad(() -> store.saveNote(root, "A.TXT", ascii("B"), null));
    bad(() -> store.saveNote(root, "a.txt", ascii("B"), ascii("old")));
    store.saveNote(root, "a.txt", ascii("B"), ascii("A"));
    ok(
        Arrays.equals(tree.files.get(store.find(root, "a.txt").id), ascii("B"))
            && root.directory
            && tree.children(root).size() == 1);
    tree.failRename = "a.txt";
    bad(() -> store.saveNote(root, "a.txt", ascii("C"), ascii("B")));
    ok(
        Arrays.equals(tree.files.get(store.find(root, "a.txt").id), ascii("B"))
            && store.find(root, "a.txt.tmp") != null);
    bad(() -> store.saveNote(root, "a.txt", ascii("D"), ascii("B")));
    tree.remove(store.find(root, "a.txt.tmp"));
    tree.create(root, "a.txt.bak", false);
    bad(() -> store.saveNote(root, "a.txt", ascii("D"), ascii("B")));
    tree.corruptWrite = "new.txt.tmp";
    bad(() -> store.saveNote(root, "new.txt", ascii("ok"), null));
    ok(store.find(root, "new.txt") == null);
  }

  private static void install() throws Exception {
    MemTree tree = new MemTree();
    CardFiles store = new CardFiles(tree);
    CardFiles.Node root = tree.root("Themes");
    List<String> files = Arrays.asList("menu/wifi.jpg", "theme.json");
    CardFiles.Assets source = f -> new ByteArrayInputStream(ascii(f));
    ok(store.install(root, "ADV", "02_halo", true, files, source).startsWith("Installed"));
    ok(store.install(root, "ADV", "02_halo", true, files, source).startsWith("Already"));
    CardFiles.Node group = store.find(root, "ADV"), theme = store.find(group, "02_halo");
    tree.files.put(store.find(theme, "theme.json").id, ascii("user edit"));
    bad(() -> store.install(root, "ADV", "02_halo", true, files, source));
    tree.corruptWrite = "wifi.jpg";
    bad(() -> store.install(root, "ADV", "03_star_wars", true, files, source));
    ok(store.find(group, "03_star_wars") == null && store.find(group, "03_star_wars.part") != null);
    bad(() -> store.install(root, "ADV", "03_star_wars", true, files, source));
    bad(
        () ->
            store.install(
                root, "Games", "foo.bjs", false, Collections.singletonList("foo.bjs"), source));
    CardFiles.Node js = tree.root("BruceJS");
    ok(
        store
            .install(js, "Games", "game.bjs", false, Collections.singletonList("game.bjs"), source)
            .startsWith("Installed"));
    bad(() -> CardFiles.bytes(new ByteArrayInputStream(new byte[632]), 631));
  }

  private static byte[] record(String path) {
    byte[] s = ascii(path), b = new byte[12 + s.length];
    b[0] = (byte) 170;
    b[1] = (byte) b.length;
    b[2] = 18;
    b[8] = 1;
    System.arraycopy(s, 0, b, 12, s.length);
    return b;
  }

  private static void images() {
    byte[] frame = record("/Themes/ADV/02_halo/menu/nrf.jpg");
    ok("adv/02_halo/menu/nrf.jpg".equals(ThemeRecord.key(frame, 240, 135)));
    frame[11] = 2;
    ok(ThemeRecord.key(frame, 240, 135) != null);
    frame[11] = 1;
    ok(ThemeRecord.key(frame, 240, 135) == null);
    frame[11] = 0;
    frame[8] = 2;
    ok(ThemeRecord.key(frame, 240, 135) == null);
    ok(ThemeRecord.key(record("/a/../02_halo/menu/nrf.jpg"), 240, 135) == null);
    ok(ThemeRecord.key(record("/a//02_halo/menu/nrf.jpg"), 240, 135) == null);
    ok(ThemeRecord.key(record("/Themes/02_halo/menu/nrf.jpg"), 135, 240) == null);
    ok(
        "cc1101/02_halo/menu/wire_tools.png"
            .equals(ThemeRecord.key(record("/Themes/02_halo/menu/wire_tools.png"), 320, 170)));
  }

  public static void main(String[] args) throws Exception {
    notes();
    install();
    images();
    System.out.println("PASS " + cases + " card transactions, note boundaries and theme records.");
  }
}
