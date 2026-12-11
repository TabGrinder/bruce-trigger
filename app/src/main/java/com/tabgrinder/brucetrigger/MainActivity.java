package com.tabgrinder.brucetrigger;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.hardware.usb.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.JSONObject;

public final class MainActivity extends Activity implements TransportListener {
  private static final int BG = FusionTheme.BACKGROUND,
      PANEL = FusionTheme.PANEL,
      INK = FusionTheme.TEXT,
      MUTED = FusionTheme.MUTED,
      ACCENT = FusionTheme.CYAN;
  private DeviceStore store;
  private SessionStore sessions;
  private UsbController usb;
  private EncoderControl encoderControl;

  private boolean linkReady() {
    return usb.isReady();
  }

  private boolean linkIdle() {
    return usb.commandIdle();
  }

  private int linkToken() {
    return usb.sessionToken();
  }

  private boolean linkMatches(int t) {
    return usb.matchesSession(t);
  }

  private void closeLinks(String reason) {
    cancelConnect();
    usb.closeSafely(reason);
  }

  private static final int FLOW_IDLE = 0,
      FLOW_CONNECT = 1,
      FLOW_VERIFY = 2,
      FLOW_INITIAL_MENU = 3,
      FLOW_INITIAL_MENU_WAIT = 4,
      FLOW_PROBE = 5,
      FLOW_NATIVE = 6,
      FLOW_ORPHAN_STOP = 7,
      FLOW_WAIT_SCRIPT_EXIT = 8,
      FLOW_CHECK_STOP = 9,
      FLOW_WAIT_STOP_MENU = 10,
      FLOW_STOP = 11,
      FLOW_THEME = 12,
      FLOW_THEME_WAIT = 13;
  private boolean menuDisplay;
  private long seenMenu, nextMenuPoll, nextThemePoll, lastMenuReplyAt, seenTheme;
  private String checkedManifest, displayedMenuSignature, lastMenuReport = "None";
  private final Runnable menuRefresh = this::refreshMenu;

  private boolean expandedMirror, interpreterStartConfirmed;
  private long selectionQuerySeen;
  private int connectStep, connectToken;
  private long connectDeadline;
  private final Runnable connectTick = this::advanceConnect;
  private MirrorView mirror;
  private final NativeMirrorStream mirrorStream = new NativeMirrorStream();
  private FrameDecoder decoder;
  private LinearLayout root, page, nav;
  private TextView connectionText,
      screenText,
      consoleText,
      inputText,
      usbStatusText,
      deviceSubtitle;
  private LinearLayout remoteKeys;
  private Button connectAction;
  private AlertDialog controlDialog;
  private final Set<AlertDialog> ownedDialogs =
      Collections.newSetFromMap(new WeakHashMap<AlertDialog, Boolean>());
  private final Handler ui = new Handler(Looper.getMainLooper());
  private String mainSection = "Remote";
  private String active = "Remote",
      status = "Disconnected",
      detail = "Connect a Bruce device to begin.";
  private final ConsoleBuffer console = new ConsoleBuffer();
  private boolean foreground, mirrorRequested, navigationOnly;
  private static final int NOTES_PAGE_SIZE = 20, EXPORT_NOTE_REQUEST = 200;
  private int sessionOffset = 0, renderGeneration = 0, noteRequestId = 0;
  private boolean resumed = false;
  private boolean deviceScreenControl = false;
  private int malformed = 0;
  private int screenPackets = 0, geometryPackets = 0;
  private long lastNotification = 0;
  private String pendingExportId;
  private static final java.util.concurrent.ExecutorService exportIO =
      new java.util.concurrent.ThreadPoolExecutor(
          1,
          1,
          0,
          java.util.concurrent.TimeUnit.MILLISECONDS,
          new java.util.concurrent.SynchronousQueue<Runnable>());
  private static final Handler EXPORT_UI = new Handler(Looper.getMainLooper());
  private static final java.util.concurrent.ExecutorService notesIO =
      new java.util.concurrent.ThreadPoolExecutor(
          1,
          1,
          0,
          java.util.concurrent.TimeUnit.MILLISECONDS,
          new java.util.concurrent.ArrayBlockingQueue<Runnable>(8));
  private final Runnable tick =
      new Runnable() {
        public void run() {
          refreshMenu();
          updateScreenStatus();
          if (foreground) ui.postDelayed(this, 1000);
        }
      };

  @Override
  public void onCreate(Bundle state) {
    super.onCreate(state);
    if (state != null) {
      pendingExportId = state.getString("pendingExportId");
      String restored = state.getString("activeTab", "Remote");
      mainSection = "Device".equals(state.getString("mainSection")) ? "Device" : "Remote";
      if (Arrays.asList("Device", "Remote", "Diagnostics", "Saved notes").contains(restored))
        active = restored;
      if (active.equals("Remote") || active.equals("Device")) mainSection = active;
      sessionOffset = Math.max(0, state.getInt("sessionOffset", 0));
      expandedMirror = state.getBoolean("expandedMirror", false);
    }
    store = new DeviceStore(this);
    sessions = new SessionStore(this);
    mirror = new MirrorView(this);
    mirror.setScalingMode(store.scalingMode());
    usb = new UsbController(this, new SelectedTransportListener(this, () -> !isDestroyed()));
    decoder =
        new FrameDecoder(
            new FrameDecoder.Sink() {
              public void frame(byte[] packet) {
                if (!usb.isReady()
                    || !mirrorRequested
                    || !usb.session.mirror.acceptsFrames(SystemClock.elapsedRealtime())) return;
                byte[] accepted = mirrorStream.accept(packet, SystemClock.elapsedRealtime());
                if (accepted == null) return;
                if (mirror.apply(accepted)) {
                  if ((accepted[2] & 255) == 99) geometryPackets++;
                  else screenPackets++;
                }
                scheduleOutput();
              }

              public void line(String t) {
                if (t.contains("Guru Meditation") || t.trim().equals("Rebooting...")) {
                  mirrorRequested = false;
                  mirrorStream.invalidate();
                  mirror.clearScreen();
                }
                if (!t.startsWith("BT_")) appendConsole(t);
              }

              public void malformed() {
                mirrorStream.invalidate();
                malformed++;
              }
            });
    root = new LinearLayout(this);
    root.setOrientation(LinearLayout.VERTICAL);
    root.setBackgroundColor(BG);
    root.setOnApplyWindowInsetsListener(
        (v, in) -> {
          v.setPadding(
              in.getSystemWindowInsetLeft(),
              in.getSystemWindowInsetTop(),
              in.getSystemWindowInsetRight(),
              in.getSystemWindowInsetBottom());
          return in.consumeSystemWindowInsets();
        });
    setContentView(root);
    render();
  }

  @Override
  protected void onStart() {
    super.onStart();
    foreground = true;
    ui.post(tick);
    if ("Saved notes".equals(active)) render();
  }

  @Override
  protected void onResume() {
    super.onResume();
    resumed = true;
  }

  @Override
  public void onConfigurationChanged(android.content.res.Configuration configuration) {
    super.onConfigurationChanged(configuration);
    // Layout changes retain the current USB session and its evidence.
    render();
  }

  @Override
  protected void onPause() {
    resumed = false;
    cancelUserInput();
    usb.cancelQueuedCommands();
    super.onPause();
  }

  @Override
  protected void onStop() {
    foreground = false;
    root.setKeepScreenOn(false);
    ui.removeCallbacks(tick);
    ui.removeCallbacks(menuRefresh);
    menuDisplay = false;
    ui.removeCallbacks(refreshOutput);
    refreshPending = false;
    cancelConnect();
    usb.closeSafely("App left foreground");
    mirrorStream.clearScreen();
    decoder.reset();
    mirror.clearScreen();
    mirrorRequested = false;
    super.onStop();
  }

  @Override
  protected void onDestroy() {
    foreground = resumed = false;
    for (AlertDialog dialog : new ArrayList<>(ownedDialogs)) dialog.dismiss();
    ownedDialogs.clear();
    cancelConnect();
    usb.destroy();
    ui.removeCallbacksAndMessages(null);
    super.onDestroy();
  }

  void trackDialog(AlertDialog dialog) {
    ownedDialogs.add(dialog);
  }

  @Override
  protected void onSaveInstanceState(Bundle out) {
    super.onSaveInstanceState(out);
    if (pendingExportId != null) out.putString("pendingExportId", pendingExportId);
    out.putString("activeTab", active);
    out.putString("mainSection", mainSection);
    out.putInt("sessionOffset", sessionOffset);
    out.putBoolean("expandedMirror", expandedMirror);
  }

