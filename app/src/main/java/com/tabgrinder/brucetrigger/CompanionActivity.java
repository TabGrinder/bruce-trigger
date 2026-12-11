package com.tabgrinder.brucetrigger;

import android.app.Activity;
import android.content.Intent;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.text.InputType;
import android.view.View;
import android.widget.*;
import java.io.IOException;
import java.io.InputStream;
import java.util.*;
import java.util.concurrent.*;

/** Offline content for an SD card mounted in Android DocumentsUI. */
public final class CompanionActivity extends Activity {
  private static final int INSTALL = 510, NOTES = 511;
  private static final ExecutorService IO =
      new ThreadPoolExecutor(1, 1, 15, TimeUnit.SECONDS, new SynchronousQueue<Runnable>());
  private final Handler ui = new Handler(Looper.getMainLooper());
  private LinearLayout page;
  private TextView status;
  private CompanionCatalog catalog;
  private String profile = "", pending = "", draftName = "";
  private Uri notesUri;
  private byte[] original;
  private boolean crlf, busy, editing;
  private EditText filename, document;
  private final Runnable slow = () -> status.setText(R.string.card_wait);

  @Override
  public void onCreate(Bundle state) {
    super.onCreate(state);
    if (state != null) {
      profile = state.getString("profile", "");
      pending = state.getString("pending", "");
      notesUri = state.getParcelable("notes");
      original = state.getByteArray("original");
      crlf = state.getBoolean("crlf");
    }
    try {
      catalog = CompanionCatalog.load(getAssets());
      if (state != null && state.getBoolean("editing") && notesUri != null) {
        draftName = state.getString("opened", "");
        editor(state.getString("filename", ""), state.getString("draft", ""));
      } else home();
    } catch (IOException e) {
      screen("Companion content");
      error(e);
    }
  }

  @Override
  protected void onSaveInstanceState(Bundle out) {
    super.onSaveInstanceState(out);
    out.putString("profile", profile);
    out.putString("pending", pending);
    out.putParcelable("notes", notesUri);
    out.putBoolean("editing", editing);
    out.putBoolean("crlf", crlf);
    if (editing) {
      out.putString("opened", draftName);
      out.putByteArray("original", original);
      out.putString("filename", filename.getText().toString());
      out.putString("draft", document.getText().toString());
    }
  }

  @Override
  protected void onDestroy() {
    ui.removeCallbacks(slow);
    super.onDestroy();
  }

  private void screen(String title) {
    editing = false;
    ScrollView scroller = new ScrollView(this);
    page = new LinearLayout(this);
    page.setOrientation(LinearLayout.VERTICAL);
    int pad = Math.round(16 * getResources().getDisplayMetrics().density);
    page.setPadding(pad, pad, pad, pad);
    scroller.addView(page);
    setContentView(scroller);
    TextView heading = label(title);
    heading.setTextSize(24);
    status = label("");
    status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
  }

  private TextView label(String text) {
    TextView view = new TextView(this);
    view.setText(text);
    view.setTextSize(16);
    page.addView(view);
    return view;
  }

  private void button(String title, Runnable click) {
    Button b = new Button(this);
    b.setText(title);
    b.setAllCaps(false);
    b.setFilterTouchesWhenObscured(true);
    b.setOnClickListener(
        v -> {
          if (!busy) click.run();
        });
    page.addView(b);
  }

  private void home() {
    screen("Companion content");
    label(
        "Choose the board printed on your device. Insert its microSD in an Android-compatible"
            + " reader to install files.");
    button("M5Stack Cardputer-ADV", () -> choose("adv"));
    button("LILYGO T-Embed CC1101", () -> choose("standard"));
    button("LILYGO T-Embed CC1101 Plus", () -> choose("plus"));
    button("Third-party notices", this::notices);
    button("Return to remote", this::finish);
  }

  private void choose(String selected) {
    profile = selected;
    screen(
        "adv".equals(profile)
            ? "Cardputer-ADV"
            : "standard".equals(profile) ? "T-Embed CC1101" : "T-Embed CC1101 Plus");
    if ("adv".equals(profile)) {
      button("Install Pocket Buffer", () -> list("Editor"));
      button("Pocket Buffer notes", () -> pick(NOTES));
    }
    button("Arcade games", () -> list("Games"));
    if (!"standard".equals(profile)) button("Firmware themes", () -> list("Themes"));
    button("Choose another board", this::home);
  }

  private void list(String kind) {
    screen(kind);
    String board = "adv".equals(profile) ? "adv" : "cc1101";
    for (CompanionCatalog.Entry e : catalog.entries)
      if (e.board.equals(board) && e.kind.equals(kind)) button(e.title, () -> detail(e));
    button("Back to board", () -> choose(profile));
  }

