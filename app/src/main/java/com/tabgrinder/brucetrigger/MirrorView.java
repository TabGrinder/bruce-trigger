package com.tabgrinder.brucetrigger;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** Bounded draw-call renderer. Fonts and animation timing are not exact in stock protocol. */
final class MirrorView extends View {
  private static final String RECEIVED_DESCRIPTION =
      "Received Bruce screen. Approximate rendering; text fonts and images may differ.";
  private static final String EMPTY_DESCRIPTION = "No received screen. Use CONNECT.";
  private final NativePowerDialog powerDialog = new NativePowerDialog();
  private final CatalogArtwork artwork;
  private Bitmap bitmap;
  private Canvas target;
  private final Paint p = new Paint();
  private final Paint viewPaint = new Paint();
  private Bitmap glyphAtlas;
  private PorterDuffColorFilter glyphColorFilter;
  private int glyphFilterColor;
  private final Rect glyphSource = new Rect();
  private final RectF glyphTarget = new RectF();
  private final RectF displayBounds = new RectF();
  private final RectF primitiveBounds = new RectF();
  private final Rect windowFrame = new Rect();
  private final MirrorViewport viewport = new MirrorViewport();
  private final LcdRaster.Sink lcdSink =
      (left, top, right, bottom) -> target.drawRect(left, top, right, bottom, p);
  private final NativeText.Sink textSink = this::drawGlyph;
  // Menu metadata lives on a separate surface from native drawing evidence.
  private RemoteMenu menu;
  private Bitmap menuArtwork;
  private boolean menuMode;
  private String menuHint;
  private String lastImageDetail = "None";

  void showMenu(RemoteMenu next, String manifest, String digest, String hint) {
    menuMode = true;
    menu = next;
    menuHint = hint;
    menuArtwork = next == null ? null : artwork.menuImage(next, manifest, digest);
    setContentDescription(next == null ? hint : "Firmware menu: " + next.labels[next.active]);
    invalidate();
  }

  String menuArtworkStatus() {
    return menuArtwork == null ? "Menu labels" : "Catalog image";
  }

  private void drawMenu(Canvas canvas) {
    Paint ink = viewPaint;
    ink.reset();
    ink.setAntiAlias(true);
    ink.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
    int w = menu == null ? 240 : menu.width, h = menu == null ? 135 : menu.height;
    if (!viewport.fit(
        w,
        h,
        getWidth(),
        getHeight(),
        getPaddingLeft(),
        getPaddingTop(),
        getPaddingRight(),
        getPaddingBottom(),
        scalingMode)) return;
    int save = canvas.save();
    canvas.translate(viewport.left, viewport.top);
    canvas.scale(
        (viewport.right - viewport.left) / (float) w, (viewport.bottom - viewport.top) / (float) h);
    canvas.clipRect(0, 0, w, h);
    if (menuArtwork != null) {
      // Bruce's landscape MenuItemInterface passes y=13 with image centering enabled.
      ink.setColor(Color.WHITE);
      ink.setFilterBitmap(viewport.filtered);
      canvas.drawBitmap(
          menuArtwork,
          (w - menuArtwork.getWidth()) / 2,
          13 + (h - menuArtwork.getHeight()) / 2,
          ink);
    }
    // Lay out the labels independently of panel font metrics.
    canvas.scale(w / 240f, h / 135f);
    ink.setTextSize(11);
    ink.setColor(0xffc1d2d4);
    if (menu == null) canvas.drawText(menuHint, 8, 70, ink);
    else {
      String title =
          menu.root()
              ? menu.labels[menu.active]
              : menu.title.isEmpty() ? "Firmware menu" : menu.title;
      canvas.drawText(
          android.text.TextUtils.ellipsize(
                  title,
                  new android.text.TextPaint(ink),
                  174,
                  android.text.TextUtils.TruncateAt.END)
              .toString(),
          8,
          14,
          ink);
      ink.setTextAlign(Paint.Align.RIGHT);
      canvas.drawText((menu.active + 1) + " / " + menu.labels.length, 232, 14, ink);
      ink.setTextAlign(Paint.Align.LEFT);
      if (menuArtwork == null) {
        int start = Math.max(0, Math.min(menu.active - 2, menu.labels.length - 5));
        for (int i = start; i < Math.min(start + 5, menu.labels.length); i++) {
          int y = 22 + (i - start) * 22;
          if (i == menu.active) {
            ink.setColor(0xff174b53);
            canvas.drawRect(3, y, 237, y + 20, ink);
          }
          ink.setColor(i == menu.active ? Color.WHITE : 0xffb6c5c8);
          canvas.drawText(menu.labels[i], 8, y + 15, ink);
        }
      }
    }
    canvas.restoreToCount(save);
  }