  @Override
  public void onBackPressed() {
    if (expandedMirror) {
      expandedMirror = false;
      render();
    } else if (active.equals("Diagnostics") || active.equals("Saved notes")) {
      active = mainSection;
      render();
    } else if (active.equals("Device")) {
      active = mainSection = "Remote";
      render();
    } else super.onBackPressed();
  }

  private void openSection(String section) {
    if (active.equals("Remote") || active.equals("Device")) mainSection = active;
    active = section;
    render();
  }

  private void secondaryBack() {
    action("Back to " + mainSection, "", this::onBackPressed);
  }

  private int dp(float x) {
    return Math.round(x * getResources().getDisplayMetrics().density);
  }

  private GradientDrawable background(int c, int radius) {
    GradientDrawable d = new GradientDrawable();
    d.setColor(c);
    d.setCornerRadius(dp(radius));
    return d;
  }

  private TextView text(String value, int sp, int color) {
    TextView t = new TextView(this);
    t.setText(value);
    t.setTextSize(sp);
    t.setTextColor(color);
    t.setPadding(0, dp(5), 0, dp(5));
    return t;
  }

  private Button button(String label, Runnable run) {
    Button b = new Button(this);
    b.setText(label);
    b.setAllCaps(false);
    b.setFilterTouchesWhenObscured(true);
    b.setTextSize(14);
    b.setTextColor(INK);
    b.setMinHeight(dp(48));
    b.setBackground(FusionTheme.surface(getResources().getDisplayMetrics().density, false, false));
    b.setPadding(dp(8), dp(4), dp(8), dp(4));
    b.setOnClickListener(v -> run.run());
    return b;
  }

  private LinearLayout row() {
    LinearLayout r = new LinearLayout(this);
    r.setOrientation(LinearLayout.HORIZONTAL);
    r.setGravity(Gravity.CENTER_VERTICAL);
    r.setPadding(0, dp(5), 0, dp(5));
    return r;
  }

  private void weighted(LinearLayout r, View v) {
    LinearLayout.LayoutParams p =
        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
    p.setMargins(dp(3), dp(3), dp(3), dp(3));
    r.addView(v, p);
  }

  private void gap() {
    page.addView(new View(this), new LinearLayout.LayoutParams(1, dp(12)));
  }

  private void note(String s) {
    page.addView(text(s, 13, MUTED));
  }

  private void action(String title, String subtitle, Runnable run) {
    Button b = button(title, run);
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
    p.setMargins(0, dp(7), 0, 0);
    page.addView(b, p);
    if (!subtitle.isEmpty()) note(subtitle);
  }

  private void render() {
    renderGeneration++;
    connectionText = null;
    connectAction = null;
    screenText = null;
    consoleText = null;
    inputText = null;
    encoderControl = null;
    remoteKeys = null;
    usbStatusText = null;
    deviceSubtitle = null;
    root.removeAllViews();
    mirror.setExpanded(expandedMirror && active.equals("Remote"));
    if (expandedMirror && active.equals("Remote")) {
      renderExpandedMirror();
      return;
    }
    LinearLayout top = row();
    top.setPadding(dp(16), dp(6), dp(10), dp(6));
    LinearLayout identity = new LinearLayout(this);
    identity.setOrientation(LinearLayout.VERTICAL);
    identity.setGravity(Gravity.CENTER_VERTICAL);
    identity.addView(new BrandView(this), new LinearLayout.LayoutParams(-1, dp(28)));
    deviceSubtitle = text("USB device", 11, MUTED);
    deviceSubtitle.setPadding(0, dp(2), 0, 0);
    deviceSubtitle.setSingleLine(true);
    deviceSubtitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
    deviceSubtitle.setTypeface(Typeface.MONOSPACE);
    identity.addView(deviceSubtitle, new LinearLayout.LayoutParams(-1, -2));
    LinearLayout.LayoutParams titleSpace = new LinearLayout.LayoutParams(0, -2, 1);
    titleSpace.setMargins(0, 0, dp(8), 0);
    top.addView(identity, titleSpace);
    if (active.equals("Remote")) {
      connectAction = button("CONNECT", this::connectUsb);
      connectAction.setTextSize(11);
      connectAction.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
      connectAction.setTextColor(ACCENT);
      connectAction.setMinWidth(0);
      top.addView(connectAction, new LinearLayout.LayoutParams(dp(100), -2));
    }
    ImageButton settings = new ImageButton(this);
    settings.setImageDrawable(new AppIcon("Settings", INK));
    settings.setScaleType(ImageView.ScaleType.FIT_CENTER);
    settings.setPadding(dp(13), dp(13), dp(13), dp(13));
    settings.setBackground(
        FusionTheme.surface(getResources().getDisplayMetrics().density, false, false));
    settings.setContentDescription("Settings");
    settings.setFilterTouchesWhenObscured(true);
    settings.setOnClickListener(v -> settings());
    LinearLayout.LayoutParams gear = new LinearLayout.LayoutParams(dp(48), dp(48));
    gear.setMargins(dp(6), 0, 0, 0);
    top.addView(settings, gear);
    root.addView(top);
    ScrollView scroll = new RemoteLayout.ViewportScroll(this);
    page = active.equals("Remote") ? new RemoteLayout(this) : new LinearLayout(this);
    page.setOrientation(LinearLayout.VERTICAL);
    page.setPadding(dp(12), dp(4), dp(12), dp(8));
    scroll.addView(page);
    root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
    if (active.equals("Remote")) remote();
    else if (active.equals("Device")) devicePage();
    else if (active.equals("Saved notes")) savedNotesPage();
    else diagnosticsPage();
    View divider = new View(this);
    divider.setBackgroundColor(FusionTheme.EDGE);
    root.addView(divider, new LinearLayout.LayoutParams(-1, dp(1)));
    nav = row();
    nav.setPadding(dp(4), 0, dp(4), 0);
    nav.setBackgroundColor(BG);
    for (String tab : new String[] {"Remote", "Device"}) {
      AppNavButton item = new AppNavButton(this, tab, tab.equals(mainSection));
      item.setOnClickListener(
          v -> {
            active = mainSection = tab;
            render();
          });
      nav.addView(item, new LinearLayout.LayoutParams(0, -1, 1));
    }
    int navHeight = dp(60 + 16 * Math.max(0, getResources().getConfiguration().fontScale - 1));
    root.addView(nav, new LinearLayout.LayoutParams(-1, navHeight));
    updateScreenStatus();
  }

  /** Reparent the existing view; expanding does not close, reopen or replay USB commands. */
  private void renderExpandedMirror() {
    LinearLayout bar = row();
    bar.setPadding(dp(8), 0, dp(8), 0);
    weighted(
        bar,
        button(
            "Back",
            () -> {
              expandedMirror = false;
              render();
            }));
    weighted(bar, button("Display", this::displayOptions));
    weighted(bar, button("Status", this::screenStatus));
    root.addView(bar);
    if (mirror.getParent() instanceof ViewGroup)
      ((ViewGroup) mirror.getParent()).removeView(mirror);
    root.addView(mirror, new LinearLayout.LayoutParams(-1, 0, 1));
    remoteKeys = row();
    remoteKeys.setPadding(dp(4), 0, dp(4), 0);
    String[] names = {"PREV", "NEXT", "SELECT", "EXIT"},
        commands = {"nav prev", "nav next", "nav select", "nav esc"};
    for (int i = 0; i < names.length; i++) {
      final String command = commands[i];
      Button key = new Button(this);
      key.setText(names[i]);
      key.setTextColor(INK);
      key.setTextSize(12);
      key.setAllCaps(false);
      key.setMinHeight(dp(48));
      key.setFilterTouchesWhenObscured(true);
      key.setBackground(
          FusionTheme.surface(getResources().getDisplayMetrics().density, true, false));
      key.setOnClickListener(v -> send(command));
      weighted(remoteKeys, key);
    }
    root.addView(remoteKeys);
    inputText = text("", 12, MUTED);
    inputText.setMaxLines(2);
    inputText.setPadding(dp(12), dp(4), dp(12), dp(4));
    root.addView(inputText);
    updateScreenStatus();
  }

  private void displayOptions() {
    String[] modes = {
      "Auto — fit to screen", "Crisp — whole-pixel enlargement", "Smooth — fit with filtering"
    };
    new GuardedDialogBuilder(this)
        .setTitle("Mirror display")
        .setSingleChoiceItems(
            modes,
            mirror.scalingMode(),
            (d, i) -> {
              store.scalingMode(i);
              mirror.setScalingMode(i);
            })
        .setPositiveButton(
            expandedMirror ? "Compact view" : "Expand mirror",
            (d, w) -> {
              expandedMirror = !expandedMirror;
              active = mainSection = "Remote";
              render();
            })
        .setNegativeButton("Done", null)
        .show();
  }