  private void detail(CompanionCatalog.Entry e) {
    screen(e.title);
    label(e.path() + (e.theme() ? "/theme.json" : ""));
    String how =
        e.theme()
            ? "On Bruce, choose Config → UI Theme → SD Card and select theme.json. Choose Default"
                + " to restore the stock menu."
            : "On Bruce 1.17, choose Files → SD Card, select the installed .bjs and choose JS"
                + " Script Run. Release the launch button.";
    label(how);
    if (e.kind.equals("Editor"))
      label(
          "Type on the Cardputer keyboard. G0 then O saves, G0 then R opens and G0 then X exits.");
    if (e.kind.equals("Games"))
      label(e.controls + (e.board.equals("adv") ? " Esc exits." : " Back opens the pause menu."));
    if (e.theme()) {
      try (InputStream in = getAssets().open(e.prefix + "/" + e.files.get(0))) {
        ImageView image = new ImageView(this);
        image.setAdjustViewBounds(true);
        image.setImageBitmap(BitmapFactory.decodeStream(in));
        image.setContentDescription(e.title + " WiFi menu art");
        page.addView(image);
      } catch (IOException ex) {
        error(ex);
      }
    }
    button(
        "Install on card",
        () -> {
          pending = e.prefix;
          pick(INSTALL);
        });
    button("Back to " + e.kind, () -> list(e.kind));
  }