  private long lastFrame;
  private boolean partial;
  private long contentVersion, presentedVersion, presentedUpdates, lastPresentedAt;
  private int scalingMode = MirrorSampling.AUTO;
  private boolean expanded;

  void setScalingMode(int mode) {
    int next = MirrorSampling.validMode(mode);
    if (scalingMode == next) return;
    scalingMode = next;
    updateSamplingLayer();
    invalidate();
  }

  int scalingMode() {
    return scalingMode;
  }

  void setExpanded(boolean value) {
    if (expanded == value) return;
    expanded = value;
    requestLayout();
    invalidate();
  }

  int sourceWidth() {
    return bitmap == null ? 0 : bitmap.getWidth();
  }

  int sourceHeight() {
    return bitmap == null ? 0 : bitmap.getHeight();
  }

  private void updateSamplingLayer() {
    // Android 8.0 hardware Canvas forces bilinear sampling even when the
    // filter flag is clear. Limit the software fallback to that API and to
    // modes that promise an unfiltered integer grid.
    if (android.os.Build.VERSION.SDK_INT <= android.os.Build.VERSION_CODES.O)
      setLayerType(
          scalingMode == MirrorSampling.SMOOTH ? LAYER_TYPE_NONE : LAYER_TYPE_SOFTWARE, null);
  }

  long presentedUpdates() {
    return presentedUpdates;
  }

  long presentationAge(long now) {
    return lastPresentedAt == 0 ? -1 : Math.max(0, now - lastPresentedAt);
  }

  private int rejected;
  private long totalRejected, imagePackets;
  private String lastRejection = "None";
  private final WindowBudget draws = new WindowBudget(8192, 8192, 1000);
  private final WindowBudget geometry = new WindowBudget(4, 4, 10000);

  MirrorView(Context c) {
    super(c);
    artwork = new CatalogArtwork(c.getAssets());
    updateSamplingLayer();
    setContentDescription(EMPTY_DESCRIPTION);
  }

  void reset() {
    clearScreen();
    contentVersion = presentedVersion = presentedUpdates = lastPresentedAt = 0;
    totalRejected = imagePackets = 0;
    lastRejection = lastImageDetail = "None";
  }

  /** Erase stale pixels while retaining the last capture's diagnostic evidence. */
  void clearScreen() {
    menuMode = false;
    menu = null;
    menuArtwork = null;
    powerDialog.reset();
    if (bitmap != null) bitmap.recycle();
    bitmap = null;
    target = null;
    lastFrame = 0;
    partial = false;
    rejected = 0;
    geometry.reset();
    draws.reset();
    setContentDescription(EMPTY_DESCRIPTION);
    requestLayout();
    invalidate();
  }

  boolean partial() {
    return partial;
  }

  int rejected() {
    return rejected;
  }

  long totalRejected() {
    return totalRejected;
  }

  long imagePackets() {
    return imagePackets;
  }

  String lastImageDetail() {
    return lastImageDetail;
  }

  String lastRejection() {
    return lastRejection;
  }

  private void ensureGlyphAtlas() {
    if (glyphAtlas != null) return;
    int[] pixels = new int[96 * 128];
    for (int g = 0; g < 256; g++)
      for (int x = 0; x < 5; x++) {
        int bits = StockGlyphs.column(g, x);
        for (int y = 0; y < 8; y++)
          if ((bits & (1 << y)) != 0)
            pixels[((g / 16) * 8 + y) * 96 + (g % 16) * 6 + x] = Color.WHITE;
      }
    glyphAtlas = Bitmap.createBitmap(pixels, 96, 128, Bitmap.Config.ARGB_8888);
    glyphAtlas.setDensity(Bitmap.DENSITY_NONE);
  }

