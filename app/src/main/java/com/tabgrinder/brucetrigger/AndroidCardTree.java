package com.tabgrinder.brucetrigger;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import java.io.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

final class AndroidCardTree implements CardFiles.Tree, Closeable {
  private static final ScheduledThreadPoolExecutor TIMER = new ScheduledThreadPoolExecutor(1);

  static {
    TIMER.setRemoveOnCancelPolicy(true);
  }

  private final long deadline = SystemClock.elapsedRealtime() + 45000;
  private final CancellationSignal signal = new CancellationSignal();
  private final ScheduledFuture<?> alarm;
  private ParcelFileDescriptor opened;
  private boolean expired;
  private final ContentResolver resolver;
  private final Uri tree;
  private final String[] columns = {
    Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE
  };

  AndroidCardTree(ContentResolver resolver, Uri tree) throws IOException {
    if (tree == null || !"content".equals(tree.getScheme()) || !DocumentsContract.isTreeUri(tree))
      throw new IOException("Select a folder with the system file picker.");
    this.resolver = resolver;
    this.tree = tree;
    alarm = TIMER.schedule(this::expire, 45, TimeUnit.SECONDS);
  }

  private void expire() {
    synchronized (this) {
      expired = true;
      if (opened != null)
        try {
          opened.close();
        } catch (IOException ignored) {
        }
    }
    signal.cancel();
  }

  @Override
  public void close() {
    alarm.cancel(false);
    expire();
  }

  private synchronized void checkTime() throws IOException {
    if (expired || SystemClock.elapsedRealtime() >= deadline)
      throw new IOException("Card operation timed out. Inspect the card before retrying.");
  }

  private ParcelFileDescriptor open(CardFiles.Node node, String mode) throws IOException {
    checkTime();
    ParcelFileDescriptor fd = resolver.openFileDescriptor(uri(node), mode, signal);
    if (fd == null) throw new IOException("File provider is unavailable.");
    synchronized (this) {
      try {
        checkTime();
      } catch (IOException timeout) {
        fd.close();
        throw timeout;
      }
      opened = fd;
    }
    return fd;
  }

  CardFiles.Node root() throws IOException {
    String id = DocumentsContract.getTreeDocumentId(tree);
    CardFiles.Node root = stat(DocumentsContract.buildDocumentUriUsingTree(tree, id));
    // Android's ExternalStorageProvider exposes volume:relative/path IDs. Other
    // providers have opaque IDs, so the user selects the card and top-level folder.
    if ("com.android.externalstorage.documents".equals(tree.getAuthority())) {
      int volume = id.indexOf(':');
      if (volume < 1 || !id.substring(volume + 1).equals(root.name))
        throw new IOException("Choose the top-level folder on the card.");
    }
    return root;
  }

  private Uri uri(CardFiles.Node n) {
    return DocumentsContract.buildDocumentUriUsingTree(tree, n.id);
  }

  private CardFiles.Node row(Cursor c) throws IOException {
    if (c.isNull(0) || c.isNull(1) || c.isNull(2))
      throw new IOException("Missing document metadata.");
    return new CardFiles.Node(
        c.getString(0), c.getString(1), Document.MIME_TYPE_DIR.equals(c.getString(2)));
  }

  private CardFiles.Node stat(Uri u) throws IOException {
    checkTime();
    if (u == null) throw new IOException("Card operation was refused. Inspect the destination.");
    try (Cursor c = resolver.query(u, columns, null, null, null, signal)) {
      if (c == null || !c.moveToFirst()) throw new IOException("Document is unavailable.");
      return row(c);
    }
  }

  public List<CardFiles.Node> children(CardFiles.Node n) throws IOException {
    checkTime();
    Uri u = DocumentsContract.buildChildDocumentsUriUsingTree(tree, n.id);
    ArrayList<CardFiles.Node> list = new ArrayList<>();
    try (Cursor c = resolver.query(u, columns, null, null, null, signal)) {
      if (c == null || c.getExtras().getBoolean(DocumentsContract.EXTRA_LOADING))
        throw new IOException("Directory listing is unavailable or incomplete.");
      while (c.moveToNext()) {
        checkTime();
        if (list.size() == 4096) throw new IOException("Folder contains more than 4096 entries.");
        list.add(row(c));
      }
    }
    return list;
  }

  private CardFiles.Node exact(Uri u, String name, boolean dir) throws IOException {
    CardFiles.Node node = stat(u);
    if (!node.name.equals(name) || node.directory != dir)
      throw new IOException(
          "The provider changed the requested name or type. Inspect " + node.name);
    return node;
  }

  private static String contentType(String name) {
    if (name.endsWith(".jpg")) return "image/jpeg";
    if (name.endsWith(".png")) return "image/png";
    if (name.endsWith(".json")) return "application/json";
    return "application/octet-stream";
  }

  public CardFiles.Node create(CardFiles.Node dir, String name, boolean folder) throws IOException {
    checkTime();
    return exact(
        DocumentsContract.createDocument(
            resolver, uri(dir), folder ? Document.MIME_TYPE_DIR : contentType(name), name),
        name,
        folder);
  }

  public CardFiles.Node rename(CardFiles.Node node, String name) throws IOException {
    checkTime();
    return exact(DocumentsContract.renameDocument(resolver, uri(node), name), name, node.directory);
  }

  public void remove(CardFiles.Node n) throws IOException {
    checkTime();
    if (!DocumentsContract.deleteDocument(resolver, uri(n)))
      throw new IOException("Saved. Inspect the remaining backup.");
  }

  public InputStream read(CardFiles.Node n) throws IOException {
    return new ParcelFileDescriptor.AutoCloseInputStream(open(n, "r"));
  }

  public OutputStream write(CardFiles.Node n) throws IOException {
    return new ParcelFileDescriptor.AutoCloseOutputStream(open(n, "wt"));
  }
}