  private void pick(int request) {
    String root = request == NOTES ? "Notes" : entry() == null ? "" : entry().root();
    new GuardedDialogBuilder(this)
        .setTitle("Select /" + root + " on the microSD")
        .setMessage(
            "Create this folder at the card root if needed, open it, and choose Use this folder."
                + " Eject the card from Bruce before mounting it here.")
        .setNegativeButton("Cancel", null)
        .setPositiveButton(
            "Choose folder",
            (d, w) -> {
              try {
                startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), request);
              } catch (android.content.ActivityNotFoundException ex) {
                error(ex);
              }
            })
        .show();
  }

  private CompanionCatalog.Entry entry() {
    for (CompanionCatalog.Entry e : catalog.entries) if (e.prefix.equals(pending)) return e;
    return null;
  }

  @Override
  protected void onActivityResult(int req, int res, Intent data) {
    super.onActivityResult(req, res, data);
    if ((req != INSTALL && req != NOTES) || res != RESULT_OK) return;
    Uri uri = data == null ? null : data.getData();
    if (uri == null || !"content".equals(uri.getScheme())) {
      error(new IOException("Folder selection interrupted."));
      return;
    }
    if (req == NOTES) {
      notesUri = uri;
      notes();
      return;
    }
    CompanionCatalog.Entry e = entry();
    if (e == null) {
      error(new IOException("Choose the item again."));
      return;
    }
    work(
        () -> {
          String msg;
          try (AndroidCardTree card = card(uri)) {
            CardFiles.Node root = card.root();
            if (!e.root().equals(root.name) || !root.directory)
              throw new IOException("Select /" + e.root() + " on the card.");
            CardFiles installer = new CardFiles(card);
            String project =
                e.theme()
                    ? "bruce-firmware-themes"
                    : e.kind.equals("Games") ? "bruce-arcade" : "pocket-buffer";
            installer.license(
                root, e.group, project, leaf -> getAssets().open("companion/" + leaf));
            msg =
                installer.install(
                    root,
                    e.group,
                    e.item,
                    e.theme(),
                    e.files,
                    leaf -> getAssets().open(e.prefix + "/" + leaf));
          }
          return () -> {
            detail(e);
            status.setText(getString(R.string.card_installed, msg, e.path()));
          };
        });
  }

  private AndroidCardTree card(Uri uri) throws IOException {
    return new AndroidCardTree(getContentResolver(), uri);
  }

  private void notes() {
    work(
        () -> {
          List<String> names = new ArrayList<>();
          try (AndroidCardTree card = card(notesUri)) {
            CardFiles.Node root = card.root();
            if (!"Notes".equals(root.name))
              throw new IOException("Select the Notes folder at the card root.");
            for (CardFiles.Node node : card.children(root))
              if (!node.directory) names.add(node.name);
          }
          Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
          return () -> {
            screen("Pocket Buffer notes");
            label(
                names.size()
                    + " files in /Notes. Enter an exact filename to open it, or start a new note.");
            EditText name = field("Filename", "", 83, false);
            button("Open note", () -> openNote(name.getText().toString()));
            button(
                "New note",
                () -> {
                  original = null;
                  crlf = false;
                  draftName = "";
                  editor("", "");
                });
            if (!names.isEmpty())
              label(
                  android.text.TextUtils.join("\n", names.subList(0, Math.min(100, names.size()))));
            if (names.size() > 100)
              label("Showing the first 100 names. Any exact filename can be opened.");
            button("Back to board", () -> choose(profile));
          };
        });
  }

  private void openNote(String name) {
    work(
        () -> {
          PocketDocument.checkName(name);
          byte[] bytes;
          try (AndroidCardTree card = card(notesUri)) {
            CardFiles.Node file = new CardFiles(card).find(card.root(), name);
            if (file == null || file.directory) throw new IOException("File not found.");
            bytes = CardFiles.bytes(card.read(file), PocketDocument.MAX_DISK);
          }
          PocketDocument note = PocketDocument.read(bytes);
          return () -> {
            original = bytes;
            draftName = name;
            crlf = note.crlf;
            editor(name, note.text);
          };
        });
  }

  private EditText field(String hint, String value, int limit, boolean multi) {
    EditText f = new EditText(this);
    f.setHint(hint);
    f.setInputType(
        InputType.TYPE_CLASS_TEXT
            | (multi ? InputType.TYPE_TEXT_FLAG_MULTI_LINE : 0)
            | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
    f.setSingleLine(!multi);
    if (multi) f.setMinLines(5);
    f.setFilters(new InputFilter[] {new InputFilter.LengthFilter(limit)});
    f.setText(value);
    page.addView(f);
    return f;
  }

  private void editor(String name, String text) {
    screen("Pocket Buffer note");
    editing = true;
    filename = field("Filename in /Notes", name, 83, false);
    label("512 logical bytes · 120 lines · 160 characters per line · " + (crlf ? "CRLF" : "LF"));
    document = field("ASCII text", text, 1024, true);
    button(
        "Save and verify",
        () -> {
          String dest = filename.getText().toString(), value = document.getText().toString();
          byte[] baseline = dest.equals(draftName) ? original : null;
          work(
              () -> {
                byte[] bytes = PocketDocument.encode(value, crlf);
                try (AndroidCardTree card = card(notesUri)) {
                  new CardFiles(card).saveNote(card.root(), dest, bytes, baseline);
                }
                return () -> {
                  original = bytes;
                  draftName = dest;
                  status.setText(getString(R.string.card_saved, dest));
                };
              });
        });
    button("Close note", this::leaveNote);
  }

  private void leaveNote() {
    boolean changed;
    try {
      changed =
          !Arrays.equals(
                  original == null ? new byte[0] : original,
                  PocketDocument.encode(document.getText().toString(), crlf))
              || !filename.getText().toString().equals(draftName);
    } catch (IOException invalid) {
      changed = true;
    }
    if (!changed) {
      notes();
      return;
    }
    new GuardedDialogBuilder(this)
        .setTitle("Discard unsaved changes?")
        .setPositiveButton("Discard", (d, w) -> notes())
        .setNegativeButton("Keep editing", null)
        .show();
  }

  @Override
  public void onBackPressed() {
    if (busy) return;
    if (editing) leaveNote();
    else super.onBackPressed();
  }

  private void notices() {
    try {
      StringBuilder text = new StringBuilder();
      for (String n : new String[] {"pocket-buffer", "bruce-arcade", "bruce-firmware-themes"})
        text.append(n)
            .append("\n")
            .append(
                new String(
                    CardFiles.bytes(getAssets().open("companion/" + n + "-LICENSE"), 8192),
                    java.nio.charset.StandardCharsets.UTF_8))
            .append("\n\n");
      new GuardedDialogBuilder(this)
          .setTitle("Content licenses")
          .setMessage(text)
          .setPositiveButton("Close", null)
          .show();
    } catch (IOException ex) {
      error(ex);
    }
  }

  private void error(Exception ex) {
    status.setText(
        getString(
            R.string.card_error,
            ex.getMessage() == null ? getString(R.string.card_access) : ex.getMessage()));
  }

  private interface Task {
    Runnable run() throws IOException;
  }

  private void work(Task task) {
    if (busy) return;
    busy = true;
    status.setText(R.string.card_check);
    if (editing) {
      document.setEnabled(false);
      filename.setEnabled(false);
    }
    ui.postDelayed(slow, 12000);
    try {
      IO.execute(
          () -> {
            Runnable result;
            try {
              result = task.run();
            } catch (IOException | RuntimeException ex) {
              result = () -> error(ex);
            }
            final Runnable done = result;
            ui.post(
                () -> {
                  if (!isDestroyed()) {
                    endWork();
                    done.run();
                  }
                });
          });
    } catch (RejectedExecutionException ex) {
      endWork();
      status.setText(R.string.card_busy);
    }
  }

  private void endWork() {
    busy = false;
    ui.removeCallbacks(slow);
    if (editing) {
      document.setEnabled(true);
      filename.setEnabled(true);
    }
  }
}