  private void connectRow() {
    LinearLayout r = row();
    LinearLayout labels = new LinearLayout(this);
    labels.setOrientation(LinearLayout.VERTICAL);
    labels.addView(text("Bruce Device", 18, INK));
    connectionText = text(status, 12, MUTED);
    labels.addView(connectionText);
    r.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
    connectAction = button("CONNECT", this::connectUsb);
    r.addView(connectAction);
    page.addView(r);
    updateScreenStatus();
  }

  private void remote() {
    if (mirror.getParent() instanceof ViewGroup)
      ((ViewGroup) mirror.getParent()).removeView(mirror);
    FrameLayout bezel = new FrameLayout(this);
    bezel.setBackground(
        FusionTheme.surface(getResources().getDisplayMetrics().density, false, true));
    bezel.setPadding(dp(8), dp(8), dp(8), dp(8));
    bezel.addView(mirror, new FrameLayout.LayoutParams(-1, -1));
    page.addView(bezel, new LinearLayout.LayoutParams(-1, dp(180)));
    LinearLayout statusRow = row();
    statusRow.setPadding(dp(10), 0, dp(10), 0);
    statusRow.setBackground(
        FusionTheme.surface(getResources().getDisplayMetrics().density, false, false));
    statusRow.setClickable(true);
    statusRow.setFocusable(true);
    statusRow.setFilterTouchesWhenObscured(true);
    statusRow.setOnClickListener(v -> screenStatus());
    screenText = text("STATUS", 11, MUTED);
    screenText.setTypeface(Typeface.MONOSPACE);
    screenText.setLetterSpacing(.12f);
    statusRow.addView(screenText, new LinearLayout.LayoutParams(0, -2, 1));
    usbStatusText = text("USB DISCONNECTED", 11, MUTED);
    usbStatusText.setTypeface(Typeface.MONOSPACE);
    usbStatusText.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
    statusRow.addView(usbStatusText, new LinearLayout.LayoutParams(-2, -2));
    LinearLayout.LayoutParams statusSpace = new LinearLayout.LayoutParams(-1, dp(48));
    statusSpace.setMargins(0, dp(6), 0, 0);
    page.addView(statusRow, statusSpace);
    encoderControl = new EncoderControl(this, () -> send("nav select"), this::turnEncoder);
    LinearLayout.LayoutParams dialSpace = new LinearLayout.LayoutParams(dp(260), dp(260));
    dialSpace.gravity = Gravity.CENTER_HORIZONTAL;
    page.addView(encoderControl, dialSpace);
    remoteKeys = row();
    remoteKeys.setPadding(0, 0, 0, 0);
    String[] labels = {"PREV", "NEXT", "EXIT"};
    String[] commands = {"nav prev", "nav next", "nav esc"};
    for (int i = 0; i < labels.length; i++) {
      final String command = commands[i];
      Button key = new Button(this);
      key.setText(labels[i]);
      key.setTextColor(INK);
      key.setAllCaps(false);
      key.setFilterTouchesWhenObscured(true);
      key.setMinHeight(dp(48));
      key.setPadding(dp(8), dp(4), dp(8), dp(4));
      key.setOnClickListener(v -> send(command));
      key.setTextSize(13);
      key.setTypeface(Typeface.MONOSPACE);
      key.setLetterSpacing(.12f);
      key.setBackground(
          FusionTheme.surface(getResources().getDisplayMetrics().density, true, false));
      LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(0, -1, 1);
      cell.setMargins(dp(3), dp(3), dp(3), dp(3));
      remoteKeys.addView(key, cell);
    }
    page.addView(remoteKeys, new LinearLayout.LayoutParams(-1, dp(58)));
    inputText = text("", 12, MUTED);
    inputText.setGravity(Gravity.CENTER);
    inputText.setMaxLines(2);
    page.addView(inputText, new LinearLayout.LayoutParams(-1, -2));
    ((RemoteLayout) page).bind(bezel, statusRow, encoderControl, remoteKeys, inputText);
    updateScreenStatus();
  }

  private void screenStatus() {
    new GuardedDialogBuilder(this)
        .setTitle("Screen status")
        .setMessage(inputStatus() + "\n\n" + presentationStatus())
        .setNegativeButton("Close", null)
        .setPositiveButton("Display", (d, w) -> displayOptions())
        .setNeutralButton("Screen controls", (d, w) -> controlMode())
        .show();
  }

  private void devicePage() {
    connectRow();
    note(detail);
    gap();
    page.addView(text(linkReady() ? usb.verifiedName() : "USB connection", 22, INK));
    note(
        "USB mirror · T-Embed CC1101 / Plus and Cardputer-ADV. Bundled themes support the firmware"
            + " menu view.");
    note(
        "Use a USB data cable. Choose Serial USB in Bruce Dev Mode if needed; stop other scripts"
            + " before connecting.");
    action("Getting started", "Connection and controls", this::gettingStarted);
    action("Diagnostics", "Connection report and device queries", () -> openSection("Diagnostics"));
  }

  private boolean liveUI() {
    return foreground && !isFinishing() && !isDestroyed();
  }

  private long lastNavigationRequestAt;

  private boolean notesJob(Runnable job) {
    try {
      notesIO.execute(job);
      return true;
    } catch (java.util.concurrent.RejectedExecutionException e) {
      if (liveUI())
        explain(
            "Storage busy", "Wait for pending storage work, then try again. No note was deleted.");
      return false;
    }
  }