  private void drawGlyph(int glyph, int x, int y, int scale, int fg, int bg, boolean opaque) {
    if (x >= bitmap.getWidth()
        || y >= bitmap.getHeight()
        || x + 6 * scale <= 0
        || y + 8 * scale <= 0) return;
    p.setColorFilter(null);
    p.setStyle(Paint.Style.FILL);
    if (opaque) {
      p.setColor(color(bg));
      target.drawRect(x, y, x + 6 * scale, y + 8 * scale, p);
    }
    glyphSource.set((glyph % 16) * 6, (glyph / 16) * 8, (glyph % 16) * 6 + 6, (glyph / 16) * 8 + 8);
    glyphTarget.set(x, y, x + 6 * scale, y + 8 * scale);
    if (glyphColorFilter == null || glyphFilterColor != fg) {
      glyphFilterColor = fg;
      glyphColorFilter = new PorterDuffColorFilter(color(fg), PorterDuff.Mode.SRC_IN);
    }
    p.setColorFilter(glyphColorFilter);
    p.setFilterBitmap(false);
    target.drawBitmap(glyphAtlas, glyphSource, glyphTarget, p);
    p.setColorFilter(null);
  }

  private static int u(byte[] b, int i) {
    return FrameDecoder.u16(b, i);
  }

  private static int s(byte[] b, int i) {
    return (short) u(b, i);
  }

  private static int color(int rgb) {
    return Color.rgb(
        ((rgb >> 11) & 31) * 255 / 31, ((rgb >> 5) & 63) * 255 / 63, (rgb & 31) * 255 / 31);
  }

  private static Bitmap createSurface(int width, int height, Bitmap.Config config) {
    Bitmap result = Bitmap.createBitmap(width, height, config);
    result.setDensity(Bitmap.DENSITY_NONE);
    return result;
  }

