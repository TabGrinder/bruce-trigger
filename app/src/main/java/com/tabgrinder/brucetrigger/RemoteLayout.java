package com.tabgrinder.brucetrigger;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;

/** Keeps the mirror and controls together, with scrolling when text or window size needs it. */
final class RemoteLayout extends LinearLayout {
  private int viewport;
  private View screen, encoder, status, keys, message;
  private final float density;
  private boolean columns;
  private int leftWidth, rightWidth, contentHeight;

  RemoteLayout(Context context) {
    super(context);
    density = getResources().getDisplayMetrics().density;
    setOrientation(VERTICAL);
    setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
  }

  void bind(View screen, View status, View encoder, View keys, View message) {
    this.screen = screen;
    this.status = status;
    this.encoder = encoder;
    this.keys = keys;
    this.message = message;
  }

  void viewport(int height) { viewport = height; }

  private int dp(float value) { return Math.round(value * density); }

  private static int margins(View child) {
    LayoutParams params = (LayoutParams) child.getLayoutParams();
    return params.topMargin + params.bottomMargin;
  }

  private static void measureExact(View child, int width, int height) {
    child.measure(MeasureSpec.makeMeasureSpec(Math.max(0, width), MeasureSpec.EXACTLY),
        MeasureSpec.makeMeasureSpec(Math.max(0, height), MeasureSpec.EXACTLY));
  }

