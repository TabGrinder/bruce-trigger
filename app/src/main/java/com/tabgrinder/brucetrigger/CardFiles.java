package com.tabgrinder.brucetrigger;

import java.io.*;
import java.util.Arrays;
import java.util.List;

/** Operates on opaque provider IDs. Publishes only after a complete read-back. */
final class CardFiles {
  static final int MAX_FILE = 512000;

  static final class Node {
    final String id, name;
    final boolean directory;

    Node(String id, String name, boolean directory) {
      this.id = id;
      this.name = name;
      this.directory = directory;
    }
  }

  interface Tree {
    List<Node> children(Node dir) throws IOException;

    Node create(Node dir, String name, boolean directory) throws IOException;

    Node rename(Node node, String name) throws IOException;

    void remove(Node node) throws IOException;

    InputStream read(Node node) throws IOException;

    OutputStream write(Node node) throws IOException;
  }

  interface Assets {
    InputStream open(String file) throws IOException;
  }

  private final Tree tree;

  CardFiles(Tree tree) {
    this.tree = tree;
  }

  Node find(Node parent, String name) throws IOException {
    Node found = null;
    for (Node n : tree.children(parent)) {
      if (n.name.equalsIgnoreCase(name)) {
        if (found != null || !n.name.equals(name)) throw new IOException("Name collision: " + name);
        found = n;
      }
    }
    return found;
  }

  private Node directory(Node parent, String name, boolean create) throws IOException {
    Node d = find(parent, name);
    if (d == null && create) d = tree.create(parent, name, true);
    if (d == null || !d.directory)
      throw new IOException("Missing directory or type conflict: " + name);
    return d;
  }

  static byte[] bytes(InputStream source, int limit) throws IOException {
    if (source == null) throw new IOException("Document provider did not open the file.");
    try (InputStream in = source;
        ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      byte[] buf = new byte[4096];
      int n;
      while ((n = in.read(buf)) != -1) {
        if (n == 0 || n > limit - out.size())
          throw new IOException("Invalid read or file exceeds its limit.");
        out.write(buf, 0, n);
      }
      return out.toByteArray();
    }
  }

  private void check(Node node, byte[] expected) throws IOException {
    if (node == null
        || node.directory
        || !Arrays.equals(expected, bytes(tree.read(node), expected.length)))
      throw new IOException("File contents differ. Inspect the card before retrying.");
  }

  private void writeVerified(Node file, byte[] data) throws IOException {
    try (OutputStream out = tree.write(file)) {
      if (out == null) throw new IOException("Document provider refused the write.");
      out.write(data);
    }
    check(file, data);
  }

  private void requireAbsent(Node parent, String name) throws IOException {
    if (find(parent, name) != null)
      throw new IOException("Inspect existing " + name + " before retrying.");
  }

  String install(
      Node root, String group, String name, boolean theme, List<String> files, Assets source)
      throws IOException {
    String required = theme ? "Themes" : "BruceJS";
    if (!root.directory || !required.equals(root.name))
      throw new IOException("Select the " + required + " folder on the card.");
    Node parent = directory(root, group, true);
    return installItem(parent, name, theme, files, source);
  }

  void license(Node root, String group, String project, Assets source) throws IOException {
    installItem(
        directory(root, group, true),
        project + "-LICENSE.txt",
        false,
        java.util.Collections.singletonList(project + "-LICENSE"),
        source);
  }

  private String installItem(
      Node parent, String name, boolean theme, List<String> files, Assets source)
      throws IOException {
    Node existing = find(parent, name);
    String stageName = name + ".part";
    requireAbsent(parent, stageName);
    Node item = existing == null ? tree.create(parent, stageName, theme) : existing;
    if (theme != item.directory) throw new IOException("Destination type conflict: " + name);
    copyOrCheck(item, theme, files, source, existing == null);
    if (existing != null) return "Already installed. All packaged files match.";
    requireAbsent(parent, name);
    Node published = tree.rename(item, name);
    copyOrCheck(published, theme, files, source, false);
    return "Installed and verified.";
  }

  private void copyOrCheck(
      Node item, boolean theme, List<String> files, Assets source, boolean create)
      throws IOException {
    Node menu = theme ? directory(item, "menu", create) : null;
    for (String file : files) {
      byte[] data = bytes(source.open(file), MAX_FILE);
      Node target = item;
      if (theme) {
        boolean image = file.startsWith("menu/");
        String leaf = image ? file.substring(5) : file;
        Node dir = image ? menu : item;
        target = create ? tree.create(dir, leaf, false) : find(dir, leaf);
      }
      if (create) writeVerified(target, data);
      else check(target, data);
    }
  }

  void saveNote(Node root, String name, byte[] data, byte[] original) throws IOException {
    if (!root.directory || !"Notes".equals(root.name))
      throw new IOException("Select the Notes folder on the card.");
    PocketDocument.checkName(name);
    PocketDocument.read(data);
    Node previous = find(root, name);
    if (original == null) requireAbsent(root, name);
    else check(previous, original);
    String tmp = name + ".tmp", bak = name + ".bak";
    requireAbsent(root, tmp);
    requireAbsent(root, bak);
    Node staged = tree.create(root, tmp, false);
    writeVerified(staged, data);
    Node backup = null;
    if (original != null) {
      previous = find(root, name);
      check(previous, original);
      requireAbsent(root, bak);
      backup = tree.rename(previous, bak);
    }
    try {
      requireAbsent(root, name);
      check(tree.rename(staged, name), data);
    } catch (IOException failure) {
      if (backup != null && find(root, name) == null) tree.rename(backup, name);
      throw failure;
    }
    if (backup != null) {
      check(backup, original);
      tree.remove(backup);
    }
  }
}
