package org.mayweb.streamix;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.ScrollView;
import android.widget.ImageView;
import android.widget.FrameLayout;
import android.widget.EditText;
import android.text.InputType;
import android.graphics.Typeface;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;
import com.google.android.gms.auth.api.signin.GoogleSignIn;
import com.google.android.gms.auth.api.signin.GoogleSignInClient;
import com.google.android.gms.auth.api.signin.GoogleSignInOptions;
import com.google.android.gms.tasks.OnCompleteListener;
import com.google.android.gms.tasks.Task;
import org.json.JSONArray;
import org.json.JSONObject;

public class ProfileActivity extends AppCompatActivity {

  private StreamixSpaceBinding binding;

  private StreamixAccountApiClient accountApi;
  private static final int REQUEST_PREMIUM_PAYMENT = 7401;
  private static final int REQUEST_CHOOSE_PROFILE = 7402;

  private AlertDialog devicesDialog;
  private Dialog profileSecurityDialog;
  private Dialog profilePinEditorDialog;
  private Dialog profileTrustedDevicesDialog;

  private boolean tvProfileMode;

  @Override
  protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);

    tvProfileMode = isTvDevice();
    binding = StreamixSpaceBinding.inflate(getLayoutInflater(), tvProfileMode);

    setContentView(binding.getRoot());

    initializeLogic();
  }

  private void initializeLogic() {
    setupSystemBars();

    if (!StreamixSession.isLoggedIn(this)) {
      startActivity(new Intent(this, LoginActivity.class));

      finish();
      return;
    }

    accountApi = new StreamixAccountApiClient(this);

    setupProfileActions();

    StreamixSpaceUi.install(this, binding, tvProfileMode);
    if (tvProfileMode) enterTvProfileImmersiveMode();

    bindCurrentUser();
  }

  private void bindCurrentUser() {
    String accountName = clean(StreamixSession.getName(this));

    String selectedProfile = clean(StreamixSession.getSelectedProfileName(this));

    if (accountName.isEmpty()) {
      accountName = "Streamix User";
    }

    if (selectedProfile.isEmpty()) {
      selectedProfile = "Primary profile";
    }

    binding.profileUserName.setText(accountName);

    binding.profileSelectedName.setText(
        selectedProfile + (StreamixSession.isSelectedProfileKids(this) ? " • Kids" : ""));

    int userId = StreamixSession.getUserId(this);

    binding.profileUserId.setText(userId > 0 ? "ID · " + userId : "ID · guest");

    boolean pro = StreamixSession.isPro(this);

    binding.profilePlanBadge.setText(pro ? "PRO" : "FREE");

    binding.premiumTitle.setText(pro ? "Streamix Premium" : "Upgrade to Streamix Premium");

    binding.premiumDesc.setText(
        pro
            ? "Your Premium benefits and subscription"
            : "Unlock Premium benefits and subscription features");

    /*
     * ProfileActivity must represent the active Streamix profile.
     * If the selected sub-profile has no avatar_url, do NOT fall back
     * to the account owner's avatar.
     */
    StreamixProfileAvatar.bindActiveAvatar(this, binding.profileAvatar, R.drawable.sx_space_person);
  }

  private void setupProfileActions() {
    binding.profileBack.setOnClickListener(
        new View.OnClickListener() {
          @Override
          public void onClick(View view) {
            finish();
          }
        });

    binding.profileIdRow.setOnClickListener(
        new View.OnClickListener() {
          @Override
          public void onClick(View view) {
            copyUserId();
          }
        });

    binding.rowConnectTv.setOnClickListener(
        new View.OnClickListener() {
          @Override
          public void onClick(View view) {
            startActivity(new Intent(ProfileActivity.this, PairTvActivity.class));
          }
        });

    binding.quickDevices.setOnClickListener(
        new View.OnClickListener() {
          @Override
          public void onClick(View view) {
            /*
             * Devices is account management only.
             * PairTvActivity remains exclusive to
             * the separate "Connect a TV" row.
             */
            showConnectedDevicesDialog();
          }
        });

    binding.quickWatchlist.setOnClickListener(
        new View.OnClickListener() {
          @Override
          public void onClick(View view) {
            Intent intent = new Intent(ProfileActivity.this, SeeAllActivity.class);

            intent.putExtra("category_title", "My Watchlist");

            intent.putExtra("category_key", "watchlist");

            intent.putExtra("source", "watchlist");

            startActivity(intent);
          }
        });

    binding.quickDownloads.setOnClickListener(
        new View.OnClickListener() {
          @Override
          public void onClick(View view) {
            Intent intent = new Intent(ProfileActivity.this, MainActivity.class);

            intent.putExtra("open_download_library", true);

            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);

            startActivity(intent);
          }
        });

    binding.profilePremiumCard.setOnClickListener(
        new View.OnClickListener() {
          @Override
          public void onClick(View view) {
            openPremiumCheckout();
          }
        });

    binding.rowProfiles.setOnClickListener(
        new View.OnClickListener() {
          @Override
          public void onClick(View view) {
            openProfileChooser();
          }
        });

    installProfileSettingsRow();

    binding.rowAccountSettings.setOnClickListener(
        new View.OnClickListener() {
          @Override
          public void onClick(View view) {
            Toast.makeText(
                    ProfileActivity.this,
                    "Account settings coming soon.",
                    Toast.LENGTH_SHORT)
                .show();
          }
        });

    binding.rowManageSubscription.setOnClickListener(
        new View.OnClickListener() {
          @Override
          public void onClick(View view) {
            Toast.makeText(
                    ProfileActivity.this,
                    "Subscription management coming soon.",
                    Toast.LENGTH_SHORT)
                .show();
          }
        });

    binding.rowSupportCenter.setOnClickListener(
        new View.OnClickListener() {
          @Override
          public void onClick(View view) {
            Toast.makeText(ProfileActivity.this, "Support center coming soon.", Toast.LENGTH_SHORT)
                .show();
          }
        });

    binding.rowLogout.setOnClickListener(
        new View.OnClickListener() {
          @Override
          public void onClick(View view) {
            confirmLogout();
          }
        });
  }

  private void installProfileSettingsRow() {
    if (binding == null || binding.rowAccountSettings == null) return;
    ViewGroup parent = (ViewGroup) binding.rowAccountSettings.getParent();
    if (parent == null) return;

    final LinearLayout row = new LinearLayout(this);
    row.setOrientation(LinearLayout.HORIZONTAL);
    row.setGravity(Gravity.CENTER_VERTICAL);
    row.setPadding(tvDp(20), tvDp(14), tvDp(16), tvDp(14));
    row.setMinimumHeight(tvDp(tvProfileMode ? 78 : 68));
    row.setClickable(true);
    row.setFocusable(true);
    row.setBackground(createTvCardBackground("#8A121215", "#20FFFFFF", 18, 1));
    row.setContentDescription("Profile settings");

    ImageView icon = new ImageView(this);
    icon.setImageResource(R.drawable.ic_profile_settings);
    icon.setColorFilter(Color.parseColor("#D5EA32"));
    icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
    row.addView(icon, new LinearLayout.LayoutParams(tvDp(30), tvDp(30)));

    LinearLayout copy = new LinearLayout(this);
    copy.setOrientation(LinearLayout.VERTICAL);
    LinearLayout.LayoutParams copyLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
    copyLp.leftMargin = tvDp(16);
    row.addView(copy, copyLp);

    TextView title = securityText("Profile settings", tvProfileMode ? 17f : 16f, Color.WHITE, true);
    copy.addView(title);
    TextView subtitle = securityText("PIN, trusted devices and profile security", tvProfileMode ? 13.5f : 12.5f, Color.parseColor("#979CA5"), false);
    copy.addView(subtitle);

    ImageView chevron = new ImageView(this);
    chevron.setImageResource(R.drawable.ic_profile_chevron_right);
    chevron.setColorFilter(Color.parseColor("#D5EA32"));
    chevron.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
    row.addView(chevron, new LinearLayout.LayoutParams(tvDp(20), tvDp(20)));

    ViewGroup.LayoutParams source = binding.rowAccountSettings.getLayoutParams();
    ViewGroup.LayoutParams params;
    if (source instanceof LinearLayout.LayoutParams) {
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams((LinearLayout.LayoutParams) source);
      lp.topMargin = Math.max(lp.topMargin, tvDp(10));
      params = lp;
    } else if (source instanceof ViewGroup.MarginLayoutParams) {
      params = new ViewGroup.MarginLayoutParams((ViewGroup.MarginLayoutParams) source);
    } else {
      params = new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    int accountIndex = parent.indexOfChild(binding.rowAccountSettings);
    parent.addView(row, Math.max(0, accountIndex), params);

    row.setOnClickListener(new View.OnClickListener() {
      @Override
      public void onClick(View view) {
        startActivity(new Intent(ProfileActivity.this, ProfileSettingsActivity.class));
      }
    });
  }

  // ============================================================
  // PROFILE SECURITY
  // ============================================================

  private void openSelectedProfileSecurity() {
    final int profileId = StreamixSession.getSelectedProfileId(this);
    if (profileId <= 0) {
      Toast.makeText(this, "Choose a profile first.", Toast.LENGTH_SHORT).show();
      return;
    }

    if (!StreamixSession.isSelectedProfilePinProtected(this)) {
      showProfileSecurityCenter();
      return;
    }

    StreamixProfileUnlockCoordinator.ensureSelectedProfileAccess(
        this,
        new StreamixProfileUnlockCoordinator.Callback() {
          @Override
          public void onGranted() {
            if (!isFinishing()) showProfileSecurityCenter();
          }

          @Override
          public void onCancelled() {
          }

          @Override
          public void onError(String message) {
            if (!isFinishing()) {
              Toast.makeText(
                      ProfileActivity.this,
                      message == null || message.trim().isEmpty()
                          ? "Unable to open profile security."
                          : message,
                      Toast.LENGTH_LONG)
                  .show();
            }
          }
        });
  }

  private void showProfileSecurityCenter() {
    if (isFinishing()) return;
    if (profileSecurityDialog != null && profileSecurityDialog.isShowing()) {
      profileSecurityDialog.dismiss();
    }

    final int profileId = StreamixSession.getSelectedProfileId(this);
    final String profileName =
        clean(StreamixSession.getSelectedProfileName(this)).isEmpty()
            ? "Profile"
            : clean(StreamixSession.getSelectedProfileName(this));
    final boolean protectedNow = StreamixSession.isSelectedProfilePinProtected(this);

    profileSecurityDialog = new Dialog(this);
    profileSecurityDialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
    profileSecurityDialog.setCancelable(true);
    profileSecurityDialog.setCanceledOnTouchOutside(!tvProfileMode);

    FrameLayout scene = new FrameLayout(this);
    scene.setPadding(tvDp(tvProfileMode ? 42 : 16), tvDp(20), tvDp(tvProfileMode ? 42 : 16), tvDp(20));

    LinearLayout card = new LinearLayout(this);
    card.setOrientation(LinearLayout.VERTICAL);
    card.setPadding(tvDp(tvProfileMode ? 28 : 22), tvDp(24), tvDp(tvProfileMode ? 28 : 22), tvDp(22));
    card.setBackground(createTvCardBackground("#F50D0F13", "#343A44", 22, 1));

    LinearLayout top = new LinearLayout(this);
    top.setOrientation(LinearLayout.HORIZONTAL);
    top.setGravity(Gravity.CENTER_VERTICAL);

    ImageView shield = new ImageView(this);
    shield.setImageResource(R.drawable.ic_parental_pin_shield);
    shield.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
    shield.setContentDescription("Profile security");
    top.addView(shield, new LinearLayout.LayoutParams(tvDp(42), tvDp(42)));

    LinearLayout titles = new LinearLayout(this);
    titles.setOrientation(LinearLayout.VERTICAL);
    LinearLayout.LayoutParams titlesLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
    titlesLp.leftMargin = tvDp(12);
    top.addView(titles, titlesLp);

    TextView title = securityText("Profile security", tvProfileMode ? 23f : 20f, Color.WHITE, true);
    titles.addView(title);
    TextView subtitle =
        securityText(
            profileName + "  •  " + (protectedNow ? "PIN protected" : "Not protected"),
            tvProfileMode ? 14f : 13f,
            protectedNow ? Color.parseColor("#D5EA32") : Color.parseColor("#9BA0A9"),
            false);
    titles.addView(subtitle);

    ImageView close = new ImageView(this);
    close.setImageResource(R.drawable.ic_parental_pin_close);
    close.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
    close.setPadding(tvDp(10), tvDp(10), tvDp(10), tvDp(10));
    close.setContentDescription("Close profile security");
    close.setClickable(true);
    close.setFocusable(true);
    top.addView(close, new LinearLayout.LayoutParams(tvDp(42), tvDp(42)));
    card.addView(top);

    TextView note =
        securityText(
            protectedNow
                ? "This profile requires authorization before protected Streamix content can be used."
                : "Add a 4 or 6 digit PIN to keep this profile private.",
            tvProfileMode ? 14f : 13f,
            Color.parseColor("#A2A7B0"),
            false);
    note.setLineSpacing(0f, 1.08f);
    LinearLayout.LayoutParams noteLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    noteLp.topMargin = tvDp(18);
    card.addView(note, noteLp);

    if (protectedNow) {
      View changePin = createSecurityActionRow("Change profile PIN", "Replace the current 4 or 6 digit PIN", false);
      View trusted = createSecurityActionRow("Trusted devices", "Review devices trusted for this profile", false);
      View remove = createSecurityActionRow("Remove profile PIN", "Turn off profile lock", true);
      card.addView(changePin, securityRowParams());
      card.addView(trusted, securityRowParams());
      card.addView(remove, securityRowParams());

      changePin.setOnClickListener(v -> showPinEditor(true));
      trusted.setOnClickListener(v -> showTrustedProfileDevices());
      remove.setOnClickListener(v -> confirmRemoveSelectedProfilePin());
    } else {
      View setPin = createSecurityActionRow("Set profile PIN", "Protect this profile with a 4 or 6 digit PIN", false);
      card.addView(setPin, securityRowParams());
      setPin.setOnClickListener(v -> showPinEditor(false));
    }

    scene.addView(
        card,
        new FrameLayout.LayoutParams(
            tvDp(tvProfileMode ? 620 : 390),
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER));
    profileSecurityDialog.setContentView(scene);
    configureSecurityDialogWindow(profileSecurityDialog, 0.78f);
    close.setOnClickListener(v -> profileSecurityDialog.dismiss());
    profileSecurityDialog.setOnDismissListener(d -> profileSecurityDialog = null);
    profileSecurityDialog.show();
    animateSecurityCard(card);
    if (tvProfileMode) close.requestFocus();
  }

  private void showPinEditor(final boolean changing) {
    if (profileSecurityDialog != null && profileSecurityDialog.isShowing()) {
      profileSecurityDialog.dismiss();
    }
    if (profilePinEditorDialog != null && profilePinEditorDialog.isShowing()) return;

    final int profileId = StreamixSession.getSelectedProfileId(this);
    final String profileName = clean(StreamixSession.getSelectedProfileName(this));
    profilePinEditorDialog = new Dialog(this);
    profilePinEditorDialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
    profilePinEditorDialog.setCancelable(true);
    profilePinEditorDialog.setCanceledOnTouchOutside(!tvProfileMode);

    FrameLayout scene = new FrameLayout(this);
    scene.setPadding(tvDp(tvProfileMode ? 42 : 16), tvDp(20), tvDp(tvProfileMode ? 42 : 16), tvDp(20));
    LinearLayout card = new LinearLayout(this);
    card.setOrientation(LinearLayout.VERTICAL);
    card.setPadding(tvDp(24), tvDp(24), tvDp(24), tvDp(22));
    card.setBackground(createTvCardBackground("#F50D0F13", "#343A44", 22, 1));

    LinearLayout heading = new LinearLayout(this);
    heading.setOrientation(LinearLayout.HORIZONTAL);
    heading.setGravity(Gravity.CENTER_VERTICAL);
    ImageView shield = new ImageView(this);
    shield.setImageResource(R.drawable.ic_parental_pin_shield);
    shield.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
    heading.addView(shield, new LinearLayout.LayoutParams(tvDp(38), tvDp(38)));
    TextView title = securityText(changing ? "Change profile PIN" : "Set profile PIN", tvProfileMode ? 22f : 20f, Color.WHITE, true);
    LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
    titleLp.leftMargin = tvDp(12);
    heading.addView(title, titleLp);
    ImageView close = new ImageView(this);
    close.setImageResource(R.drawable.ic_parental_pin_close);
    close.setPadding(tvDp(10), tvDp(10), tvDp(10), tvDp(10));
    close.setContentDescription("Close PIN editor");
    close.setClickable(true);
    close.setFocusable(true);
    heading.addView(close, new LinearLayout.LayoutParams(tvDp(42), tvDp(42)));
    card.addView(heading);

    TextView message = securityText(
        "Create a 4 or 6 digit PIN for " + (profileName.isEmpty() ? "this profile" : profileName) + ".",
        13.5f, Color.parseColor("#A2A7B0"), false);
    LinearLayout.LayoutParams msgLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    msgLp.topMargin = tvDp(14);
    card.addView(message, msgLp);

    final EditText pin = createPinSecurityField("New PIN");
    final EditText confirm = createPinSecurityField("Confirm PIN");
    LinearLayout.LayoutParams fieldLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, tvDp(tvProfileMode ? 54 : 50));
    fieldLp.topMargin = tvDp(14);
    card.addView(pin, fieldLp);
    LinearLayout.LayoutParams confirmLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, tvDp(tvProfileMode ? 54 : 50));
    confirmLp.topMargin = tvDp(10);
    card.addView(confirm, confirmLp);

    final TextView save = createSecurityButton(changing ? "Change PIN" : "Set PIN", true);
    LinearLayout.LayoutParams saveLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, tvDp(tvProfileMode ? 52 : 48));
    saveLp.topMargin = tvDp(16);
    card.addView(save, saveLp);

    scene.addView(card, new FrameLayout.LayoutParams(tvDp(tvProfileMode ? 540 : 390), FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
    profilePinEditorDialog.setContentView(scene);
    configureSecurityDialogWindow(profilePinEditorDialog, 0.80f);
    close.setOnClickListener(v -> profilePinEditorDialog.dismiss());
    save.setOnClickListener(
        v -> {
          String first = pin.getText() == null ? "" : pin.getText().toString().trim();
          String second = confirm.getText() == null ? "" : confirm.getText().toString().trim();
          if (!first.matches("^(?:\\d{4}|\\d{6})$")) {
            pin.setError("Use a 4 or 6 digit PIN");
            pin.requestFocus();
            return;
          }
          if (!first.equals(second)) {
            confirm.setError("PINs do not match");
            confirm.requestFocus();
            return;
          }
          save.setEnabled(false);
          save.setAlpha(0.55f);
          accountApi.setProfilePin(
              profileId,
              first,
              new StreamixAccountApiClient.Callback<JSONObject>() {
                @Override
                public void onSuccess(JSONObject result) {
                  if (isFinishing()) return;
                  clearSelectedProfileTrust(profileId);
                  updateSelectedProfilePinState(true, false);
                  if (profilePinEditorDialog != null && profilePinEditorDialog.isShowing()) profilePinEditorDialog.dismiss();
                  Toast.makeText(ProfileActivity.this, changing ? "Profile PIN changed" : "Profile PIN enabled", Toast.LENGTH_SHORT).show();
                  bindCurrentUser();
                  showProfileSecurityCenter();
                }

                @Override
                public void onError(String error) {
                  if (isFinishing()) return;
                  save.setEnabled(true);
                  save.setAlpha(1f);
                  pin.setError(friendlyProfileSecurityError(error));
                }
              });
        });
    profilePinEditorDialog.setOnDismissListener(d -> profilePinEditorDialog = null);
    profilePinEditorDialog.show();
    animateSecurityCard(card);
    pin.requestFocus();
  }

  private void confirmRemoveSelectedProfilePin() {
    final int profileId = StreamixSession.getSelectedProfileId(this);
    new AlertDialog.Builder(this)
        .setTitle("Remove profile PIN?")
        .setMessage("This profile will open without a PIN on every device until you protect it again.")
        .setNegativeButton("Cancel", null)
        .setPositiveButton(
            "Remove",
            new DialogInterface.OnClickListener() {
              @Override
              public void onClick(DialogInterface dialog, int which) {
                accountApi.removeProfilePin(
                    profileId,
                    new StreamixAccountApiClient.Callback<JSONObject>() {
                      @Override
                      public void onSuccess(JSONObject result) {
                        if (isFinishing()) return;
                        clearSelectedProfileTrust(profileId);
                        updateSelectedProfilePinState(false, false);
                        if (profileSecurityDialog != null && profileSecurityDialog.isShowing()) profileSecurityDialog.dismiss();
                        Toast.makeText(ProfileActivity.this, "Profile lock removed", Toast.LENGTH_SHORT).show();
                        bindCurrentUser();
                        showProfileSecurityCenter();
                      }

                      @Override
                      public void onError(String error) {
                        if (!isFinishing()) Toast.makeText(ProfileActivity.this, friendlyProfileSecurityError(error), Toast.LENGTH_LONG).show();
                      }
                    });
              }
            })
        .show();
  }

  private void showTrustedProfileDevices() {
    final int profileId = StreamixSession.getSelectedProfileId(this);
    if (profileId <= 0) return;
    if (profileTrustedDevicesDialog != null && profileTrustedDevicesDialog.isShowing()) return;

    final LinearLayout list = new LinearLayout(this);
    list.setOrientation(LinearLayout.VERTICAL);
    list.setPadding(tvDp(20), tvDp(18), tvDp(20), tvDp(18));
    TextView loading = securityText("Loading trusted devices…", 14f, Color.parseColor("#A2A7B0"), false);
    list.addView(loading);

    final ScrollView scroll = new ScrollView(this);
    scroll.setFillViewport(true);
    scroll.addView(list);

    profileTrustedDevicesDialog = new Dialog(this);
    profileTrustedDevicesDialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
    profileTrustedDevicesDialog.setContentView(scroll);
    profileTrustedDevicesDialog.setCancelable(true);
    profileTrustedDevicesDialog.setCanceledOnTouchOutside(!tvProfileMode);
    configureSecurityDialogWindow(profileTrustedDevicesDialog, 0.82f);
    profileTrustedDevicesDialog.setOnDismissListener(d -> profileTrustedDevicesDialog = null);
    profileTrustedDevicesDialog.show();

    accountApi.getProfileTrustedDevices(
        profileId,
        new StreamixAccountApiClient.Callback<JSONObject>() {
          @Override
          public void onSuccess(JSONObject result) {
            if (isFinishing() || profileTrustedDevicesDialog == null) return;
            renderTrustedDevices(list, profileId, result);
          }

          @Override
          public void onError(String error) {
            if (isFinishing() || profileTrustedDevicesDialog == null) return;
            list.removeAllViews();
            list.addView(securityText(friendlyProfileSecurityError(error), 14f, Color.parseColor("#FF9292"), false));
          }
        });
  }

  private void renderTrustedDevices(LinearLayout list, final int profileId, JSONObject root) {
    list.removeAllViews();
    LinearLayout heading = new LinearLayout(this);
    heading.setOrientation(LinearLayout.HORIZONTAL);
    heading.setGravity(Gravity.CENTER_VERTICAL);
    ImageView shield = new ImageView(this);
    shield.setImageResource(R.drawable.ic_parental_pin_shield);
    heading.addView(shield, new LinearLayout.LayoutParams(tvDp(36), tvDp(36)));
    TextView title = securityText("Trusted devices", tvProfileMode ? 22f : 19f, Color.WHITE, true);
    LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
    tlp.leftMargin = tvDp(10);
    heading.addView(title, tlp);
    ImageView close = new ImageView(this);
    close.setImageResource(R.drawable.ic_parental_pin_close);
    close.setPadding(tvDp(9), tvDp(9), tvDp(9), tvDp(9));
    close.setContentDescription("Close trusted devices");
    close.setOnClickListener(v -> { if (profileTrustedDevicesDialog != null) profileTrustedDevicesDialog.dismiss(); });
    heading.addView(close, new LinearLayout.LayoutParams(tvDp(40), tvDp(40)));
    list.addView(heading);

    JSONArray devices = extractTrustedDevicesArray(root);
    if (devices == null || devices.length() == 0) {
      TextView empty = securityText("No devices are currently trusted for this profile.", 14f, Color.parseColor("#A2A7B0"), false);
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
      lp.topMargin = tvDp(18);
      list.addView(empty, lp);
      return;
    }

    for (int i = 0; i < devices.length(); i++) {
      final JSONObject item = devices.optJSONObject(i);
      if (item == null) continue;
      final int trustedId = item.optInt("id", item.optInt("trusted_device_id", 0));
      String name = clean(item.optString("device_name", item.optString("name", "Trusted device")));
      if (name.isEmpty()) name = "Trusted device";
      String platform = clean(item.optString("platform", item.optString("device_type", "")));
      String expires = clean(item.optString("expires_at", item.optString("trust_expires_at", "")));
      String detail = platform;
      if (!expires.isEmpty()) detail += (detail.isEmpty() ? "" : "  •  ") + "Trust expires " + expires;
      if (detail.isEmpty()) detail = "Authorized for this profile";

      LinearLayout row = new LinearLayout(this);
      row.setOrientation(LinearLayout.HORIZONTAL);
      row.setGravity(Gravity.CENTER_VERTICAL);
      row.setPadding(tvDp(14), tvDp(12), tvDp(10), tvDp(12));
      row.setBackground(createTvCardBackground("#FF171A20", "#303640", 14, 1));
      LinearLayout copy = new LinearLayout(this);
      copy.setOrientation(LinearLayout.VERTICAL);
      copy.addView(securityText(name, 15f, Color.WHITE, true));
      copy.addView(securityText(detail, 12.5f, Color.parseColor("#979CA5"), false));
      row.addView(copy, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
      TextView revoke = createSecurityButton("Revoke", false);
      row.addView(revoke, new LinearLayout.LayoutParams(tvDp(96), tvDp(42)));
      LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
      rowLp.topMargin = tvDp(10);
      list.addView(row, rowLp);

      revoke.setOnClickListener(
          v -> {
            if (trustedId <= 0) {
              Toast.makeText(ProfileActivity.this, "This trusted-device record cannot be revoked from this app version.", Toast.LENGTH_LONG).show();
              return;
            }
            revoke.setEnabled(false);
            revoke.setAlpha(0.5f);
            accountApi.revokeProfileTrustedDevice(
                profileId,
                trustedId,
                new StreamixAccountApiClient.Callback<JSONObject>() {
                  @Override
                  public void onSuccess(JSONObject result) {
                    clearSelectedProfileTrust(profileId);
                    if (profileTrustedDevicesDialog != null && profileTrustedDevicesDialog.isShowing()) profileTrustedDevicesDialog.dismiss();
                    Toast.makeText(ProfileActivity.this, "Trusted device revoked", Toast.LENGTH_SHORT).show();
                    showTrustedProfileDevices();
                  }

                  @Override
                  public void onError(String error) {
                    revoke.setEnabled(true);
                    revoke.setAlpha(1f);
                    Toast.makeText(ProfileActivity.this, friendlyProfileSecurityError(error), Toast.LENGTH_LONG).show();
                  }
                });
          });
    }
  }

  private JSONArray extractTrustedDevicesArray(JSONObject root) {
    if (root == null) return null;
    String[] keys = new String[] {"trusted_devices", "devices", "results", "items"};
    for (String key : keys) {
      JSONArray array = root.optJSONArray(key);
      if (array != null) return array;
    }
    Object data = root.opt("data");
    if (data instanceof JSONArray) return (JSONArray) data;
    if (data instanceof JSONObject) {
      JSONObject object = (JSONObject) data;
      for (String key : keys) {
        JSONArray array = object.optJSONArray(key);
        if (array != null) return array;
      }
    }
    return null;
  }

  private void clearSelectedProfileTrust(int profileId) {
    StreamixProfileCredentialStore.removeCredential(
        this, StreamixSession.getUserId(this), profileId);
    StreamixProfileAccess.clear();
  }

  private void updateSelectedProfilePinState(boolean protectedNow, boolean trustedNow) {
    int profileId = StreamixSession.getSelectedProfileId(this);
    if (profileId <= 0) return;
    StreamixSession.saveSelectedProfile(
        this,
        profileId,
        StreamixSession.getSelectedProfileName(this),
        StreamixSession.getSelectedProfileAvatar(this),
        StreamixSession.isSelectedProfileKids(this),
        StreamixSession.getSelectedProfileMaturityRating(this),
        protectedNow,
        trustedNow);
  }

  private EditText createPinSecurityField(String hint) {
    EditText field = new EditText(this);
    field.setHint(hint);
    field.setSingleLine(true);
    field.setTextColor(Color.WHITE);
    field.setHintTextColor(Color.parseColor("#737984"));
    field.setTextSize(tvProfileMode ? 17f : 16f);
    field.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
    field.setFilters(new android.text.InputFilter[] {new android.text.InputFilter.LengthFilter(6)});
    field.setPadding(tvDp(16), 0, tvDp(16), 0);
    field.setBackground(createTvCardBackground("#FF171A20", "#3A414D", 12, 1));
    return field;
  }

  private View createSecurityActionRow(String title, String subtitle, boolean destructive) {
    LinearLayout row = new LinearLayout(this);
    row.setOrientation(LinearLayout.HORIZONTAL);
    row.setGravity(Gravity.CENTER_VERTICAL);
    row.setPadding(tvDp(14), tvDp(12), tvDp(12), tvDp(12));
    row.setClickable(true);
    row.setFocusable(true);
    row.setBackground(createTvCardBackground("#FF171A20", destructive ? "#613238" : "#343A44", 14, 1));

    ImageView icon = new ImageView(this);
    icon.setImageResource(R.drawable.ic_parental_pin_shield);
    icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
    icon.setColorFilter(destructive ? Color.parseColor("#FF8585") : Color.parseColor("#D5EA32"));
    icon.setContentDescription(null);
    row.addView(icon, new LinearLayout.LayoutParams(tvDp(28), tvDp(28)));

    LinearLayout copy = new LinearLayout(this);
    copy.setOrientation(LinearLayout.VERTICAL);
    LinearLayout.LayoutParams copyLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
    copyLp.leftMargin = tvDp(12);
    row.addView(copy, copyLp);
    copy.addView(securityText(title, 15.5f, destructive ? Color.parseColor("#FF9292") : Color.WHITE, true));
    copy.addView(securityText(subtitle, 12.5f, Color.parseColor("#8E949E"), false));
    return row;
  }

  private LinearLayout.LayoutParams securityRowParams() {
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    lp.topMargin = tvDp(10);
    return lp;
  }

  private TextView createSecurityButton(String text, boolean primary) {
    TextView button = new TextView(this);
    button.setText(text);
    button.setGravity(Gravity.CENTER);
    button.setTextSize(tvProfileMode ? 15f : 14f);
    button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
    button.setTextColor(primary ? Color.BLACK : Color.WHITE);
    button.setClickable(true);
    button.setFocusable(true);
    button.setBackground(createTvCardBackground(primary ? "#FFD5EA32" : "#FF242831", primary ? "#70FFFFFF" : "#414854", 12, 1));
    return button;
  }

  private TextView securityText(String text, float size, int color, boolean bold) {
    TextView view = new TextView(this);
    view.setText(text);
    view.setTextSize(size);
    view.setTextColor(color);
    if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
    return view;
  }

  private void configureSecurityDialogWindow(Dialog dialog, float dim) {
    Window window = dialog.getWindow();
    if (window == null) return;
    window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
    window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
    WindowManager.LayoutParams params = window.getAttributes();
    params.dimAmount = dim;
    window.setAttributes(params);
    window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
  }

  private void animateSecurityCard(View card) {
    card.setAlpha(0f);
    card.setScaleX(0.95f);
    card.setScaleY(0.95f);
    card.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220L).start();
  }

  private String friendlyProfileSecurityError(String raw) {
    String value = raw == null ? "" : raw.trim();
    String upper = value.toUpperCase(java.util.Locale.US);
    if (upper.startsWith("PROFILE_PIN_INVALID")) return "Incorrect Streamix PIN.";
    if (upper.startsWith("PROFILE_PIN_FORMAT_INVALID")) return "Use a 4 or 6 digit PIN.";
    if (upper.startsWith("PROFILE_PIN_RATE_LIMITED")) return "Too many attempts. Wait a moment and try again.";
    if (upper.startsWith("PROFILE_LOCKED")) return "Unlock this profile to continue.";
    int colon = value.indexOf(':');
    if (colon >= 0 && colon + 1 < value.length()) value = value.substring(colon + 1).trim();
    return value.isEmpty() ? "Unable to update profile security." : value;
  }

  // ============================================================
  // CONNECTED DEVICES MANAGER
  // ============================================================

  private void showConnectedDevicesDialog() {
    if (!StreamixSession.isLoggedIn(this)) {
      startActivity(new Intent(this, LoginActivity.class));
      return;
    }

    if (accountApi == null) {
      accountApi = new StreamixAccountApiClient(this);
    }

    if (devicesDialog != null && devicesDialog.isShowing()) {
      devicesDialog.dismiss();
    }

    final LinearLayout shell = new LinearLayout(this);

    shell.setOrientation(LinearLayout.VERTICAL);

    shell.setPadding(tvDp(24), tvDp(22), tvDp(24), tvDp(20));

    shell.setBackground(createTvCardBackground("#FA0B0B0D", "#30FFFFFF", 26, 1));

    LinearLayout titleRow = new LinearLayout(this);

    titleRow.setOrientation(LinearLayout.HORIZONTAL);

    titleRow.setGravity(Gravity.CENTER_VERTICAL);

    shell.addView(
        titleRow,
        new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

    TextView title = new TextView(this);

    title.setText("Connected devices");

    title.setTextColor(Color.WHITE);

    title.setTextSize(21f);

    title.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);

    titleRow.addView(
        title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

    android.widget.ImageButton close = new android.widget.ImageButton(this);
    close.setImageResource(R.drawable.sx_space_close);
    close.setPadding(tvDp(13), tvDp(13), tvDp(13), tvDp(13));
    close.setContentDescription("Close connected devices");

    close.setClickable(true);

    close.setFocusable(true);

    close.setBackgroundResource(R.drawable.sx_space_quiet);

    titleRow.addView(close, new LinearLayout.LayoutParams(tvDp(48), tvDp(48)));

    TextView subtitle = new TextView(this);

    subtitle.setText("Manage TVs and other devices currently signed in to your Streamix account.");

    subtitle.setTextColor(Color.parseColor("#9B9BA2"));

    subtitle.setTextSize(12.5f);

    subtitle.setLineSpacing(0f, 1.12f);

    LinearLayout.LayoutParams subtitleParams =
        new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);

    subtitleParams.topMargin = tvDp(6);

    shell.addView(subtitle, subtitleParams);

    View divider = new View(this);

    divider.setBackgroundColor(Color.parseColor("#18FFFFFF"));

    LinearLayout.LayoutParams dividerParams =
        new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, tvDp(1));

    dividerParams.topMargin = tvDp(18);

    shell.addView(divider, dividerParams);

    final TextView state = new TextView(this);

    state.setText("Loading your devices…");

    state.setTextColor(Color.parseColor("#A7A7AD"));

    state.setTextSize(13f);

    state.setGravity(Gravity.CENTER);

    state.setPadding(0, tvDp(28), 0, tvDp(28));

    shell.addView(
        state,
        new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

    android.widget.ScrollView scrollView = new android.widget.ScrollView(this);

    scrollView.setFillViewport(false);

    scrollView.setVerticalScrollBarEnabled(false);

    final LinearLayout deviceList = new LinearLayout(this);

    deviceList.setOrientation(LinearLayout.VERTICAL);

    shell.addView(
        deviceList,
        new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    scrollView.addView(shell);
    StreamixSpaceUi.applyTypeface(shell);
    devicesDialog =
        new AlertDialog.Builder(this, R.style.SxSpaceDialog).setView(scrollView).create();

    final AlertDialog dialog = devicesDialog;

    close.setOnClickListener(
        new View.OnClickListener() {
          @Override
          public void onClick(View view) {
            dialog.dismiss();
          }
        });

    dialog.setOnDismissListener(
        new DialogInterface.OnDismissListener() {
          @Override
          public void onDismiss(DialogInterface dialogInterface) {
            if (devicesDialog == dialog) {
              devicesDialog = null;
            }
          }
        });

    dialog.show();

    Window dialogWindow = dialog.getWindow();

    if (dialogWindow != null) {
      dialogWindow.setBackgroundDrawable(
          new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));

      dialogWindow.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);

      WindowManager.LayoutParams attributes = dialogWindow.getAttributes();

      attributes.dimAmount = 0.76f;

      attributes.width =
          Math.min(
              getResources().getDisplayMetrics().widthPixels - tvDp(32),
              tvDp(tvProfileMode ? 620 : 520));
      attributes.height =
          Math.min(getResources().getDisplayMetrics().heightPixels - tvDp(64), tvDp(560));

      dialogWindow.setAttributes(attributes);
    }

    loadConnectedDevices(deviceList, state);
  }

  private void loadConnectedDevices(final LinearLayout deviceList, final TextView state) {
    if (accountApi == null || deviceList == null || state == null) {
      return;
    }

    deviceList.removeAllViews();

    state.setVisibility(View.VISIBLE);

    state.setText("Loading your devices…");

    accountApi.getDevices(
        new StreamixAccountApiClient.Callback<JSONObject>() {
          @Override
          public void onSuccess(JSONObject result) {
            if (isFinishing() || deviceList.getWindowToken() == null) {
              return;
            }

            JSONArray devices = result != null ? result.optJSONArray("devices") : null;

            if (devices == null && result != null) {
              JSONObject data = result.optJSONObject("data");

              if (data != null) {
                devices = data.optJSONArray("devices");
              }
            }

            deviceList.removeAllViews();

            if (devices == null || devices.length() == 0) {
              state.setVisibility(View.VISIBLE);

              state.setText("No other connected devices.");

              return;
            }

            state.setVisibility(View.GONE);

            String currentUid = currentDeviceUidForManager();

            for (int i = 0; i < devices.length(); i++) {
              JSONObject device = devices.optJSONObject(i);

              if (device == null) {
                continue;
              }

              addConnectedDeviceRow(deviceList, state, device, currentUid);
            }

            if (deviceList.getChildCount() == 0) {
              state.setVisibility(View.VISIBLE);

              state.setText("No connected devices.");
            }
          }

          @Override
          public void onError(String error) {
            if (isFinishing() || deviceList.getWindowToken() == null) {
              return;
            }

            deviceList.removeAllViews();

            state.setVisibility(View.VISIBLE);

            state.setText(
                error != null && !error.trim().isEmpty()
                    ? error.trim()
                    : "Unable to load connected devices.");
          }
        });
  }

  private void addConnectedDeviceRow(
      final LinearLayout deviceList,
      final TextView state,
      final JSONObject device,
      final String currentUid) {
    final int deviceId = device.optInt("id", 0);

    if (deviceId <= 0) {
      return;
    }

    final String deviceUid = clean(device.optString("device_id", ""));

    final String deviceName = clean(device.optString("device_name", "Streamix device"));

    String deviceType = clean(device.optString("device_type", "device"));

    String platform = clean(device.optString("platform", ""));

    String lastActive =
        clean(device.optString("last_token_used_at", device.optString("last_seen_at", "")));

    final boolean current =
        !currentUid.isEmpty() && !deviceUid.isEmpty() && currentUid.equals(deviceUid);

    LinearLayout row = new LinearLayout(this);

    final boolean compactRow =
        !tvProfileMode
            && getResources().getDisplayMetrics().widthPixels
                    / getResources().getDisplayMetrics().density
                < 600;
    row.setOrientation(compactRow ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);

    row.setGravity(Gravity.CENTER_VERTICAL);

    row.setPadding(tvDp(14), tvDp(13), tvDp(12), tvDp(13));

    row.setBackground(
        createTvCardBackground("#8A121215", current ? "#50D5EA32" : "#20FFFFFF", 18, 1));

    LinearLayout.LayoutParams rowParams =
        new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);

    rowParams.topMargin = tvDp(10);

    deviceList.addView(row, rowParams);

    TextView deviceBadge = new TextView(this);

    deviceBadge.setText("tv".equalsIgnoreCase(deviceType) ? "TV" : "APP");

    deviceBadge.setTextSize(10f);

    deviceBadge.setTextColor(current ? Color.parseColor("#D5EA32") : Color.WHITE);

    deviceBadge.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);

    deviceBadge.setGravity(Gravity.CENTER);

    deviceBadge.setBackground(
        createTvCardBackground(
            current ? "#301B2109" : "#22FFFFFF", current ? "#60D5EA32" : "#28FFFFFF", 14, 1));

    LinearLayout deviceHeader = row;
    if (compactRow) {
      deviceHeader = new LinearLayout(this);
      deviceHeader.setOrientation(LinearLayout.HORIZONTAL);
      deviceHeader.setGravity(Gravity.CENTER_VERTICAL);
      row.addView(
          deviceHeader,
          new LinearLayout.LayoutParams(
              LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    }
    deviceHeader.addView(deviceBadge, new LinearLayout.LayoutParams(tvDp(48), tvDp(48)));

    LinearLayout info = new LinearLayout(this);

    info.setOrientation(LinearLayout.VERTICAL);

    LinearLayout.LayoutParams infoParams =
        new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);

    infoParams.leftMargin = tvDp(13);

    deviceHeader.addView(info, infoParams);

    TextView name = new TextView(this);

    name.setText(deviceName.isEmpty() ? "Streamix device" : deviceName);

    name.setTextColor(Color.WHITE);

    name.setTextSize(14.5f);

    name.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);

    name.setMaxLines(2);

    name.setEllipsize(android.text.TextUtils.TruncateAt.END);

    info.addView(name);

    StringBuilder metaText = new StringBuilder();

    if (!platform.isEmpty()) {
      metaText.append(friendlyDevicePlatform(platform, deviceType));
    } else {
      metaText.append("tv".equalsIgnoreCase(deviceType) ? "Android TV" : "Android device");
    }

    if (current) {
      metaText.append("  •  This device");
    } else if (!lastActive.isEmpty()) {
      metaText.append("  •  Last active ");

      metaText.append(compactDeviceDate(lastActive));
    }

    TextView meta = new TextView(this);

    meta.setText(metaText.toString());

    meta.setTextColor(current ? Color.parseColor("#BFD174") : Color.parseColor("#8F8F96"));

    meta.setTextSize(11f);

    LinearLayout.LayoutParams metaParams =
        new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);

    metaParams.topMargin = tvDp(4);

    info.addView(meta, metaParams);

    TextView action = new TextView(this);

    action.setText(current ? "CURRENT" : "REMOVE");

    action.setTextSize(10.5f);

    action.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);

    action.setLetterSpacing(0.07f);

    action.setGravity(Gravity.CENTER);

    action.setPadding(tvDp(13), 0, tvDp(13), 0);

    action.setTextColor(current ? Color.parseColor("#D5EA32") : Color.parseColor("#FF8A8A"));

    action.setBackgroundResource(R.drawable.sx_space_quiet);
    action.setContentDescription(current ? "This device" : "Remove " + deviceName);

    action.setEnabled(!current);

    action.setClickable(!current);

    action.setFocusable(!current);

    action.setMinHeight(tvDp(48));
    LinearLayout.LayoutParams actionParams =
        new LinearLayout.LayoutParams(
            compactRow
                ? LinearLayout.LayoutParams.MATCH_PARENT
                : LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT);
    actionParams.topMargin = compactRow ? tvDp(12) : 0;
    row.addView(action, actionParams);
    StreamixSpaceUi.applyTypeface(row);

    if (!current) {
      action.setOnClickListener(
          new View.OnClickListener() {
            @Override
            public void onClick(View view) {
              confirmRemoveConnectedDevice(deviceId, deviceName, deviceList, state);
            }
          });
    }
  }

  private void confirmRemoveConnectedDevice(
      final int deviceId,
      final String deviceName,
      final LinearLayout deviceList,
      final TextView state) {
    String safeName =
        deviceName != null && !deviceName.trim().isEmpty() ? deviceName.trim() : "this device";

    new AlertDialog.Builder(this, R.style.SxSpaceDialog)
        .setTitle("Remove " + safeName + "?")
        .setMessage(
            "This device will be signed out of Streamix. To use it again, it must sign in or pair"
                + " again.")
        .setNegativeButton("Cancel", null)
        .setPositiveButton(
            "Remove",
            new DialogInterface.OnClickListener() {
              @Override
              public void onClick(DialogInterface dialog, int which) {
                removeConnectedDevice(deviceId, deviceList, state);
              }
            })
        .show();
  }

  private void removeConnectedDevice(
      int deviceId, final LinearLayout deviceList, final TextView state) {
    if (accountApi == null || deviceId <= 0) {
      return;
    }

    state.setVisibility(View.VISIBLE);

    state.setText("Removing device…");

    accountApi.removeDevice(
        deviceId,
        new StreamixAccountApiClient.Callback<JSONObject>() {
          @Override
          public void onSuccess(JSONObject result) {
            Toast.makeText(ProfileActivity.this, "Device removed", Toast.LENGTH_SHORT).show();

            loadConnectedDevices(deviceList, state);
          }

          @Override
          public void onError(String error) {
            state.setVisibility(View.GONE);

            Toast.makeText(
                    ProfileActivity.this,
                    error != null && !error.trim().isEmpty()
                        ? error.trim()
                        : "Unable to remove device.",
                    Toast.LENGTH_LONG)
                .show();
          }
        });
  }

  private String currentDeviceUidForManager() {
    String value;

    if (isTvDevice()) {
      value = StreamixSession.getOrCreateInstallationDeviceId(this);
    } else {
      value = StreamixSession.getOrCreateDeviceId(this);
    }

    return value != null ? value.trim() : "";
  }

  private String friendlyDevicePlatform(String platform, String deviceType) {
    String normalized = platform != null ? platform.trim().toLowerCase(java.util.Locale.US) : "";

    if ("android_tv".equals(normalized) || "tv".equalsIgnoreCase(deviceType)) {
      return "Android TV";
    }

    if ("android".equals(normalized)) {
      return "Android";
    }

    if (normalized.isEmpty()) {
      return "Streamix device";
    }

    return platform;
  }

  private String compactDeviceDate(String value) {
    if (value == null || value.trim().isEmpty()) {
      return "recently";
    }

    String cleaned = value.trim();

    int space = cleaned.indexOf(' ');

    if (space > 0) {
      return cleaned.substring(0, space);
    }

    int timeSeparator = cleaned.indexOf('T');

    if (timeSeparator > 0) {
      return cleaned.substring(0, timeSeparator);
    }

    return cleaned;
  }

  private GradientDrawable createTvCardBackground(
      String fill, String stroke, int radiusDp, int strokeDp) {
    return createTvCardBackground(
        Color.parseColor(fill), Color.parseColor(stroke), radiusDp, strokeDp);
  }

  private GradientDrawable createTvCardBackground(
      int fill, int stroke, int radiusDp, int strokeDp) {
    GradientDrawable drawable = new GradientDrawable();

    drawable.setShape(GradientDrawable.RECTANGLE);

    drawable.setCornerRadius(tvDp(radiusDp));

    drawable.setColor(fill);

    drawable.setStroke(tvDp(strokeDp), stroke);

    return drawable;
  }

  private int tvDp(int value) {
    return Math.round(value * getResources().getDisplayMetrics().density);
  }

  private void enterTvProfileImmersiveMode() {
    getWindow()
        .getDecorView()
        .setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
  }

  private void copyUserId() {
    int userId = StreamixSession.getUserId(this);

    if (userId <= 0) {
      return;
    }

    ClipboardManager manager = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);

    if (manager != null) {
      manager.setPrimaryClip(ClipData.newPlainText("Streamix user ID", String.valueOf(userId)));

      Toast.makeText(this, "User ID copied", Toast.LENGTH_SHORT).show();
    }
  }

  private void confirmLogout() {
    new AlertDialog.Builder(this, R.style.SxSpaceDialog)
        .setTitle("Sign out?")
        .setMessage("This device will be signed out of your Streamix account.")
        .setNegativeButton("Cancel", null)
        .setPositiveButton(
            "Sign out",
            new DialogInterface.OnClickListener() {
              @Override
              public void onClick(DialogInterface dialog, int which) {
                performLogout();
              }
            })
        .show();
  }

  private void performLogout() {
    /*
     * Streamix and Google maintain separate sessions.
     *
     * The old flow cleared only Streamix, so GoogleSignInClient still
     * remembered the last Google account. The next Google login could
     * therefore return straight to that same account.
     *
     * Always finish the logout through finishLocalAndGoogleLogout().
     */
    if (accountApi == null) {
      finishLocalAndGoogleLogout();
      return;
    }

    accountApi.logout(
        new StreamixAccountApiClient.Callback<Boolean>() {
          @Override
          public void onSuccess(Boolean result) {
            finishLocalAndGoogleLogout();
          }

          @Override
          public void onError(String error) {
            /*
             * Backend logout can fail while offline.
             * The user explicitly chose Sign out, so local Streamix and
             * Google sign-in state must still be cleared.
             */
            finishLocalAndGoogleLogout();
          }
        });
  }

  private void finishLocalAndGoogleLogout() {
    /*
     * Clear Streamix first so no account/profile state can survive while
     * we wait for Google Play services to finish its own sign-out.
     */
    StreamixSession.clear(this);

    signOutGoogleThenOpenLogin();
  }

  private void signOutGoogleThenOpenLogin() {
    try {
      /*
       * IMPORTANT:
       * Use the SAME GoogleSignInOptions used by LoginActivity.
       * We use signOut(), not revokeAccess(), because normal Streamix
       * logout should forget the selected Google account without
       * revoking the user's Google authorization grant.
       */
      GoogleSignInOptions options =
          new GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
              .requestEmail()
              .requestProfile()
              .requestIdToken(ApiConfig.GOOGLE_WEB_CLIENT_ID)
              .build();

      GoogleSignInClient googleClient = GoogleSignIn.getClient(this, options);

      googleClient
          .signOut()
          .addOnCompleteListener(
              this,
              new OnCompleteListener<Void>() {
                @Override
                public void onComplete(Task<Void> task) {
                  /*
                   * Success or failure, never trap the user on ProfileActivity.
                   * On the normal path Google has now forgotten the previously
                   * selected account and the next Google sign-in can show the
                   * account chooser again.
                   */
                  openLoginAfterLogout();
                }
              });

    } catch (Throwable ignored) {
      /*
       * Some Android TV/vendor builds may not expose a working Google
       * sign-in service. Streamix logout must still complete normally.
       */
      openLoginAfterLogout();
    }
  }

  private void openLoginAfterLogout() {
    Intent intent = new Intent(this, LoginActivity.class);

    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);

    startActivity(intent);

    finish();
  }

  private boolean isTvDevice() {
    int type = getResources().getConfiguration().uiMode & Configuration.UI_MODE_TYPE_MASK;

    return type == Configuration.UI_MODE_TYPE_TELEVISION;
  }

  private String clean(String value) {
    if (value == null) {
      return "";
    }

    String cleaned = value.trim();

    return "null".equalsIgnoreCase(cleaned) ? "" : cleaned;
  }

  // ============================================================
  // PROFILE SWITCHING / MANAGEMENT
  // ============================================================
  private void openProfileChooser() {
    Intent intent = new Intent(this, ChooseProfileActivity.class);

    /*
     * IMPORTANT: do not use result-only mode here.
     *
     * A successful profile selection now belongs to ChooseProfileActivity.
     * It saves/unlocks the selected profile and opens a fresh MainActivity
     * directly with the profile-portal handoff. This removes the old
     * Choose -> Profile -> Main round trip that made the avatar transition
     * stutter and briefly expose ProfileActivity again.
     *
     * If the viewer presses Back without selecting anything, normal Android
     * navigation simply reveals this ProfileActivity again.
     */
    startActivity(intent);
    overridePendingTransition(0, 0);
  }

  // ============================================================
  // PREMIUM CHECKOUT
  // ============================================================
  private void openPremiumCheckout() {
    /*
     * PaymentActivity owns plan/provider discovery now. Do not block the
     * Profile screen on a network request: navigation should be immediate,
     * then the payment screen renders a skeleton/shimmer while refreshing
     * server-authoritative plans and purchase_options.
     */
    /*
     * PremiumActivity shows the plans, what Premium includes and the daily
     * free-download tasks, then hands off to PaymentActivity for checkout and
     * forwards its result back here (same request code).
     */
    Intent intent = new Intent(this, PremiumActivity.class);
    startActivityForResult(intent, REQUEST_PREMIUM_PAYMENT);
  }

  @Override
  protected void onActivityResult(int requestCode, int resultCode, Intent data) {
    super.onActivityResult(requestCode, resultCode, data);

    if (
        requestCode == REQUEST_PREMIUM_PAYMENT
        && resultCode == Activity.RESULT_OK
        && data != null
        && data.getBooleanExtra(PaymentActivity.EXTRA_PAYMENT_SUCCESS, false)
    ) {
      refreshAccountAfterPremiumPayment();
    }
  }

  private void refreshAccountAfterPremiumPayment() {
    if (accountApi == null) accountApi = new StreamixAccountApiClient(this);
    accountApi.me(
        new StreamixAccountApiClient.Callback<JSONObject>() {
          @Override
          public void onSuccess(JSONObject result) {
            if (binding != null) bindCurrentUser();
          }

          @Override
          public void onError(String error) {
            if (binding != null) bindCurrentUser();
          }
        });
  }

  private void setupSystemBars() {
    Window window = getWindow();

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
      window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);

      window.setStatusBarColor(Color.TRANSPARENT);

      window.setNavigationBarColor(Color.BLACK);
    }

    WindowCompat.setDecorFitsSystemWindows(window, false);
  }

  @Override
  protected void onResume() {
    super.onResume();

    /*
     * Show cached account state immediately, then refresh /auth/me.
     * This preserves the Premium cancellation fix while adding the
     * Google-account chooser logout fix.
     */
    if (binding != null) {
      bindCurrentUser();
    }

    refreshLiveAccountState();
  }

  private void refreshLiveAccountState() {
    if (!StreamixSession.isLoggedIn(this)) {
      return;
    }

    StreamixEntitlementManager.refresh(
        this,
        true,
        new StreamixEntitlementManager.Callback() {
          @Override
          public void onResult(boolean premium, boolean verified, String message) {
            if (isFinishing()) {
              return;
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1 && isDestroyed()) {
              return;
            }

            if (binding != null) {
              bindCurrentUser();
            }
          }
        });
  }

  @Override
  protected void onDestroy() {
    if (profileSecurityDialog != null && profileSecurityDialog.isShowing()) profileSecurityDialog.dismiss();
    profileSecurityDialog = null;
    if (profilePinEditorDialog != null && profilePinEditorDialog.isShowing()) profilePinEditorDialog.dismiss();
    profilePinEditorDialog = null;
    if (profileTrustedDevicesDialog != null && profileTrustedDevicesDialog.isShowing()) profileTrustedDevicesDialog.dismiss();
    profileTrustedDevicesDialog = null;

    if (devicesDialog != null && devicesDialog.isShowing()) {
      devicesDialog.dismiss();
      devicesDialog = null;
    }

    if (accountApi != null) {
      accountApi.shutdown();
      accountApi = null;
    }

    binding = null;

    super.onDestroy();
  }
}