  private static int naturalHeight(View child, int width) {
    if (child.getVisibility() == GONE) return 0;
    child.measure(MeasureSpec.makeMeasureSpec(Math.max(0, width), MeasureSpec.EXACTLY),
        MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
    return child.getMeasuredHeight();
  }

  /** Equal-width keys must fit their largest label, including the user's font size. */
  private int minimumKeysWidth() {
    int cell = dp(54);
    ViewGroup row = (ViewGroup) keys;
    for (int i = 0; i < row.getChildCount(); i++) {
      View key = row.getChildAt(i);
      key.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
          MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
      LayoutParams params = (LayoutParams) key.getLayoutParams();
      cell = Math.max(cell, key.getMeasuredWidth() + params.leftMargin + params.rightMargin);
    }
    return row.getPaddingLeft() + row.getPaddingRight() + cell * row.getChildCount();
  }

  private int keysHeight(int width) {
    ViewGroup row = (ViewGroup) keys;
    int cellWidth = Math.max(0, width - row.getPaddingLeft() - row.getPaddingRight())
        / Math.max(1, row.getChildCount());
    int height = dp(58);
    for (int i = 0; i < row.getChildCount(); i++) {
      View key = row.getChildAt(i);
      LayoutParams params = (LayoutParams) key.getLayoutParams();
      int available = cellWidth - params.leftMargin - params.rightMargin;
      height = Math.max(height, naturalHeight(key, available) + margins(key));
    }
    return height + row.getPaddingTop() + row.getPaddingBottom();
  }

  private int minimumDial() {
    // EncoderControl gives its centre button 55% of the dial. Preserve the
    // label and the 48 dp minimum even when font scaling needs a larger dial.
    View centre = ((ViewGroup) encoder).getChildAt(0);
    centre.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
        MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
    return Math.max(dp(160), (int) Math.ceil(
        Math.max(centre.getMeasuredWidth(), centre.getMeasuredHeight()) / .55));
  }

  @Override protected void onMeasure(int widthSpec, int heightSpec) {
    columns = false;
    if (screen == null) { super.onMeasure(widthSpec, heightSpec); return; }
    int width = Math.max(0, MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight());
    int room = Math.max(0, viewport - getPaddingTop() - getPaddingBottom());
    int dialMinimum = minimumDial();
    int keysMinimum = minimumKeysWidth();
    status.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
        MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
    int leftMinimum = Math.max(dp(240), status.getMeasuredWidth());
    int rightMinimum = Math.max(dp(216), Math.max(dialMinimum, keysMinimum));
    int gap = dp(12);
    // A short, wide viewport benefits from two columns. The measured text
    // minimums, rather than orientation alone, decide whether they fit.
    columns = room > 0 && width >= dp(560) && width > room
        && width >= leftMinimum + gap + rightMinimum;
    if (columns) {
      rightWidth = Math.min(width - gap - leftMinimum,
          Math.max(rightMinimum, Math.min(dp(320), Math.round(width * .38f))));
      leftWidth = width - gap - rightWidth;
      int keyHeight = keysHeight(rightWidth);
      int messageHeight = naturalHeight(message, rightWidth);
      int dial = Math.max(dialMinimum, Math.min(Math.min(dp(280), rightWidth),
          room - keyHeight - messageHeight - margins(keys) - margins(message)));
      int statusHeight = Math.max(dp(48), naturalHeight(status, leftWidth));
      int panel = Math.max(dp(104), Math.min(
          Math.round((leftWidth - dp(16)) * 170f / 320f) + dp(16),
          room - statusHeight - margins(status)));
      measureExact(screen, leftWidth, panel);
      measureExact(status, leftWidth, statusHeight);
      measureExact(encoder, dial, dial);
      measureExact(keys, rightWidth, keyHeight);
      contentHeight = Math.max(room, Math.max(panel + statusHeight + margins(status),
          dial + keyHeight + messageHeight + margins(keys) + margins(message)));
      setMeasuredDimension(resolveSize(width + getPaddingLeft() + getPaddingRight(), widthSpec),
          resolveSize(contentHeight + getPaddingTop() + getPaddingBottom(), heightSpec));
      return;
    }

    int statusHeight = Math.max(dp(48), naturalHeight(status, width));
    int keyHeight = keysHeight(width);
    int messageHeight = naturalHeight(message, width);
    int fixed = statusHeight + keyHeight + messageHeight + margins(status)
        + margins(keys) + margins(message);
    int idealScreen = Math.round((width - dp(16)) * 170f / 320f) + dp(16);
    int dial = Math.min(width, Math.min(Math.max(dp(280), dialMinimum),
        Math.max(Math.max(dp(180), dialMinimum), room - fixed - idealScreen)));
    int panel = Math.max(dp(104), Math.min(idealScreen, room - fixed - dial));
    screen.getLayoutParams().height = panel;
    encoder.getLayoutParams().width = dial;
    encoder.getLayoutParams().height = dial;
    status.getLayoutParams().height = statusHeight;
    keys.getLayoutParams().height = keyHeight;
    super.onMeasure(widthSpec, heightSpec);
  }

  @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
    if (!columns) { super.onLayout(changed, left, top, right, bottom); return; }
    int x = getPaddingLeft();
    int leftHeight = screen.getMeasuredHeight() + status.getMeasuredHeight() + margins(status);
    int y = getPaddingTop() + Math.max(0, (contentHeight - leftHeight) / 2);
    screen.layout(x, y, x + leftWidth, y + screen.getMeasuredHeight());
    y += screen.getMeasuredHeight() + ((LayoutParams) status.getLayoutParams()).topMargin;
    status.layout(x, y, x + leftWidth, y + status.getMeasuredHeight());

    x += leftWidth + dp(12);
    int messageHeight = message.getVisibility() == GONE ? 0 : message.getMeasuredHeight();
    int rightHeight = encoder.getMeasuredHeight() + keys.getMeasuredHeight()
        + messageHeight + margins(keys) + margins(message);
    y = getPaddingTop() + Math.max(0, (contentHeight - rightHeight) / 2);
    int dialX = x + (rightWidth - encoder.getMeasuredWidth()) / 2;
    encoder.layout(dialX, y, dialX + encoder.getMeasuredWidth(), y + encoder.getMeasuredHeight());
    y += encoder.getMeasuredHeight() + ((LayoutParams) keys.getLayoutParams()).topMargin;
    keys.layout(x, y, x + rightWidth, y + keys.getMeasuredHeight());
    y += keys.getMeasuredHeight() + ((LayoutParams) keys.getLayoutParams()).bottomMargin
        + ((LayoutParams) message.getLayoutParams()).topMargin;
    if (message.getVisibility() != GONE)
      message.layout(x, y, x + rightWidth, y + messageHeight);
  }

  static final class ViewportScroll extends ScrollView {
    ViewportScroll(Context context) {
      super(context);
      setFillViewport(false);
      setClipToPadding(false);
      setVerticalScrollBarEnabled(false);
    }
    @Override protected void onMeasure(int width, int height) {
      if (getChildCount() > 0 && getChildAt(0) instanceof RemoteLayout)
        ((RemoteLayout) getChildAt(0)).viewport(MeasureSpec.getSize(height));
      super.onMeasure(width, height);
    }
  }
}