  boolean apply(byte[] b) {
    if (!FrameValidator.valid(b)) {
      reject();
      return false;
    }
    b =
        powerDialog.text(
            b, bitmap == null ? 0 : bitmap.getWidth(), bitmap == null ? 0 : bitmap.getHeight());
    int op = b[2] & 255;
    if (op == 99) {
      if (b.length != 8) {
        reject();
        return false;
      }
      int w = u(b, 3), h = u(b, 5);
      if (w < 1 || h < 1 || w > 1024 || h > 1024 || (long) w * h > 1048576) {
        reject();
        return false;
      }
      if (bitmap == null || bitmap.getWidth() != w || bitmap.getHeight() != h) {
        if (!geometry.allow(1, android.os.SystemClock.elapsedRealtime())) {
          reject();
          return false;
        }
        Bitmap candidate = null;
        try {
          candidate = createSurface(w, h, Bitmap.Config.RGB_565);
          candidate.eraseColor(Color.BLACK);
          Canvas next = new Canvas(candidate);
          if (bitmap != null) bitmap.recycle();
          bitmap = candidate;
          target = next;
          lastFrame = 0;
        } catch (OutOfMemoryError | RuntimeException e) {
          if (candidate != null) candidate.recycle();
          reject();
          return false;
        }
        requestLayout();
        invalidate();
      }
      return true;
    }
    // FrameValidator already checks every wire length. There is no need to
    // allocate and re-validate a length table for each incoming draw record.
    if (op == 98 || target == null) {
      reject();
      return false;
    }
    if (!draws.allow(1, android.os.SystemClock.elapsedRealtime())) {
      reject();
      return false;
    }
    p.reset();
    p.setAntiAlias(false);
    p.setDither(false);
    p.setStyle(Paint.Style.STROKE);
    p.setStrokeWidth(1);
    int x = op == 0 ? 0 : s(b, 3), y = op == 0 ? 0 : s(b, 5);
    int panelWidth = bitmap.getWidth(), panelHeight = bitmap.getHeight();
    switch (op) {
      case 0:
        target.drawColor(color(u(b, 3)));
        rejected = 0;
        partial = false;
        break;
      case 1:
      case 2:
      case 3:
      case 4:
        {
          int w = u(b, 7), h = u(b, 9);
          p.setColor(color(u(b, op < 3 ? 11 : 13)));
          if (op < 3) {
            p.setStyle(Paint.Style.FILL);
            if (op == 1) LcdRaster.rectangle(x, y, w, h, panelWidth, panelHeight, lcdSink);
            else LcdRaster.fill(x, y, w, h, panelWidth, panelHeight, lcdSink);
          } else {
            p.setStyle(op == 4 ? Paint.Style.FILL : Paint.Style.STROKE);
            primitiveBounds.set(x, y, x + w, y + h);
            target.drawRoundRect(primitiveBounds, u(b, 11), u(b, 11), p);
            partial = true;
          }
          break;
        }
      case 5:
      case 6:
        p.setColor(color(u(b, 9)));
        p.setStyle(op == 6 ? Paint.Style.FILL : Paint.Style.STROKE);
        target.drawCircle(x, y, u(b, 7), p);
        partial = true;
        break;
      case 7:
      case 8:
        {
          p.setColor(color(u(b, 15)));
          p.setStyle(Paint.Style.FILL);
          if (op == 8) {
            LcdRaster.triangle(
                x, y, s(b, 7), s(b, 9), s(b, 11), s(b, 13), panelWidth, panelHeight, lcdSink);
          } else {
            LcdRaster.line(x, y, s(b, 7), s(b, 9), panelWidth, panelHeight, lcdSink);
            LcdRaster.line(s(b, 7), s(b, 9), s(b, 11), s(b, 13), panelWidth, panelHeight, lcdSink);
            LcdRaster.line(s(b, 11), s(b, 13), x, y, panelWidth, panelHeight, lcdSink);
          }
          break;
        }
      case 9:
      case 10:
        p.setColor(color(u(b, 11)));
        p.setStyle(op == 10 ? Paint.Style.FILL : Paint.Style.STROKE);
        target.drawOval(x - u(b, 7), y - u(b, 9), x + u(b, 7), y + u(b, 9), p);
        partial = true;
        break;
      case 11:
        p.setColor(color(u(b, 11)));
        p.setStyle(Paint.Style.FILL);
        LcdRaster.line(x, y, s(b, 7), s(b, 9), panelWidth, panelHeight, lcdSink);
        break;
      case 12:
        {
          float outer = u(b, 7), inner = u(b, 9);
          if (inner > outer) {
            reject();
            return false;
          }
          float radius = (outer + inner) / 2;
          p.setStrokeWidth(Math.max(1, outer - inner));
          p.setColor(color(u(b, 15)));
          int start = u(b, 11) % 360, end = u(b, 13);
          int sweep = end - start;
          if (sweep < 0) sweep = ((sweep % 360) + 360) % 360;
          primitiveBounds.set(x - radius, y - radius, x + radius, y + radius);
          target.drawArc(primitiveBounds, start + 90, Math.min(sweep, 360), false, p);
          partial = true;
          break;
        }
      case 13:
        p.setColor(color(u(b, 13)));
        p.setStrokeWidth(Math.min(u(b, 11), 1024));
        target.drawLine(x, y, s(b, 7), s(b, 9), p);
        partial = true;
        break;
      case 14:
      case 15:
      case 16:
      case 17:
        {
          try {
            ensureGlyphAtlas();
          } catch (OutOfMemoryError e) {
            reject("Font atlas allocation failed");
            return false;
          }
          if (!NativeText.render(b, bitmap.getWidth(), textSink)) {
            reject("Unsupported text glyph or scale");
            return false;
          }
          partial = true; // Font face/metrics are absent even when alignment is encoded.
          break;
        }
      case 18:
        imagePackets++;
        Bitmap image = artwork.resolve(b, panelWidth, panelHeight);
        if (image == null) {
          String wire =
              new String(b, 12, b.length - 12, java.nio.charset.StandardCharsets.US_ASCII)
                  .replaceAll("[^ -~]", "?");
          lastImageDetail =
              panelWidth
                  + "x"
                  + panelHeight
                  + " fs="
                  + (b[11] & 255)
                  + " length="
                  + b.length
                  + " path="
                  + (wire.isEmpty() ? "<empty>" : wire);
          reject("Image missing from catalog or mismatched screen profile");
          return false;
        }
        if (u(b, 7) == 1) {
          x += (panelWidth - image.getWidth()) / 2;
          y += (panelHeight - image.getHeight()) / 2;
        }
        p.setFilterBitmap(false);
        target.drawBitmap(image, x, y, p);
        break;
      case 20:
        p.setColor(color(u(b, 9)));
        p.setStyle(Paint.Style.FILL);
        LcdRaster.fill(x, y, 1, u(b, 7), panelWidth, panelHeight, lcdSink);
        break;
      case 21:
        p.setColor(color(u(b, 9)));
        p.setStyle(Paint.Style.FILL);
        LcdRaster.fill(x, y, u(b, 7), 1, panelWidth, panelHeight, lcdSink);
        break;
      default:
        reject();
        return false;
    }
    contentVersion++;
    lastFrame = android.os.SystemClock.elapsedRealtime();
    if (!RECEIVED_DESCRIPTION.contentEquals(
        getContentDescription() == null ? "" : getContentDescription()))
      setContentDescription(RECEIVED_DESCRIPTION);
    postInvalidateOnAnimation();
    return true;
  }

