package org.mayweb.streamix;

import android.app.Activity;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

public final class StreamixSpaceUi {
  private static Typeface regular, medium;

  private StreamixSpaceUi() {}

  public static void applyTypeface(View view) {
    if (regular == null) {
      regular =
          Typeface.createFromAsset(view.getContext().getAssets(), "fonts/sx_outfit_regular.ttf");
      medium =
          Typeface.createFromAsset(view.getContext().getAssets(), "fonts/sx_outfit_medium.ttf");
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

  public static void install(
      final Activity activity, final StreamixSpaceBinding binding, final boolean tv) {
    applyTypeface(binding.getRoot());
    binding.profileAvatar.setClipToOutline(true);
    final View foreground = binding.getRoot().findViewById(R.id.sxSpaceForeground);
    final int l = foreground.getPaddingLeft(),
        t = foreground.getPaddingTop(),
        r = foreground.getPaddingRight(),
        b = foreground.getPaddingBottom();
    ViewCompat.setOnApplyWindowInsetsListener(
        foreground,
        (view, insets) -> {
          Insets bars =
              insets.getInsets(
                  WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
          view.setPadding(l + bars.left, t + bars.top, r + bars.right, b + bars.bottom);
          view.post(() -> adapt(activity, binding, tv));
          return insets;
        });
    foreground.addOnLayoutChangeListener(
        (view, left, top, right, bottom, ol, ot, or, ob) -> {
          if (right - left != or - ol || bottom - top != ob - ot)
            view.post(() -> adapt(activity, binding, tv));
        });
    ViewCompat.requestApplyInsets(foreground);
    foreground.post(
        () -> {
          adapt(activity, binding, tv);
          if (tv) binding.rowProfiles.requestFocus();
        });
  }

  private static void adapt(Activity activity, StreamixSpaceBinding binding, boolean tv) {
    View foreground = binding.getRoot().findViewById(R.id.sxSpaceForeground);
    int available =
        foreground.getWidth() - foreground.getPaddingLeft() - foreground.getPaddingRight();
    if (available <= 0) return;
    float density = activity.getResources().getDisplayMetrics().density;
    float font = activity.getResources().getConfiguration().fontScale;
    int width = StreamixSpaceLayout.contentWidth(available, density, tv);
    ViewGroup.LayoutParams rootParams = binding.profileRoot.getLayoutParams();
    if (rootParams.width != width) {
      rootParams.width = width;
      binding.profileRoot.setLayoutParams(rootParams);
    }
    View header = binding.getRoot().findViewById(R.id.profileTopBar);
    LinearLayout.LayoutParams headerParams = (LinearLayout.LayoutParams) header.getLayoutParams();
    if (headerParams.width != width) {
      headerParams.width = width;
      headerParams.gravity = Gravity.CENTER_HORIZONTAL;
      header.setLayoutParams(headerParams);
    }
    binding
        .getRoot()
        .findViewById(R.id.sxSpaceBrand)
        .setVisibility(!tv && (width / density < 300 || font > 1.25f) ? View.GONE : View.VISIBLE);
    if (tv) {
      boolean stacked = StreamixSpaceLayout.stackTvColumns(width / density, font);
      LinearLayout columns = binding.getRoot().findViewById(R.id.sxSpaceColumns);
      View identity = binding.getRoot().findViewById(R.id.sxSpaceIdentityColumn);
      View actions = binding.getRoot().findViewById(R.id.sxSpaceActionsColumn);
      int orientation = stacked ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL;
      if (columns.getOrientation() != orientation) columns.setOrientation(orientation);
      LinearLayout.LayoutParams left = (LinearLayout.LayoutParams) identity.getLayoutParams();
      int wanted = stacked ? ViewGroup.LayoutParams.MATCH_PARENT : Math.round(248 * density);
      if (left.width != wanted) {
        left.width = wanted;
        identity.setLayoutParams(left);
      }
      LinearLayout.LayoutParams right = (LinearLayout.LayoutParams) actions.getLayoutParams();
      int desired = stacked ? ViewGroup.LayoutParams.MATCH_PARENT : 0;
      int margin = Math.round(24 * density);
      if (right.width != desired
          || right.weight != (stacked ? 0 : 1)
          || right.topMargin != (stacked ? margin : 0)) {
        right.width = desired;
        right.weight = stacked ? 0 : 1;
        right.setMarginStart(stacked ? 0 : margin);
        right.topMargin = stacked ? margin : 0;
        actions.setLayoutParams(right);
      }
      wireRemote(binding, stacked);
    } else {
      LinearLayout identity = binding.getRoot().findViewById(R.id.profileIdentityMain);
      View identityText = binding.getRoot().findViewById(R.id.profileIdentityText);
      boolean stackIdentity = width / density < 320 || font > 1.35f;
      int identityOrientation = stackIdentity ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL;
      if (identity.getOrientation() != identityOrientation)
        identity.setOrientation(identityOrientation);
      LinearLayout.LayoutParams textParams =
          (LinearLayout.LayoutParams) identityText.getLayoutParams();
      int textWidth = stackIdentity ? ViewGroup.LayoutParams.MATCH_PARENT : 0;
      int textTop = stackIdentity ? Math.round(14 * density) : 0;
      if (textParams.width != textWidth || textParams.topMargin != textTop) {
        textParams.width = textWidth;
        textParams.weight = stackIdentity ? 0 : 1;
        textParams.setMarginStart(stackIdentity ? 0 : Math.round(14 * density));
        textParams.topMargin = textTop;
        identityText.setLayoutParams(textParams);
      }
      LinearLayout quick = binding.getRoot().findViewById(R.id.profileQuickActions);
      boolean stacked = StreamixSpaceLayout.stackQuickActions(width / density, font);
      int orientation = stacked ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL;
      if (quick.getOrientation() != orientation) quick.setOrientation(orientation);
      for (int i = 0; i < quick.getChildCount(); i++) {
        View item = quick.getChildAt(i);
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) item.getLayoutParams();
        int desired = stacked ? ViewGroup.LayoutParams.MATCH_PARENT : 0;
        float weight = stacked ? 0 : 1;
        if (lp.width != desired || lp.weight != weight) {
          lp.width = desired;
          lp.weight = weight;
          item.setLayoutParams(lp);
        }
      }
    }
  }

  private static void wireRemote(StreamixSpaceBinding b, boolean stacked) {
    View[] grid = {
      b.quickWatchlist,
      b.quickDownloads,
      b.quickDevices,
      b.profilePremiumCard,
      b.rowConnectTv,
      b.rowAccountSettings,
      b.rowManageSubscription,
      b.rowSupportCenter
    };
    View[] sidebar = {b.profileBack, b.profileIdRow, b.rowProfiles, b.rowLogout};
    for (int i = 0; i < sidebar.length; i++) {
      sidebar[i].setNextFocusUpId(sidebar[Math.max(0, i - 1)].getId());
      sidebar[i].setNextFocusDownId(
          i == sidebar.length - 1 && stacked
              ? grid[0].getId()
              : sidebar[Math.min(sidebar.length - 1, i + 1)].getId());
      sidebar[i].setNextFocusRightId(grid[Math.min(6, i * 2)].getId());
    }
    for (int i = 0; i < grid.length; i++) {
      grid[i].setNextFocusUpId(
          i < 2 ? (stacked ? b.rowLogout.getId() : b.profileBack.getId()) : grid[i - 2].getId());
      grid[i].setNextFocusDownId(i + 2 < grid.length ? grid[i + 2].getId() : grid[i].getId());
      grid[i].setNextFocusLeftId(
          i % 2 == 1 ? grid[i - 1].getId() : sidebar[Math.min(3, i / 2 + 1)].getId());
      grid[i].setNextFocusRightId(i % 2 == 0 ? grid[i + 1].getId() : grid[i].getId());
    }
  }
}
