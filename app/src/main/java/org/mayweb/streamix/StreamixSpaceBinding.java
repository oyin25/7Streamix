package org.mayweb.streamix;

import android.view.LayoutInflater;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Chooser-independent binding; does not replace Sketchware's generated ProfileBinding. */
public final class StreamixSpaceBinding {
  private final FrameLayout root;
  public final ImageView profileAvatar;
  public final LinearLayout profileRoot;
  public final TextView profileUserName;
  public final TextView profileSelectedName;
  public final TextView profileUserId;
  public final TextView profilePlanBadge;
  public final TextView premiumTitle;
  public final TextView premiumDesc;
  public final View profileBack;
  public final View profileIdRow;
  public final View rowConnectTv;
  public final View quickDevices;
  public final View quickWatchlist;
  public final View quickDownloads;
  public final View profilePremiumCard;
  public final View rowProfiles;
  public final View rowAccountSettings;
  public final View rowManageSubscription;
  public final View rowSupportCenter;
  public final View rowLogout;

  private StreamixSpaceBinding(FrameLayout view) {
    root = view;
    profileAvatar = require(view, R.id.profileAvatar);
    profileRoot = require(view, R.id.profileRoot);
    profileUserName = require(view, R.id.profileUserName);
    profileSelectedName = require(view, R.id.profileSelectedName);
    profileUserId = require(view, R.id.profileUserId);
    profilePlanBadge = require(view, R.id.profilePlanBadge);
    premiumTitle = require(view, R.id.premiumTitle);
    premiumDesc = require(view, R.id.premiumDesc);
    profileBack = require(view, R.id.profileBack);
    profileIdRow = require(view, R.id.profileIdRow);
    rowConnectTv = require(view, R.id.rowConnectTv);
    quickDevices = require(view, R.id.quickDevices);
    quickWatchlist = require(view, R.id.quickWatchlist);
    quickDownloads = require(view, R.id.quickDownloads);
    profilePremiumCard = require(view, R.id.profilePremiumCard);
    rowProfiles = require(view, R.id.rowProfiles);
    rowAccountSettings = require(view, R.id.rowAccountSettings);
    rowManageSubscription = require(view, R.id.rowManageSubscription);
    rowSupportCenter = require(view, R.id.rowSupportCenter);
    rowLogout = require(view, R.id.rowLogout);
  }

  private static <T extends View> T require(View root, int id) {
    T view = root.findViewById(id);
    if (view == null) throw new IllegalStateException("Missing My space view: " + id);
    return view;
  }

  public static StreamixSpaceBinding inflate(LayoutInflater inflater, boolean television) {
    return new StreamixSpaceBinding(
        (FrameLayout)
            inflater.inflate(
                television ? R.layout.sx_space_profile_tv : R.layout.sx_space_profile,
                null,
                false));
  }

  public FrameLayout getRoot() {
    return root;
  }
}