  private void reject() {
    reject("Invalid or unsupported draw, geometry or rate limit");
  }

  private void reject(String reason) {
    partial = true;
    rejected++;
    totalRejected++;
    lastRejection = reason;
  }

  @Override
  protected void onMeasure(int width, int height) {
    float density = getResources().getDisplayMetrics().density;
    int horizontalPadding = getPaddingLeft() + getPaddingRight();
    int verticalPadding = getPaddingTop() + getPaddingBottom();
    int w =
        MeasureSpec.getMode(width) == MeasureSpec.UNSPECIFIED
            ? Math.max(
                getSuggestedMinimumWidth(),
                (bitmap == null ? Math.round(240 * density) : bitmap.getWidth())
                    + horizontalPadding)
            : MeasureSpec.getSize(width);
    // Reserve room for connection, actions, rotary controls and app navigation.
    // Small phones need a smaller preview; the source bitmap remains unchanged.
    getWindowVisibleDisplayFrame(windowFrame);
    int availableHeight =
        windowFrame.height() > 0
            ? windowFrame.height()
            : getResources().getDisplayMetrics().heightPixels;
    int previewLimit =
        Math.max(Math.round(96 * density), availableHeight - Math.round(488 * density));
    int h =
        bitmap == null
            ? Math.round(96 * density) + verticalPadding
            : Math.round(
                    Math.max(0, w - horizontalPadding)
                        * (float) bitmap.getHeight()
                        / bitmap.getWidth())
                + verticalPadding;
    if (expanded) {
      if (MeasureSpec.getMode(height) != MeasureSpec.UNSPECIFIED) h = MeasureSpec.getSize(height);
    } else h = Math.min(previewLimit, h);
    // An unavailable screen should not push the actual controls below the fold.
    // Respect an exact parent size in renderer fixtures and embedded layouts.
    setMeasuredDimension(
        resolveSize(w, width), resolveSize(Math.max(getSuggestedMinimumHeight(), h), height));
  }

  @Override
  protected void onDraw(Canvas c) {
    super.onDraw(c);
    c.drawColor(Color.BLACK);
    if (menuMode) {
      drawMenu(c);
      return;
    }
    Paint p = viewPaint;
    p.reset();
    p.setDither(false);
    p.setAntiAlias(false);
    if (bitmap == null) {
      p.setColor(0xffbab0c0);
      p.setTextSize(16 * getResources().getDisplayMetrics().scaledDensity);
      p.setTextAlign(Paint.Align.CENTER);
      p.setAntiAlias(true);
      float x = (getPaddingLeft() + getWidth() - getPaddingRight()) / 2f;
      float y =
          (getPaddingTop() + getHeight() - getPaddingBottom() - p.ascent() - p.descent()) / 2f;
      c.drawText("No screen received", x, y, p);
    } else {
      if (!viewport.fit(
          bitmap.getWidth(),
          bitmap.getHeight(),
          getWidth(),
          getHeight(),
          getPaddingLeft(),
          getPaddingTop(),
          getPaddingRight(),
          getPaddingBottom(),
          scalingMode)) return;
      displayBounds.set(viewport.left, viewport.top, viewport.right, viewport.bottom);
      p.setFilterBitmap(viewport.filtered);
      c.drawBitmap(bitmap, null, displayBounds, p);
      if (lastFrame > 0 && contentVersion != presentedVersion) {
        presentedVersion = contentVersion;
        presentedUpdates++;
        lastPresentedAt = android.os.SystemClock.elapsedRealtime();
      }
    }
  }
}