  private void savedNotesPage() {
    secondaryBack();
    page.addView(text("Saved notes", 24, INK));
    note("Read, export or delete notes already stored on this phone.");
    TextView loading = text("Loading saved notes…", 13, MUTED);
    page.addView(loading);
    final int generation = renderGeneration;
    final LinearLayout destination = page;
    final int requested = sessionOffset;
    boolean accepted =
        notesJob(
            () -> {
              java.util.List<File> all = sessions.list();
              int total = all.size(),
                  start =
                      total == 0
                          ? 0
                          : Math.min(requested, ((total - 1) / NOTES_PAGE_SIZE) * NOTES_PAGE_SIZE),
                  end = Math.min(start + NOTES_PAGE_SIZE, total);
              java.util.List<File> files = new ArrayList<>();
              java.util.List<String> titles = new ArrayList<>(), dates = new ArrayList<>();
              java.text.DateFormat dateFormat =
                  new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault());
              for (int i = start; i < end; i++) {
                File f = all.get(i);
                files.add(f);
                try {
                  JSONObject x = sessions.read(f);
                  titles.add(x.optString("title", "Saved note"));
                  dates.add(dateFormat.format(new Date(x.optLong("created"))));
                } catch (Exception e) {
                  titles.add("Unreadable note");
                  dates.add("Record retained. Open to inspect the read error.");
                }
              }
              ui.post(
                  () -> {
                    if (!liveUI() || renderGeneration != generation || page != destination) return;
                    sessionOffset = start;
                    destination.removeView(loading);
                    if (total == 0) note("No saved notes.");
                    else note((start + 1) + "–" + end + " of " + total + " saved notes");
                    for (int i = 0; i < files.size(); i++) {
                      final File f = files.get(i);
                      action(titles.get(i), dates.get(i), () -> openSavedNote(f));
                    }
                    LinearLayout controls = row();
                    if (start > 0)
                      weighted(
                          controls,
                          button(
                              "Previous",
                              () -> {
                                sessionOffset = Math.max(0, start - NOTES_PAGE_SIZE);
                                render();
                              }));
                    if (end < total)
                      weighted(
                          controls,
                          button(
                              "Next",
                              () -> {
                                sessionOffset = start + NOTES_PAGE_SIZE;
                                render();
                              }));
                    page.addView(controls);
                  });
            });
    if (!accepted) loading.setText(R.string.storage_busy);
  }

  private boolean notesPageIsCurrent(int generation) {
    return liveUI() && renderGeneration == generation && active.equals("Saved notes");
  }

  private void openSavedNote(File file) {
    final int generation = renderGeneration, request = ++noteRequestId;
    notesJob(
        () -> {
          try {
            JSONObject data = sessions.read(file);
            ui.post(
                () -> {
                  if (!notesPageIsCurrent(generation) || request != noteRequestId) return;
                  new GuardedDialogBuilder(this)
                      .setTitle(data.optString("title", "Saved note"))
                      .setMessage(data.optString("notes"))
                      .setPositiveButton("Export JSON", (d, w) -> exportNote(file))
                      .setNeutralButton("Delete", (d, w) -> confirmDeleteNote(file))
                      .setNegativeButton("Close", null)
                      .show();
                });
          } catch (Exception e) {
            ui.post(
                () -> {
                  if (notesPageIsCurrent(generation) && request == noteRequestId)
                    new GuardedDialogBuilder(this)
                        .setTitle("Cannot read note")
                        .setMessage(
                            "The stored record was retained. You can close this message or delete"
                                + " the unreadable note.")
                        .setNeutralButton("Delete", (d, w) -> confirmDeleteNote(file))
                        .setNegativeButton("Close", null)
                        .show();
                });
          }
        });
  }

  private void exportNote(File file) {
    try {
      pendingExportId = file.getName();
      Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
      intent.setType("application/json");
      intent.addCategory(Intent.CATEGORY_OPENABLE);
      intent.putExtra(Intent.EXTRA_TITLE, "bruce-note.json");
      startActivityForResult(intent, EXPORT_NOTE_REQUEST);
    } catch (Exception e) {
      pendingExportId = null;
      explain("Export unavailable", "No document provider is available.");
    }
  }

  private void confirmDeleteNote(File file) {
    new GuardedDialogBuilder(this)
        .setTitle("Delete note?")
        .setMessage("This deletes only this saved note.")
        .setNegativeButton("Cancel", null)
        .setPositiveButton("Delete", (d, w) -> deleteNote(file))
        .show();
  }

  private void deleteNote(File file) {
    final int generation = renderGeneration;
    notesJob(
        () -> {
          boolean deleted = false;
          try {
            deleted = sessions.delete(file);
          } catch (IOException ignored) {
          }
          final boolean done = deleted;
          ui.post(
              () -> {
                if (!notesPageIsCurrent(generation)) return;
                if (done) render();
                else
                  explain(
                      "Not deleted", "Could not remove the note. The record has been retained.");
              });
        });
  }

  private void diagnosticsPage() {
    secondaryBack();
    page.addView(text("Diagnostics", 24, INK));
    note("Diagnostics may leave the current firmware screen.");
    action(
        "Connection report",
        "Transport receipts do not confirm firmware execution.",
        this::connectionReport);
    LinearLayout r = row();
    weighted(r, button("Info", () -> diagnostic("info")));
    weighted(r, button("Memory", () -> diagnostic("free")));
    weighted(r, button("Storage", () -> diagnostic("storage free")));
    page.addView(r);
    String output = console.snapshot();
    consoleText = text(output.isEmpty() ? "No device response." : output, 12, INK);
    consoleText.setTypeface(Typeface.MONOSPACE);
    consoleText.setTextIsSelectable(true);
    consoleText.setPadding(dp(10), dp(10), dp(10), dp(10));
    consoleText.setBackground(background(PANEL, 10));
    page.addView(consoleText);
    action(
        "Clear view",
        "Responses are not written to Android logs or saved notes.",
        () -> {
          console.clear();
          render();
        });
  }

  private void diagnostic(String c) {
    if (usb.needsCaptureCleanup()) {
      explain("Stop mirror first", "Stop capture before running diagnostics.");
      return;
    }
    final int session = linkToken();
    if (!requireControlLink()) return;
    new GuardedDialogBuilder(this)
        .setTitle("Run diagnostic?")
        .setMessage("Bruce may return to its main menu. This can interrupt the current screen.")
        .setNegativeButton("Cancel", null)
        .setPositiveButton(
            "Run",
            (d, w) -> {
              if (!requireSession(session) || !linkIdle()) return;
              mirrorRequested = false;
              mirror.clearScreen();
              decoder.reset();
              send(c);
            })
        .show();
  }

  private boolean refreshPending;
  private final Runnable refreshOutput =
      () -> {
        refreshPending = false;
        if (!foreground) return;
        if (consoleText != null) setLabel(consoleText, console.snapshot());
        updateScreenStatus();
      };

  private void scheduleOutput() {
    if (foreground && !refreshPending) {
      refreshPending = true;
      ui.postDelayed(refreshOutput, 250);
    }
  }

  private void appendConsole(String s) {
    console.append(s, SystemClock.elapsedRealtime());
    scheduleOutput();
  }

  private void settings() {
    final List<String> rows =
        new ArrayList<>(
            Arrays.asList(
                "Mirror display",
                "Companion content",
                "Diagnostics",
                "Power & restart",
                "Additional controls",
                "Help & about"));
    if (usb.session.mirror.active && !usb.session.externalInterpreter) rows.add("Stop mirror");
    if (usb.session.externalInterpreter) rows.add("Stop running script");
    if (navigationOnly
        && !menuDisplay
        && usb.isReady()
        && UsbMirrorBridge.supportsNative(usb.version(), usb.verifiedName()))
      rows.add("Start mirror");
    if (store.usbName() != null) rows.add("Clear saved device name");
    if (sessions.hasSavedNotes()) rows.add("Saved notes");
    new GuardedDialogBuilder(this)
        .setTitle("Settings")
        .setItems(
            rows.toArray(new String[0]),
            (d, i) -> {
              switch (rows.get(i)) {
                case "Mirror display":
                  displayOptions();
                  break;
                case "Stop mirror":
                  beginConnectFlow(FLOW_CHECK_STOP);
                  break;
                case "Stop running script":
                  if (usb.stopExternalScript()) beginConnectFlow(FLOW_WAIT_SCRIPT_EXIT);
                  break;
                case "Start mirror":
                  beginConnectFlow(FLOW_VERIFY);
                  break;
                case "Companion content":
                  Runnable openContent =
                      () -> startActivity(new Intent(this, CompanionActivity.class));
                  if (usb.isOpen()) {
                    new GuardedDialogBuilder(this)
                        .setTitle("Leave the USB remote?")
                        .setMessage(
                            "Opening the card tools releases the foreground USB connection. Stop"
                                + " the mirror on the main menu first for a confirmed capture"
                                + " stop.")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Open content", (dialog, which) -> openContent.run())
                        .show();
                  } else openContent.run();
                  break;
                case "Diagnostics":
                  openSection("Diagnostics");
                  break;
                case "Power & restart":
                  power();
                  break;
                case "Additional controls":
                  inputs();
                  break;
                case "Help & about":
                  help();
                  break;
                case "Clear saved device name":
                  forget();
                  break;
                case "Saved notes":
                  openSection("Saved notes");
                  break;
                default:
                  break;
              }
            })
        .setNegativeButton("Close", null)
        .show();
  }

  private void gettingStarted() {
    explain(
        "Getting started",
        "1. Start Bruce in Serial USB mode, if available, and stop other scripts.\n"
            + "2. Connect a USB data cable. Enable OTG if your phone requires it.\n"
            + "3. Tap CONNECT and grant Android USB access. Wait for screen preparation.\n"
            + "4. Turn the ring to navigate; tap its center to select. PREV/NEXT move between"
            + " items. EXIT goes back.\n"
            + "5. Tap DISCONNECT when finished.\n\n"
            + "Keep the app in the foreground. If asked to restart Bruce, restart the physical"
            + " device before reconnecting.");
  }

  private void help() {
    String[] topics = {
      "Getting started", "Display and compatibility", "About", "Open-source notices", "Privacy"
    };
    new GuardedDialogBuilder(this)
        .setTitle("Help & about")
        .setItems(
            topics,
            (dialog, index) -> {
              switch (index) {
                case 0:
                  gettingStarted();
                  break;
                case 1:
                  explain(
                      topics[index],
                      "The menu view reads the selected item from Bruce and shows matching theme"
                          + " artwork. Native drawing is available on supported builds using the"
                          + " default theme. Install board-specific content under Settings →"
                          + " Companion content. Play games and type in Pocket Buffer on the board."
                          + " Crisp mode enlarges source pixels at whole-number scales.");
                  break;
                case 2:
                  explain(
                      "Bruce Trigger " + appVersion() + " Companion Edition",
                      "An independent USB companion by TabGrinder for devices running Bruce. With"
                          + " thanks to the Bruce, LILYGO and M5Stack communities. Corresponding"
                          + " source and license notices are available at"
                          + " github.com/TabGrinder/bruce-trigger.");
                  break;
                case 3:
                  new GuardedDialogBuilder(this)
                      .setTitle("Open-source notices")
                      .setItems(
                          new String[] {
                            "Project license (AGPLv3)",
                            "Original MIT notice",
                            "Font and display notices"
                          },
                          (notice, choice) -> showLicense(choice))
                      .setNegativeButton("Close", null)
                      .show();
                  break;
                case 4:
                  explain(
                      topics[index],
                      "USB access is granted per device. The app uses no network, Bluetooth or"
                          + " location permission. Device names, display preferences and any"
                          + " existing saved notes stay on this phone. You choose when to copy a"
                          + " report or export a note.");
                  break;
              }
            })
        .setNegativeButton("Close", null)
        .show();
  }

  private void showLicense(int choice) {
    try (InputStream in =
        choice == 2
            ? getResources().openRawResource(R.raw.glcd_license)
            : getAssets().open(choice == 0 ? "LICENSE" : "LICENSE-MIT.txt")) {
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();
      byte[] buffer = new byte[2048];
      int count;
      while ((count = in.read(buffer)) != -1) {
        if (bytes.size() + count > 65536) throw new IOException("Notice exceeds resource bound");
        bytes.write(buffer, 0, count);
      }
      explain("Open-source notices", new String(bytes.toByteArray(), StandardCharsets.UTF_8));
    } catch (IOException | RuntimeException e) {
      explain(
          "Open-source notices",
          "The complete third-party notices and licenses accompany the source distribution.");
    }
  }

  private void forget() {
    new GuardedDialogBuilder(this)
        .setTitle("Clear saved device name?")
        .setMessage(
            "Disconnect and remove the USB name saved on this phone. This does not reset the device"
                + " or revoke Android USB access. Saved notes remain.")
        .setNegativeButton("Cancel", null)
        .setPositiveButton(
            "Clear name",
            (d, w) -> {
              closeLinks("Saved device name cleared");
              decoder.reset();
              mirror.clearScreen();
              mirrorRequested = false;
              store.forgetUsb();
              render();
            })
        .show();
  }

  private void inputs() {
    String[] options = {"Up", "Down", "Previous page", "Next page"};
    new GuardedDialogBuilder(this)
        .setTitle("Additional controls")
        .setItems(
            options,
            (d, i) -> send(new String[] {"nav up", "nav down", "nav prevpage", "nav nextpage"}[i]))
        .setNegativeButton("Close", null)
        .show();
  }

  private void power() {
    if (usb.needsCaptureCleanup()) {
      explain("Stop mirror first", "Stop capture before power actions.");
      return;
    }
    final int session = linkToken();
    new GuardedDialogBuilder(this)
        .setTitle("Power & restart")
        .setItems(
            new String[] {"Restart", "Sleep", "Power off"},
            (d, i) -> {
              if (!requireControlLink()) return;
              String cmd = new String[] {"reboot", "sleep", "poweroff"}[i];
              new GuardedDialogBuilder(this)
                  .setTitle("Confirm " + new String[] {"restart", "sleep", "power off"}[i] + "?")
                  .setMessage(
                      "The link may end. Disconnection does not confirm the device state. Physical"
                          + " wake-up or power-on may be required. The action will not be replayed"
                          + " automatically.")
                  .setNegativeButton("Cancel", null)
                  .setPositiveButton(
                      "Send request",
                      (dd, ww) -> {
                        if (requireSession(session)) send(cmd);
                      })
                  .show();
            })
        .setNegativeButton("Cancel", null)
        .show();
  }

  private void cancelUserInput() {
    // Activity-level filtering runs before child touch filters. Cancel both
    // widget callbacks and not-yet-written commands when an input is obscured.
    if (root != null) root.cancelPendingInputEvents();
    if (usb != null) usb.cancelQueuedInput();
  }

  @Override
  public void onWindowFocusChanged(boolean focused) {
    if (!focused) cancelUserInput();
    super.onWindowFocusChanged(focused);
  }

  private boolean turnEncoder(int direction) {
    if (!resumed || !foreground || connectStep != FLOW_IDLE || !linkIdle()) return false;
    boolean accepted = usb.command(direction > 0 ? "nav next" : "nav prev");
    if (accepted) navigationSent();
    return accepted;
  }

  private boolean requireControlLink() {
    if (linkReady()) return true;
    if (connectStep == FLOW_IDLE) connectUsb();
    return false;
  }

  private void controlMode() {
    if (screenUsable() && !deviceScreenControl) {
      explain(
          "Screen control",
          "Use the ring, EXIT and SELECT with the received screen. Rendering is approximate; a CLI"
              + " reply alone does not confirm a screen change.");
      return;
    }
    if (deviceScreenControl) {
      new GuardedDialogBuilder(this)
          .setTitle("Device-screen control")
          .setMessage(
              "SELECT is allowed using the physical device screen, even when the USB mirror is"
                  + " unavailable or incomplete.")
          .setNegativeButton("Close", null)
          .setPositiveButton(
              "Disable",
              (d, w) -> {
                deviceScreenControl = false;
                render();
              })
          .show();
      return;
    }
    if (!requireControlLink()) return;
    final int token = linkToken();
    if (controlDialog != null && controlDialog.isShowing()) return;
    controlDialog =
        new GuardedDialogBuilder(this)
            .setTitle("Use the device screen?")
            .setMessage(
                "A usable mirrored screen is not available. Keep the physical device screen in view"
                    + " while using SELECT. Enable controls, then tap SELECT to choose an item."
                    + " This mode ends when the connection closes.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton(
                "Enable controls",
                (d, w) -> {
                  if (requireSession(token)) {
                    deviceScreenControl = true;
                    render();
                  }
                })
            .show();
  }

  private void send(String c) {
    if (!resumed || !foreground || connectStep != FLOW_IDLE) {
      return;
    }
    if (c.startsWith("nav ") && !requireControlLink()) return;
    if (c.startsWith("nav ") && !linkIdle()) {
      updateScreenStatus();
      return;
    }
    if ((c.equals("reboot") || c.equals("sleep") || c.equals("poweroff")) && !linkIdle()) {
      explain("Action blocked", "Wait for the command queue to become idle, then confirm again.");
      return;
    }
    if (c.equals("nav select") && !deviceScreenControl && !screenUsable()) {
      controlMode();
      return;
    }
    if (!usb.command(c)) {
      appendConsole("Not sent. Check the device connection.");
      if (inputText != null) {
        inputText.setText(R.string.command_not_sent);
        inputText.setVisibility(View.VISIBLE);
      }
    } else if (c.startsWith("nav ")) navigationSent();
  }

  private boolean requireSession(int session) {
    if (resumed && foreground && linkMatches(session)) return true;
    if (resumed)
      explain(
          "Connection changed",
          "The original connection is no longer active. Review the connected device and try"
              + " again.");
    return false;
  }

  private void cancelConnect() {
    connectStep = FLOW_IDLE;
    ui.removeCallbacks(connectTick);
  }

  private void connectUsb() {
    if (!resumed
        || !foreground
        || connectStep != FLOW_IDLE
        || usb.isClosing()
        || usb.captureDraining()) return;
    if (usb.session.mirror.active || navigationOnly) {
      navigationOnly = false;
      closeLinks("Disconnected by user");
      return;
    }
    if (usb.session.stage == UsbSerialSession.Stage.BLOCKED) {
      closeLinks("Reconnect requested after blocked session");
      explain(
          "Restart Bruce first",
          "The previous capture state is unknown. Restart Bruce, then tap CONNECT.");
      return;
    }
    if (usb.isReady()) {
      closeLinks("Disconnected by user");
      return;
    }
    if (usb.isOpen()) {
      beginConnectFlow(FLOW_CONNECT);
      return;
    }
    if (!usb.supported()) {
      explain("USB host unavailable", "This phone does not report USB host/OTG support.");
      return;
    }
    // Capture validated descriptors once. Android USB getters can become
    // unavailable when a peripheral detaches while this picker is prepared.
    // UsbController.connect() independently revalidates permission and presence.
    List<UsbDevice> candidates = new ArrayList<>();
    List<String> labels = new ArrayList<>();
    for (UsbDevice d : usb.devices()) {
      UsbProfile profile = UsbProfile.find(d);
      if (profile == null) continue;
      candidates.add(d);
      labels.add("Bruce USB · " + profile.usbId + " · " + profile.kind);
    }
    if (candidates.isEmpty()) {
      explain(
          "USB device not detected as supported",
          "Use a USB-C data cable, enable phone OTG and select Serial USB in Bruce if"
              + " available.\n\n"
              + "Bruce Trigger requires Espressif native USB CDC. USB-UART adapters are"
              + " unsupported.\n\n"
              + UsbDiagnostics.report(usb.devices()));
      return;
    }
    if (candidates.size() == 1) {
      openAndMirror(candidates.get(0));
      return;
    }
    String[] names = labels.toArray(new String[0]);
    new GuardedDialogBuilder(this)
        .setTitle("Choose USB device")
        .setItems(names, (d, i) -> openAndMirror(candidates.get(i)))
        .setNegativeButton("Cancel", null)
        .show();
  }

  private void openAndMirror(UsbDevice device) {
    if (!resumed || !foreground || connectStep != FLOW_IDLE || usb.needsCaptureCleanup()) return;
    menuDisplay = navigationOnly = false;
    lastMenuReport = "None";
    seenMenu = nextMenuPoll = nextThemePoll = lastMenuReplyAt = seenTheme = 0;
    checkedManifest = displayedMenuSignature = null;
    mirror.reset();
    mirrorStream.reset();
    decoder.reset();
    interpreterStartConfirmed = false;
    screenPackets = geometryPackets = malformed = 0;
    lastNotification = lastNavigationRequestAt = 0;
    usb.connect(device);
    if (usb.hasPendingConnection()) beginConnectFlow(FLOW_CONNECT);
  }

  private void beginConnectFlow(int step) {
    connectStep = step;
    connectToken = usb.sessionToken();
    connectDeadline = SystemClock.elapsedRealtime() + (step == FLOW_CONNECT ? 90000 : 18000);
    ui.removeCallbacks(connectTick);
    ui.post(connectTick);
    updateScreenStatus();
  }

  private void advanceConnect() {
    ui.removeCallbacks(connectTick);
    if (connectStep == FLOW_IDLE) return;
    if (!foreground || isDestroyed() || usb.sessionToken() != connectToken) {
      cancelConnect();
      updateScreenStatus();
      return;
    }
    if (SystemClock.elapsedRealtime() >= connectDeadline
        && usb.session.stage == UsbSerialSession.Stage.OPEN
        && (connectStep == FLOW_INITIAL_MENU || connectStep == FLOW_INITIAL_MENU_WAIT)) {
      navigationOnly = true;
      cancelConnect();
      if (liveUI())
        explain(
            "Main menu not confirmed",
            "USB navigation remains connected. Return Bruce to its main menu, then choose Settings"
                + " → Start mirror. No interpreter was uploaded.");
      updateScreenStatus();
      return;
    }
    if (usb.session.stage == UsbSerialSession.Stage.BLOCKED
        || SystemClock.elapsedRealtime() >= connectDeadline) {
      String reason =
          usb.session.stage == UsbSerialSession.Stage.BLOCKED
              ? usb.inputState()
              : "Connection setup timed out. Restart Bruce, then reconnect. No replay.";
      cancelConnect();
      usb.closeSafely(reason);
      updateScreenStatus();
      if (liveUI()) explain("Connection stopped", reason);
      return;
    }
    // Android's permission dialog may pause this Activity. Resume the same explicit
    // request after it closes; never send commands while the app is in the background.
    if (resumed) {
      if (connectStep == FLOW_CONNECT
          && usb.isOpen()
          && usb.session.idle(SystemClock.elapsedRealtime())) {
        if (usb.command("info")) connectStep = FLOW_VERIFY;
      } else if (connectStep == FLOW_VERIFY && usb.commandIdle()) {
        if (usb.session.externalInterpreter) {
          cancelConnect();
          navigationOnly = true;
          explain(
              "JavaScript is running",
              "Exit the script on Bruce or choose Settings → Stop running script. Return to the"
                  + " main menu to start the mirror.");
          updateScreenStatus();
          return;
        }
        if (!FirmwareCompatibility.supportsNavigationIdentity(usb.version(), usb.verifiedName())) {
          cancelConnect();
          usb.disconnect("Unknown Bruce identity");
          explain(
              "Device not supported",
              "Bruce identity did not match a supported device profile. No controls or scripts were"
                  + " started.");
          updateScreenStatus();
          return;
        }
        if (!UsbMirrorBridge.supportsNative(usb.version(), usb.verifiedName())
            && !FirmwareCompatibility.menuRequired(usb.version(), usb.verifiedName())) {
          navigationOnly = true;
          cancelConnect();
          explain(
              "Navigation-only device",
              "Bruce "
                  + usb.version()
                  + " on "
                  + usb.verifiedName()
                  + " was identified. Use the physical screen for PREV/NEXT/EXIT; SELECT requires"
                  + " confirming device-screen control first. Use the physical display with this"
                  + " board.");
          updateScreenStatus();
          return;
        }
        connectStep = FLOW_THEME;
      } else if (connectStep == FLOW_THEME && usb.menuQueryReady()) {
        seenTheme = usb.session.themeReplies;
        if (usb.queryTheme(false)) connectStep = FLOW_THEME_WAIT;
      } else if (connectStep == FLOW_THEME_WAIT && usb.session.themeReplies != seenTheme) {
        if (FirmwareCompatibility.useMenuDisplay(
            usb.version(), usb.verifiedName(), usb.session.themePath)) {
          navigationOnly = menuDisplay = true;
          cancelConnect();
          nextThemePoll = SystemClock.elapsedRealtime() + 8000;
          mirror.showMenu(null, null, null, "Reading firmware menu…");
          refreshMenu();
          updateScreenStatus();
          return;
        }
        if (usb.interpreterRecoveryRequired()) {
          navigationOnly = true;
          cancelConnect();
          final int recoveryToken = usb.sessionToken();
          new GuardedDialogBuilder(this)
              .setTitle("Previous script not confirmed stopped")
              .setMessage(
                  "Restart Bruce before reconnecting. The app will not upload another script over a"
                      + " potentially running interpreter. If you already restarted Bruce, confirm"
                      + " below.")
              .setNegativeButton("Cancel", null)
              .setPositiveButton(
                  "Bruce restarted",
                  (d, w) -> {
                    if (!requireSession(recoveryToken)) return;
                    usb.disconnect("User confirmed Bruce restart");
                    usb.confirmInterpreterRestart();
                    connectUsb();
                  })
              .show();
          updateScreenStatus();
          return;
        }
        connectStep = FLOW_INITIAL_MENU;
      } else if (connectStep == FLOW_WAIT_SCRIPT_EXIT
          && usb.commandIdle()
          && !usb.session.externalInterpreter) {
        if (usb.session.mirror.active) {
          cancelConnect();
          updateScreenStatus();
          return;
        }
        beginConnectFlow(FLOW_VERIFY);
        return;
      } else if (connectStep == FLOW_INITIAL_MENU && usb.menuQueryReady()) {
        selectionQuerySeen = usb.session.menuReplies;
        if (usb.queryMenu()) connectStep = FLOW_INITIAL_MENU_WAIT;
      } else if (connectStep == FLOW_INITIAL_MENU_WAIT
          && usb.commandIdle()
          && usb.session.menuReplies != selectionQuerySeen) {
        if (!RemoteMenu.isRoot(usb.session.menuJson) || usb.session.externalInterpreter) {
          navigationOnly = true;
          cancelConnect();
          if (liveUI())
            explain(
                "Return to the main menu",
                "USB navigation remains available. Leave Files, dialogs and running tools, then"
                    + " choose Settings → Start mirror. The app has not uploaded an interpreter"
                    + " script.");
          updateScreenStatus();
          return;
        }
        if (!interpreterStartConfirmed) {
          final int token = usb.sessionToken();
          navigationOnly = true;
          cancelConnect();
          new GuardedDialogBuilder(this)
              .setTitle("Prepare the mirror")
              .setMessage(
                  "Keep Bruce on its main menu with no other script running. The firmware cannot"
                      + " report whether a script was already running before USB connected."
                      + " Preparing the mirror briefly opens its JavaScript interpreter.")
              .setNegativeButton("Navigation only", null)
              .setPositiveButton(
                  "Start mirror",
                  (d, w) -> {
                    if (requireSession(token)) {
                      interpreterStartConfirmed = true;
                      beginConnectFlow(FLOW_INITIAL_MENU);
                    }
                  })
              .show();
          updateScreenStatus();
          return;
        }
        if (usb.observedNativeCapture()) {
          if (usb.stopObservedCapture(usb.session.menuJson)) connectStep = FLOW_ORPHAN_STOP;
          else connectStep = FLOW_INITIAL_MENU;
          ui.postDelayed(connectTick, 50);
          updateScreenStatus();
          return;
        }
        if (usb.session.mirror.probeFinished) connectStep = FLOW_PROBE;
        else if (usb.probeCapabilities()) connectStep = FLOW_PROBE;
      } else if (connectStep == FLOW_ORPHAN_STOP
          && usb.commandIdle()
          && !usb.session.mirror.busy()
          && !usb.observedNativeCapture()) {
        beginConnectFlow(FLOW_INITIAL_MENU);
        return;
      } else if (connectStep == FLOW_PROBE
          && usb.commandIdle()
          && !usb.session.mirror.probeFinished) {
        usb.probeCapabilities();
      } else if (connectStep == FLOW_PROBE
          && usb.commandIdle()
          && usb.session.mirror.probeFinished) {
        if (!usb.session.mirror.probeMirrorReady) {
          navigationOnly = true;
          cancelConnect();
          if (liveUI())
            explain(
                "Navigation-only connection",
                "Bruce was identified, but the USB JavaScript bridge did not report the functions"
                    + " needed for screen mirroring. Navigation remains available using the"
                    + " physical device screen. No capture was started.");
          updateScreenStatus();
          return;
        }
        // Capture uses the firmware display logger with the built-in theme.
        decoder.reset();
        mirrorStream.reset();
        mirror.reset();
        screenPackets = geometryPackets = malformed = 0;
        lastNavigationRequestAt = 0;
        if (usb.mirror(true)) {
          navigationOnly = false;
          mirrorRequested = true;
          deviceScreenControl = false;
          connectStep = FLOW_NATIVE;
        }
      } else if (connectStep == FLOW_NATIVE
          && usb.session.mirror.active
          && !usb.session.mirror.busy()) {
        cancelConnect();
        updateScreenStatus();
        return;
      } else if (connectStep == FLOW_CHECK_STOP && usb.menuQueryReady()) {
        selectionQuerySeen = usb.session.menuReplies;
        if (usb.queryMenu()) connectStep = FLOW_WAIT_STOP_MENU;
      } else if (connectStep == FLOW_WAIT_STOP_MENU
          && usb.commandIdle()
          && usb.session.menuReplies != selectionQuerySeen) {
        if (!RemoteMenu.isRoot(usb.session.menuJson) || usb.session.externalInterpreter) {
          cancelConnect();
          explain(
              "Return to the main menu",
              "Go back to the main menu on Bruce, then choose Stop mirror again.");
        } else if (usb.mirror(false)) connectStep = FLOW_STOP;
      } else if (connectStep == FLOW_STOP && usb.commandIdle() && !usb.session.mirror.active) {
        navigationOnly = true;
        cancelConnect();
      }
    }
    updateScreenStatus();
    ui.postDelayed(connectTick, 20);
  }

  private void navigationSent() {
    lastNavigationRequestAt = SystemClock.elapsedRealtime();
    if (menuDisplay) {
      nextMenuPoll = lastNavigationRequestAt + 260;
      ui.removeCallbacks(menuRefresh);
      ui.postDelayed(menuRefresh, 280);
    }
  }

  private void refreshMenu() {
    if (!menuDisplay || !foreground || !resumed || !linkReady() || connectStep != FLOW_IDLE) return;
    long now = SystemClock.elapsedRealtime();
    UsbSerialSession session = usb.session;
    if (session.externalInterpreter) {
      showMenuMessage("Script running · see device");
      lastMenuReplyAt = 0;
      return;
    }
    if (session.menuReplies != seenMenu) {
      seenMenu = session.menuReplies;
      lastMenuReplyAt = now;
      RemoteMenu menu = RemoteMenu.parse(session.menuJson);
      if (menu == null) showMenuMessage("Menu unavailable · see device");
      else {
        String signature = session.menuJson + "|" + session.themePath + "|" + session.themeDigest;
        if (!signature.equals(displayedMenuSignature)) {
          mirror.showMenu(menu, session.themePath, session.themeDigest, "");
          displayedMenuSignature = signature;
          lastMenuReport =
              menu.title + " / " + menu.labels[menu.active] + " / " + mirror.menuArtworkStatus();
        }
      }
    } else if (lastMenuReplyAt > 0 && now - lastMenuReplyAt > 3500) {
      showMenuMessage("Waiting for firmware menu…");
    }
    if (!usb.menuQueryReady() || !usb.commandIdle() || now < nextMenuPoll) return;
    if (now >= nextThemePoll) {
      nextThemePoll = now + 8000;
      if (usb.queryTheme(false)) return;
    }
    if (!java.util.Objects.equals(checkedManifest, session.themePath)) {
      checkedManifest = session.themePath;
      if (UsbSerialSession.validManifest(checkedManifest) && usb.queryTheme(true)) return;
    }
    if (usb.queryMenu()) nextMenuPoll = now + 650;
  }

  private void showMenuMessage(String message) {
    if (message.equals(displayedMenuSignature)) return;
    mirror.showMenu(null, null, null, message);
    displayedMenuSignature = message;
    lastMenuReport = message;
  }

  private boolean screenUsable() {
    return connectStep == FLOW_IDLE
        && mirrorRequested
        && usb.isReady()
        && usb.session.mirror.active
        && !usb.session.externalInterpreter
        && mirrorStream.hasGeometry()
        && mirrorStream.hasClear()
        && !mirrorStream.broken()
        && !mirrorStream.unsupportedSprites()
        && mirror.rejected() == 0
        && mirrorStream.lastDraw() >= lastNavigationRequestAt;
  }

  private String inputStatus() {
    if (usb.isClosing()) return "Stopping device session…";
    if (connectStep == FLOW_PROBE) return "Checking Bruce compatibility…";
    if (connectStep == FLOW_INITIAL_MENU || connectStep == FLOW_INITIAL_MENU_WAIT)
      return "Checking the main menu before mirror setup…";
    if (connectStep == FLOW_WAIT_SCRIPT_EXIT)
      return "Stopping JavaScript · waiting for interpreter exit…";
    if (connectStep == FLOW_ORPHAN_STOP) return "Recovering the previous screen capture…";
    if (connectStep == FLOW_CHECK_STOP
        || connectStep == FLOW_WAIT_STOP_MENU
        || connectStep == FLOW_STOP) return "Stopping mirror…";
    if (usb.captureDraining()) return "Finishing stop…";
    if (!usb.isReady() || usb.session.mirror.busy()) return usb.inputState();
    if (!usb.commandIdle()) return "Waiting for Bruce…";
    if (menuDisplay)
      return usb.session.externalInterpreter
          ? "Script running · use the device screen"
          : "Firmware menu view · SELECT uses the device screen";
    if (navigationOnly) return "Navigation only · use the device screen";
    if (deviceScreenControl) return "Ready · use the device screen";
    if (usb.session.externalInterpreter) return "Script running · screen incomplete";
    if (mirrorRequested && usb.session.mirror.active) {
      if (screenUsable()) return "Ready for input";
      if (mirror.rejected() > 0 || mirrorStream.broken())
        return "Screen incomplete · check screen status";
      return mirrorStream.hasClear()
          ? "Waiting for updated screen"
          : "Waiting for screen data · try Next";
    }
    return "Tap CONNECT";
  }

  private static void setLabel(TextView view, String value) {
    if (!value.contentEquals(view.getText())) view.setText(value);
  }

  private void updateScreenStatus() {
    if (root != null)
      root.setKeepScreenOn(
          foreground && usb.isReady() && mirrorRequested && usb.session.mirror.active);
    if (inputText != null) {
      setLabel(inputText, inputStatus());
      boolean message =
          expandedMirror
              || navigationOnly
              || usb.session.externalInterpreter
              || linkReady()
                  && (mirror.rejected() > 0
                      || mirrorStream.broken()
                      || mirrorStream.unsupportedSprites());
      inputText.setVisibility(message ? View.VISIBLE : View.GONE);
    }
    boolean controlsAvailable = linkReady() && connectStep == FLOW_IDLE;
    if (remoteKeys != null)
      for (int i = 0; i < remoteKeys.getChildCount(); i++)
        remoteKeys.getChildAt(i).setEnabled(controlsAvailable);
    if (usbStatusText != null) {
      setLabel(usbStatusText, usb.isOpen() ? "● USB CONNECTED" : "USB DISCONNECTED");
      int color = usb.isOpen() ? FusionTheme.LIME : MUTED;
      if (usbStatusText.getCurrentTextColor() != color) usbStatusText.setTextColor(color);
    }
    if (deviceSubtitle != null) {
      String name = linkReady() ? usb.verifiedName() : null;
      setLabel(
          deviceSubtitle,
          name == null || name.isEmpty()
              ? (usb.isOpen() ? "Identifying USB device…" : "USB disconnected")
              : name.replace("Lilygo ", "").replace("LILYGO ", ""));
    }
    if (encoderControl != null) encoderControl.setAvailable(controlsAvailable);
    if (connectAction != null) {
      boolean busy =
          connectStep != FLOW_IDLE
              || usb.isClosing()
              || usb.captureDraining()
              || usb.session.mirror.busy();
      setLabel(connectAction, busy ? "Working…" : usb.isReady() ? "DISCONNECT" : "CONNECT");
      connectAction.setEnabled(!busy);
    }
    if (screenText != null) {
      String description = "Screen status. " + presentationStatus();
      if (!android.text.TextUtils.equals(screenText.getContentDescription(), description))
        screenText.setContentDescription(description);
    }
  }

  private String presentationStatus() {
    if (usb.session.externalInterpreter)
      return "An external script is running. Use the device display.";
    if (menuDisplay) return "Firmware menu view. Tools and games use the device screen.";
    if (navigationOnly) return "Navigation only. Use the device display.";
    if (usb.session.mirror.busy()) return usb.session.mirror.state();
    if (!mirrorRequested || !usb.session.mirror.active) return "Mirror stopped";
    if (mirrorStream.unsupportedSprites() || mirrorStream.broken() || mirror.rejected() > 0)
      return "Screen incomplete. Use the device display.";
    return mirrorStream.hasClear()
        ? (mirror.partial()
            ? "Native display capture · approximate drawing"
            : "Native display capture")
        : "Waiting for screen data. Try NEXT.";
  }

  @Override
  public void state(String s, String d) {
    if (isDestroyed()) return;
    status = s;
    detail = d;
    if ("Capture stop acknowledged".equals(d)) {
      mirrorRequested = false;
      mirrorStream.clearScreen();
      mirror.clearScreen();
    }
    if (s.equals("Disconnected")
        || s.equals("Connection error")
        || s.equals("USB control stopped")) {
      cancelConnect();
      console.clear();
      if (consoleText != null) consoleText.setText(R.string.link_output_cleared);
      decoder.reset();
      mirror.clearScreen();
      mirrorRequested = false;
      menuDisplay = navigationOnly = false;
      ui.removeCallbacks(menuRefresh);
      mirrorStream.clearScreen();
      deviceScreenControl = false;
      if (controlDialog != null) controlDialog.dismiss();
      if (s.equals("USB control stopped")) usb.closeSafely(d);
    }
    if (connectionText != null) connectionText.setText(status);
    updateScreenStatus();
    if (s.equals("Connection error") && resumed && foreground)
      new GuardedDialogBuilder(this)
          .setTitle("Connection interrupted")
          .setMessage(d)
          .setNegativeButton("Close", null)
          .setNeutralButton("Report", (dialog, which) -> connectionReport())
          .show();
  }

  @Override
  public void ready(String address, String name) {
    if (isDestroyed()) return;
    store.rememberUsb(name);
    render();
  }

  @Override
  public void data(byte[] bytes) {
    if (!foreground) return;
    long now = SystemClock.elapsedRealtime();
    if (now - lastNotification >= FrameDecoder.PARTIAL_FRAME_TIMEOUT_MS) {
      if (decoder.isPartial()) {
        mirrorStream.invalidate();
        malformed++;
      }
      decoder.reset();
    }
    lastNotification = now;
    decoder.accept(bytes);
    if (menuDisplay) {
      // Process complete metadata replies on the UI thread after USB dispatch finishes.
      ui.removeCallbacks(menuRefresh);
      ui.post(menuRefresh);
    }
    scheduleOutput();
    // Respond to actual USB completion; periodic ticks only cover quiet links.
    if (connectStep != FLOW_IDLE) {
      ui.removeCallbacks(connectTick);
      ui.post(connectTick);
    }
  }

  @Override
  public void loss() {
    mirrorStream.invalidate();
    decoder.reset();
    malformed++;
    updateScreenStatus();
  }

  @Override
  public void sent(String command) {
    if (command.startsWith("nav ")) lastNavigationRequestAt = SystemClock.elapsedRealtime();
    scheduleOutput();
    if (foreground) updateScreenStatus();
  }

  private String appVersion() {
    try {
      return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
    } catch (PackageManager.NameNotFoundException e) {
      return "Unknown build";
    }
  }

  private void connectionReport() {
    String report =
        "Bruce Trigger "
            + appVersion()
            + " Companion Edition\n"
            + usb.diagnostics()
            + "\nDisplay: "
            + mirror.sourceWidth()
            + "x"
            + mirror.sourceHeight()
            + " source pixels; scaling="
            + new String[] {"Auto", "Crisp", "Smooth"}[mirror.scalingMode()]
            + "; expanded="
            + expandedMirror
            + "\nNative screen packets accepted: "
            + mirrorStream.packets()
            + "\nNative records rejected: "
            + mirrorStream.rejected()
            + "\nNative opcodes observed: "
            + mirrorStream.opcodeSummary()
            + "\nNative unsupported sprite marker: "
            + mirrorStream.unsupportedSprites()
            + "\nAndroid screen updates presented: "
            + mirror.presentedUpdates()
            + "\nLast Android content change age: "
            + mirror.presentationAge(SystemClock.elapsedRealtime())
            + " ms"
            + "\nPresented updates are View draws, not firmware framebuffer frames."
            + "\nScreen capture: "
            + usb.session.mirror.state()
            + "\nNative display calls use the stock JS interpreter, never the serial task."
            + "\nDecoded screen packets: "
            + screenPackets
            + "\nScreen geometry packets: "
            + geometryPackets
            + "\nScreen packets rejected: "
            + (malformed + mirror.totalRejected())
            + "\nImage records received: "
            + mirror.imagePackets()
            + "\nLast unresolved image record: "
            + mirror.lastImageDetail()
            + "\nLast firmware menu view: "
            + lastMenuReport
            + "\nTheme manifest: "
            + (usb.session.themePath == null ? "Unreported" : usb.session.themePath)
            + "\nTheme catalog fingerprint: "
            + (usb.session.themeDigest == null ? "Unreported" : usb.session.themeDigest)
            + "\nLast render rejection: "
            + mirror.lastRejection()
            + "\n"
            + "Screen counters describe the last requested capture and survive disconnect.\n"
            + "Text renderer: stock GLCD 6x8; font metrics and wrap state are not transmitted; some"
            + " alignment is carried by the opcode/coordinates.";
    AlertDialog dialog =
        new GuardedDialogBuilder(this)
            .setTitle("Connection report")
            .setMessage(report)
            .setNegativeButton("Close", null)
            .setPositiveButton(
                "Copy",
                (d, w) -> {
                  ClipboardManager clipboard =
                      (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                  if (clipboard != null)
                    clipboard.setPrimaryClip(
                        ClipData.newPlainText("Bruce connection report", report));
                })
            .show();
    TextView message = dialog.findViewById(android.R.id.message);
    if (message != null) message.setTextIsSelectable(true);
  }

  private void explain(String title, String body) {
    new GuardedDialogBuilder(this)
        .setTitle(title)
        .setMessage(body)
        .setPositiveButton("OK", null)
        .show();
  }

  @Override
  public boolean dispatchTouchEvent(MotionEvent event) {
    if (GuardedDialogBuilder.obscured(event)) {
      cancelUserInput();
      return false;
    }
    return super.dispatchTouchEvent(event);
  }

  @Override
  protected void onActivityResult(int request, int result, Intent data) {
    super.onActivityResult(request, result, data);
    if (request != EXPORT_NOTE_REQUEST) return;
    final String id = pendingExportId;
    pendingExportId = null;
    if (result != RESULT_OK) return;
    if (data == null
        || data.getData() == null
        || id == null
        || !id.matches("[a-fA-F0-9-]{36}\\.json")) {
      explain("Export interrupted", "The note remains saved. Select Export again.");
      return;
    }
    final Uri uri = data.getData();
    if (!"content".equals(uri.getScheme())) {
      explain(
          "Export rejected", "A system document provider is required. Your note remains saved.");
      return;
    }
    final ContentResolver resolver = getApplicationContext().getContentResolver();
    Toast.makeText(this, "Exporting note…", Toast.LENGTH_SHORT).show();
    final File record = new File(new File(getFilesDir(), "sessions"), id);
    if (!submitExport(
        resolver, sessions, record, uri, new java.lang.ref.WeakReference<MainActivity>(this)))
      explain(
          "Export busy",
          "A document provider is still handling the previous export. No additional work was"
              + " queued. Your local note remains saved.");
  }

  private static boolean submitExport(
      ContentResolver resolver,
      SessionStore sessions,
      File record,
      Uri uri,
      java.lang.ref.WeakReference<MainActivity> target) {
    try {
      exportIO.execute(
          () -> {
            boolean success = false;
            try {
              byte[] bytes = sessions.read(record).toString(2).getBytes(StandardCharsets.UTF_8);
              try (OutputStream out = resolver.openOutputStream(uri, "wt")) {
                if (out == null) throw new IOException();
                out.write(bytes);
              }
              success = true;
            } catch (Exception ignored) {
            }
            final boolean done = success;
            EXPORT_UI.post(
                () -> {
                  MainActivity owner = target.get();
                  if (owner == null || !owner.liveUI()) return;
                  if (done) Toast.makeText(owner, "Note exported", Toast.LENGTH_SHORT).show();
                  else owner.explain("Export failed", "The local note is still saved.");
                });
          });
      return true;
    } catch (java.util.concurrent.RejectedExecutionException busy) {
      return false;
    }
  }
}
