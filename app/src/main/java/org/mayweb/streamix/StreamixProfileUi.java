package org.mayweb.streamix;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

public final class StreamixProfileUi {
  private static Typeface regular;
  private static Typeface medium;

  private StreamixProfileUi() {}

  public static void applyTypeface(View view) {
    Context context = view.getContext();
    if (regular == null) {
      regular = Typeface.createFromAsset(context.getAssets(), "fonts/sx_outfit_regular.ttf");
      medium = Typeface.createFromAsset(context.getAssets(), "fonts/sx_outfit_medium.ttf");
    }
    if (view instanceof TextView) {
      TextView text = (TextView) view;
      boolean bold =
          text.getTypeface() != null
              && (text.getTypeface().isBold() || text.getTypeface().equals(medium));
      text.setTypeface(bold ? medium : regular);
    }
    if (view instanceof ViewGroup) {
      ViewGroup group = (ViewGroup) view;
      for (int i = 0; i < group.getChildCount(); i++) applyTypeface(group.getChildAt(i));
    }
  }

  public static void applyInsets(final View root, final boolean television) {
    final int left = root.getPaddingLeft();
    final int top = root.getPaddingTop();
    final int right = root.getPaddingRight();
    final int bottom = root.getPaddingBottom();
    ViewCompat.setOnApplyWindowInsetsListener(
        root,
        (view, windowInsets) -> {
          Insets bars =
              windowInsets.getInsets(
                  WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
          view.setPadding(
              left + bars.left, top + bars.top, right + bars.right, bottom + bars.bottom);
          return windowInsets;
        });
    ViewCompat.requestApplyInsets(root);
  }

  public static boolean animationsEnabled(Context context) {
    try {
      return Settings.Global.getFloat(
              context.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
          != 0f;
    } catch (Exception ignored) {
      return true;
    }
  }

  /** Keyboard and large-font safe wrapper for the supplied create/edit/delete cards. */
  public static void attachDialogCard(
      Activity activity, FrameLayout scene, View card, boolean television) {
    applyTypeface(card);
    ScrollView scroll = new ScrollView(activity);
    scroll.setFillViewport(true);
    scroll.setClipToPadding(false);
    scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
    scroll.setVerticalScrollBarEnabled(false);
    FrameLayout canvas = new FrameLayout(activity);
    canvas.addView(
        card,
        new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER));
    scroll.addView(
        canvas,
        new ScrollView.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    float density = activity.getResources().getDisplayMetrics().density;
    int width = activity.getResources().getDisplayMetrics().widthPixels;
    int maxWidth = Math.round((television ? 590 : 560) * density);
    int usable = Math.max(1, width - scene.getPaddingLeft() - scene.getPaddingRight());
    scene.addView(
        scroll,
        new FrameLayout.LayoutParams(
            Math.min(maxWidth, usable), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));
  }
}
