package org.mayweb.streamix;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Locale;

/**
 * Full-screen profile settings for the currently selected Streamix profile.
 *
 * Design goals:
 * - profile settings stay separate from account settings
 * - PIN confirmation reuses StreamixProfileUnlockCoordinator's keypad UI
 * - set/change PIN uses an in-page numeric keypad, not generic EditText dialogs
 * - trusted devices are a full sub-page rather than a floating dialog
 */
public class ProfileSettingsActivity extends AppCompatActivity {

    private static final int BG = Color.rgb(7, 7, 10);
    private static final int CARD = Color.rgb(17, 17, 22);
    private static final int PANEL = Color.rgb(23, 23, 29);
    private static final int BORDER = Color.rgb(34, 34, 42);
    private static final int TEXT = Color.rgb(244, 244, 246);
    private static final int MUTED = Color.rgb(139, 139, 148);
    private static final int VALUE = Color.rgb(197, 197, 204);
    private static final int ACCENT = Color.rgb(213, 234, 50);
    private static final int ERROR = Color.rgb(238, 95, 95);

    private StreamixAccountApiClient accountApi;
    private FrameLayout pageHost;
    private boolean tv;
    private boolean busy;

    private final ArrayList<View> pinDots = new ArrayList<>();
    private final StringBuilder pinBuffer = new StringBuilder();
    private String firstNewPin = "";
    private TextView pinTitle;
    private TextView pinSubtitle;
    private TextView pinStatus;
    private TextView pinContinue;
    private GridLayout pinKeypad;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (!StreamixSession.isLoggedIn(this)) {
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }

        tv = isTvDevice();
        accountApi = new StreamixAccountApiClient(this);

        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);

        pageHost = new FrameLayout(this);
        pageHost.setBackgroundColor(BG);
        pageHost.setFitsSystemWindows(true);
        setContentView(pageHost);

        renderMainPage();
    }

    @Override
    protected void onDestroy() {
        if (accountApi != null) accountApi.shutdown();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        Object tag = pageHost == null ? null : pageHost.getTag();
        if (tag != null && !"main".equals(String.valueOf(tag))) {
            renderMainPage();
            return;
        }
        super.onBackPressed();
    }

    private void renderMainPage() {
        pageHost.removeAllViews();
        pageHost.setTag("main");

        LinearLayout root = pageRoot();
        root.addView(buildHeader("Profile settings", true), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(tv ? 76 : 66)));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int horizontal = dp(tv ? 42 : 18);
        content.setPadding(horizontal, dp(tv ? 18 : 10), horizontal, dp(42));

        content.addView(buildProfileHero());

        content.addView(sectionLabel("PROFILE SECURITY"), sectionLabelParams());
        LinearLayout security = card();
        final boolean protectedNow = StreamixSession.isSelectedProfilePinProtected(this);

        if (protectedNow) {
            security.addView(infoRow(
                    R.drawable.ic_profile_lock,
                    "Profile lock",
                    "A Streamix PIN protects this profile",
                    "On",
                    false));

            security.addView(divider());
            View change = actionRow(
                    R.drawable.ic_profile_change_pin,
                    "Change PIN",
                    "Verify the current PIN, then choose a new one",
                    false);
            security.addView(change);
            change.setOnClickListener(v -> verifyCurrentPinThen(new Runnable() {
                @Override public void run() { renderNewPinPage(true); }
            }));

            security.addView(divider());
            View trusted = actionRow(
                    R.drawable.ic_profile_trusted_devices,
                    "Trusted devices",
                    "Review or revoke devices trusted for this profile",
                    false);
            security.addView(trusted);
            trusted.setOnClickListener(v -> renderTrustedDevicesPage());
        } else {
            View setPin = actionRow(
                    R.drawable.ic_profile_lock,
                    "Set profile PIN",
                    "Protect this profile with a 4 or 6 digit PIN",
                    false);
            security.addView(setPin);
            setPin.setOnClickListener(v -> renderNewPinPage(false));
        }
        addCard(content, security);

        content.addView(sectionLabel("PROFILE"), sectionLabelParams());
        LinearLayout profileCard = card();
        View manageProfiles = actionRow(
                R.drawable.ic_profile_manage,
                "Manage profiles",
                "Edit profile name, avatar, Kids mode and maturity",
                false);
        profileCard.addView(manageProfiles);
        manageProfiles.setOnClickListener(v -> {
            Intent intent = new Intent(ProfileSettingsActivity.this, ChooseProfileActivity.class);
            intent.putExtra(ChooseProfileActivity.EXTRA_RETURN_RESULT_ONLY, true);
            startActivity(intent);
        });
        addCard(content, profileCard);

        if (protectedNow) {
            content.addView(sectionLabel("DANGER ZONE"), sectionLabelParams());
            LinearLayout danger = card();
            View remove = actionRow(
                    R.drawable.ic_profile_remove_lock,
                    "Remove profile PIN",
                    "The profile will open without a PIN on every device",
                    true);
            danger.addView(remove);
            remove.setOnClickListener(v -> verifyCurrentPinThen(new Runnable() {
                @Override public void run() { showRemovePinConfirmation(); }
            }));
            addCard(content, danger);
        }

        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        pageHost.addView(root);
    }

    private View buildProfileHero() {
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.HORIZONTAL);
        hero.setGravity(Gravity.CENTER_VERTICAL);
        hero.setPadding(dp(tv ? 22 : 18), dp(tv ? 20 : 17), dp(tv ? 22 : 18), dp(tv ? 20 : 17));
        hero.setBackground(rounded(PANEL, 20, BORDER));

        ImageView avatar = new ImageView(this);
        avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        avatar.setClipToOutline(true);
        avatar.setBackground(rounded(Color.rgb(28, 28, 34), 18, BORDER));
        StreamixProfileAvatar.bindActiveAvatar(this, avatar, R.drawable.sx_space_person);
        hero.addView(avatar, new LinearLayout.LayoutParams(dp(tv ? 82 : 68), dp(tv ? 82 : 68)));

        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams copyLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        copyLp.leftMargin = dp(16);
        hero.addView(copy, copyLp);

        String profileName = clean(StreamixSession.getSelectedProfileName(this));
        if (profileName.isEmpty()) profileName = "Profile";

        TextView name = text(profileName, tv ? 24f : 20f, TEXT, true);
        copy.addView(name);

        String meta = StreamixSession.isSelectedProfileKids(this) ? "Kids profile" : "Standard profile";
        meta += StreamixSession.isSelectedProfilePinProtected(this) ? "  •  PIN protected" : "  •  No profile PIN";
        TextView sub = text(meta, tv ? 14f : 13f, MUTED, false);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(4);
        copy.addView(sub, subLp);

        ImageView shield = icon(R.drawable.ic_profile_lock, ACCENT);
        shield.setContentDescription("Profile security");
        hero.addView(shield, new LinearLayout.LayoutParams(dp(30), dp(30)));

        LinearLayout.LayoutParams heroLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        heroLp.bottomMargin = dp(8);
        hero.setLayoutParams(heroLp);
        return hero;
    }

    private void verifyCurrentPinThen(final Runnable action) {
        if (busy) return;
        final int profileId = StreamixSession.getSelectedProfileId(this);
        if (profileId <= 0 || !StreamixSession.isSelectedProfilePinProtected(this)) {
            if (action != null) action.run();
            return;
        }

        StreamixProfileUnlockCoordinator.verifyProfilePin(
                this,
                profileId,
                StreamixSession.getSelectedProfileName(this),
                new StreamixProfileUnlockCoordinator.Callback() {
                    @Override public void onGranted() {
                        if (!isFinishing() && action != null) action.run();
                    }
                    @Override public void onCancelled() {}
                    @Override public void onError(String message) {
                        if (!isFinishing()) {
                            Toast.makeText(ProfileSettingsActivity.this,
                                    friendlyError(message), Toast.LENGTH_LONG).show();
                        }
                    }
                });
    }

    private void renderNewPinPage(final boolean changing) {
        pageHost.removeAllViews();
        pageHost.setTag("pin");
        resetPinEntry();
        firstNewPin = "";

        LinearLayout root = pageRoot();
        root.addView(buildHeader(changing ? "Change PIN" : "Set profile PIN", true),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(tv ? 76 : 66)));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setGravity(Gravity.CENTER_HORIZONTAL);
        body.setPadding(dp(tv ? 50 : 22), dp(tv ? 18 : 10), dp(tv ? 50 : 22), dp(36));

        ImageView shield = icon(R.drawable.ic_parental_pin_shield, null);
        shield.setContentDescription("Profile PIN");
        body.addView(shield, new LinearLayout.LayoutParams(dp(tv ? 62 : 52), dp(tv ? 62 : 52)));

        pinTitle = text("Create a new PIN", tv ? 25f : 22f, TEXT, true);
        pinTitle.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams titleLp = wrap();
        titleLp.topMargin = dp(12);
        body.addView(pinTitle, titleLp);

        pinSubtitle = text("Enter 4 or 6 digits for " + displayProfileName() + ".",
                tv ? 15f : 13.5f, MUTED, false);
        pinSubtitle.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams subtitleLp = wrap();
        subtitleLp.topMargin = dp(5);
        body.addView(pinSubtitle, subtitleLp);

        LinearLayout dots = new LinearLayout(this);
        dots.setOrientation(LinearLayout.HORIZONTAL);
        dots.setGravity(Gravity.CENTER);
        pinDots.clear();
        for (int i = 0; i < 6; i++) {
            View dot = new View(this);
            dot.setBackground(dotBackground(false));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(13), dp(13));
            if (i > 0) lp.leftMargin = dp(13);
            dots.addView(dot, lp);
            pinDots.add(dot);
        }
        LinearLayout.LayoutParams dotsLp = wrap();
        dotsLp.topMargin = dp(22);
        body.addView(dots, dotsLp);

        pinStatus = text("Use 4 or 6 digits.", tv ? 14f : 12.5f, MUTED, false);
        pinStatus.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams statusLp = wrap();
        statusLp.topMargin = dp(12);
        body.addView(pinStatus, statusLp);

        pinKeypad = buildPinKeypad();
        LinearLayout.LayoutParams keyLp = new LinearLayout.LayoutParams(
                Math.min(dp(tv ? 390 : 340), getResources().getDisplayMetrics().widthPixels - dp(36)),
                ViewGroup.LayoutParams.WRAP_CONTENT);
        keyLp.topMargin = dp(16);
        body.addView(pinKeypad, keyLp);

        pinContinue = text("Continue", tv ? 16f : 15f, Color.BLACK, true);
        pinContinue.setGravity(Gravity.CENTER);
        pinContinue.setClickable(true);
        pinContinue.setFocusable(true);
        pinContinue.setEnabled(false);
        pinContinue.setAlpha(0.45f);
        pinContinue.setBackground(rounded(ACCENT, 14, Color.TRANSPARENT));
        pinContinue.setOnClickListener(v -> handleNewPinContinue(changing));
        LinearLayout.LayoutParams actionLp = new LinearLayout.LayoutParams(
                Math.min(dp(tv ? 390 : 340), getResources().getDisplayMetrics().widthPixels - dp(36)),
                dp(tv ? 54 : 50));
        actionLp.topMargin = dp(14);
        body.addView(pinContinue, actionLp);

        scroll.addView(body, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        pageHost.addView(root);
    }

    private GridLayout buildPinKeypad() {
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(3);
        grid.setRowCount(4);
        grid.setUseDefaultMargins(false);
        grid.setAlignmentMode(GridLayout.ALIGN_BOUNDS);

        for (int n = 1; n <= 9; n++) {
            final int digit = n;
            TextView key = digitKey(String.valueOf(n));
            key.setOnClickListener(v -> addPinDigit(digit));
            grid.addView(key, keypadCell());
        }

        View blank = new View(this);
        grid.addView(blank, keypadCell());

        TextView zero = digitKey("0");
        zero.setOnClickListener(v -> addPinDigit(0));
        grid.addView(zero, keypadCell());

        ImageView backspace = icon(R.drawable.ic_parental_pin_backspace, null);
        backspace.setPadding(dp(17), dp(17), dp(17), dp(17));
        backspace.setBackground(rounded(PANEL, 14, BORDER));
        backspace.setClickable(true);
        backspace.setFocusable(true);
        backspace.setContentDescription("Delete last digit");
        backspace.setOnClickListener(v -> removePinDigit());
        grid.addView(backspace, keypadCell());
        return grid;
    }

    private GridLayout.LayoutParams keypadCell() {
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
        lp.width = 0;
        lp.height = dp(tv ? 62 : 56);
        lp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
        lp.setMargins(dp(5), dp(5), dp(5), dp(5));
        return lp;
    }

    private TextView digitKey(String value) {
        TextView key = text(value, tv ? 22f : 20f, TEXT, true);
        key.setGravity(Gravity.CENTER);
        key.setClickable(true);
        key.setFocusable(true);
        key.setBackground(rounded(PANEL, 14, BORDER));
        return key;
    }

    private void addPinDigit(int digit) {
        if (busy || pinBuffer.length() >= 6) return;
        pinBuffer.append(digit);
        updatePinDots();
    }

    private void removePinDigit() {
        if (busy || pinBuffer.length() <= 0) return;
        pinBuffer.deleteCharAt(pinBuffer.length() - 1);
        updatePinDots();
    }

    private void resetPinEntry() {
        pinBuffer.setLength(0);
        if (!pinDots.isEmpty()) updatePinDots();
    }

    private void updatePinDots() {
        for (int i = 0; i < pinDots.size(); i++) {
            pinDots.get(i).setBackground(dotBackground(i < pinBuffer.length()));
        }
        boolean valid = pinBuffer.length() == 4 || pinBuffer.length() == 6;
        if (pinContinue != null) {
            pinContinue.setEnabled(valid && !busy);
            pinContinue.setAlpha(valid && !busy ? 1f : 0.45f);
        }
        if (pinStatus != null && !busy) {
            pinStatus.setText(valid ? "Ready" : "Use 4 or 6 digits.");
            pinStatus.setTextColor(valid ? ACCENT : MUTED);
        }
    }

    private void handleNewPinContinue(final boolean changing) {
        if (busy) return;
        String entered = pinBuffer.toString();
        if (!(entered.length() == 4 || entered.length() == 6)) return;

        if (firstNewPin.isEmpty()) {
            firstNewPin = entered;
            pinBuffer.setLength(0);
            pinTitle.setText("Confirm new PIN");
            pinSubtitle.setText("Enter the same PIN again.");
            pinContinue.setText("Save PIN");
            updatePinDots();
            return;
        }

        if (!firstNewPin.equals(entered)) {
            firstNewPin = "";
            pinBuffer.setLength(0);
            pinTitle.setText("Create a new PIN");
            pinSubtitle.setText("The PINs did not match. Start again.");
            pinStatus.setText("PINs did not match");
            pinStatus.setTextColor(ERROR);
            pinContinue.setText("Continue");
            updatePinDots();
            return;
        }

        saveNewPin(firstNewPin, changing);
    }

    private void saveNewPin(final String pin, final boolean changing) {
        final int profileId = StreamixSession.getSelectedProfileId(this);
        if (profileId <= 0 || busy) return;

        busy = true;
        setPinControlsBusy(true, changing ? "Changing…" : "Saving…");

        accountApi.setProfilePin(profileId, pin, new StreamixAccountApiClient.Callback<JSONObject>() {
            @Override public void onSuccess(JSONObject result) {
                if (isFinishing()) return;
                busy = false;
                clearSelectedProfileTrust(profileId);
                updateSelectedProfilePinState(true, false);
                Toast.makeText(ProfileSettingsActivity.this,
                        changing ? "Profile PIN changed" : "Profile PIN set",
                        Toast.LENGTH_SHORT).show();
                renderMainPage();
            }

            @Override public void onError(String error) {
                if (isFinishing()) return;
                busy = false;
                setPinControlsBusy(false, "Save PIN");
                if (pinStatus != null) {
                    pinStatus.setText(friendlyError(error));
                    pinStatus.setTextColor(ERROR);
                }
            }
        });
    }

    private void setPinControlsBusy(boolean loading, String label) {
        if (pinContinue != null) {
            pinContinue.setText(label);
            pinContinue.setEnabled(!loading);
            pinContinue.setAlpha(loading ? 0.55f : 1f);
        }
        if (pinKeypad != null) pinKeypad.setEnabled(!loading);
    }

    private void showRemovePinConfirmation() {
        final Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCancelable(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(22), dp(22), dp(22), dp(20));
        root.setBackground(rounded(CARD, 22, Color.rgb(91, 45, 49)));

        LinearLayout heading = new LinearLayout(this);
        heading.setOrientation(LinearLayout.HORIZONTAL);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        ImageView warning = icon(R.drawable.ic_profile_remove_lock, ERROR);
        heading.addView(warning, new LinearLayout.LayoutParams(dp(30), dp(30)));
        TextView title = text("Remove profile PIN?", 20f, TEXT, true);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.leftMargin = dp(12);
        heading.addView(title, titleLp);
        root.addView(heading);

        TextView body = text(
                displayProfileName() + " will open without a PIN on every device until you protect it again.",
                13.5f, VALUE, false);
        body.setLineSpacing(0f, 1.08f);
        LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bodyLp.topMargin = dp(14);
        root.addView(body, bodyLp);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams actionsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(50));
        actionsLp.topMargin = dp(20);
        root.addView(actions, actionsLp);

        TextView cancel = dialogButton("Cancel", false);
        TextView remove = dialogButton("Remove", true);
        actions.addView(cancel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        LinearLayout.LayoutParams removeLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        removeLp.leftMargin = dp(10);
        actions.addView(remove, removeLp);

        cancel.setOnClickListener(v -> dialog.dismiss());
        remove.setOnClickListener(v -> {
            if (busy) return;
            dialog.dismiss();
            removeProfilePin();
        });

        dialog.setContentView(root);
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            WindowManager.LayoutParams p = window.getAttributes();
            p.width = Math.min(dp(tv ? 520 : 410), getResources().getDisplayMetrics().widthPixels - dp(34));
            p.height = WindowManager.LayoutParams.WRAP_CONTENT;
            p.dimAmount = 0.72f;
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setAttributes(p);
        }
    }

    private void removeProfilePin() {
        final int profileId = StreamixSession.getSelectedProfileId(this);
        if (profileId <= 0 || busy) return;
        busy = true;

        accountApi.removeProfilePin(profileId, new StreamixAccountApiClient.Callback<JSONObject>() {
            @Override public void onSuccess(JSONObject result) {
                if (isFinishing()) return;
                busy = false;
                clearSelectedProfileTrust(profileId);
                updateSelectedProfilePinState(false, false);
                Toast.makeText(ProfileSettingsActivity.this,
                        "Profile lock removed", Toast.LENGTH_SHORT).show();
                renderMainPage();
            }

            @Override public void onError(String error) {
                if (isFinishing()) return;
                busy = false;
                Toast.makeText(ProfileSettingsActivity.this,
                        friendlyError(error), Toast.LENGTH_LONG).show();
            }
        });
    }

    private void renderTrustedDevicesPage() {
        pageHost.removeAllViews();
        pageHost.setTag("trusted");

        LinearLayout root = pageRoot();
        root.addView(buildHeader("Trusted devices", true), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(tv ? 76 : 66)));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);

        final LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(tv ? 42 : 18), dp(10), dp(tv ? 42 : 18), dp(38));
        content.addView(text(
                "Devices trusted for " + displayProfileName() + " can unlock this profile without typing the Streamix PIN every time.",
                tv ? 15f : 13.5f, MUTED, false));

        TextView loading = text("Loading trusted devices…", 14f, VALUE, false);
        LinearLayout.LayoutParams loadingLp = wrap();
        loadingLp.topMargin = dp(22);
        content.addView(loading, loadingLp);

        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        pageHost.addView(root);

        final int profileId = StreamixSession.getSelectedProfileId(this);
        accountApi.getProfileTrustedDevices(profileId, new StreamixAccountApiClient.Callback<JSONObject>() {
            @Override public void onSuccess(JSONObject result) {
                if (isFinishing() || !"trusted".equals(String.valueOf(pageHost.getTag()))) return;
                renderTrustedDeviceList(content, profileId, result);
            }
            @Override public void onError(String error) {
                if (isFinishing() || !"trusted".equals(String.valueOf(pageHost.getTag()))) return;
                content.removeViews(1, Math.max(0, content.getChildCount() - 1));
                TextView failure = text(friendlyError(error), 14f, ERROR, false);
                LinearLayout.LayoutParams lp = wrap();
                lp.topMargin = dp(20);
                content.addView(failure, lp);
            }
        });
    }

    private void renderTrustedDeviceList(final LinearLayout content, final int profileId, JSONObject root) {
        while (content.getChildCount() > 1) content.removeViewAt(1);
        JSONArray devices = extractTrustedDevicesArray(root);

        if (devices == null || devices.length() == 0) {
            LinearLayout empty = card();
            empty.setPadding(dp(20), dp(24), dp(20), dp(24));
            ImageView icon = icon(R.drawable.ic_profile_trusted_devices, MUTED);
            empty.addView(icon, new LinearLayout.LayoutParams(dp(38), dp(38)));
            TextView text = text("No trusted devices", 17f, TEXT, true);
            LinearLayout.LayoutParams lp = wrap();
            lp.topMargin = dp(12);
            empty.addView(text, lp);
            TextView sub = text("Unlock this profile and choose Trust this device to add one.", 13f, MUTED, false);
            LinearLayout.LayoutParams sp = wrap();
            sp.topMargin = dp(5);
            empty.addView(sub, sp);
            addCard(content, empty);
            return;
        }

        content.addView(sectionLabel("TRUSTED DEVICES"), sectionLabelParams());
        LinearLayout card = card();
        for (int i = 0; i < devices.length(); i++) {
            final JSONObject item = devices.optJSONObject(i);
            if (item == null) continue;
            if (card.getChildCount() > 0) card.addView(divider());

            String name = item.optString("device_name", item.optString("name", "Trusted device"));
            String platform = item.optString("platform", item.optString("device_type", "Streamix device"));
            final int trustedId = item.optInt("id", item.optInt("trusted_device_id", 0));
            final String trustedDeviceId = item.optString("device_id", "").trim();
            final boolean currentDevice = !trustedDeviceId.isEmpty()
                    && trustedDeviceId.equals(StreamixSession.getOrCreateInstallationDeviceId(this));

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(16), dp(14), dp(12), dp(14));

            ImageView deviceIcon = icon(R.drawable.ic_profile_trusted_devices, ACCENT);
            row.addView(deviceIcon, new LinearLayout.LayoutParams(dp(27), dp(27)));

            LinearLayout copy = new LinearLayout(this);
            copy.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams copyLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            copyLp.leftMargin = dp(13);
            row.addView(copy, copyLp);
            copy.addView(text(name, 15.5f, TEXT, true));
            copy.addView(text(platform, 12.5f, MUTED, false));

            TextView revoke = text("Revoke", 13f, ERROR, true);
            revoke.setGravity(Gravity.CENTER);
            revoke.setClickable(true);
            revoke.setFocusable(true);
            revoke.setBackground(rounded(Color.rgb(38, 22, 26), 12, Color.rgb(91, 45, 49)));
            row.addView(revoke, new LinearLayout.LayoutParams(dp(88), dp(42)));
            revoke.setOnClickListener(v -> revokeTrustedDevice(profileId, trustedId, currentDevice));
            card.addView(row);
        }
        addCard(content, card);
    }

    private void revokeTrustedDevice(final int profileId, final int trustedId, final boolean currentDevice) {
        if (trustedId <= 0 || busy) return;
        busy = true;
        accountApi.revokeProfileTrustedDevice(profileId, trustedId,
                new StreamixAccountApiClient.Callback<JSONObject>() {
                    @Override public void onSuccess(JSONObject result) {
                        if (isFinishing()) return;
                        busy = false;
                        if (currentDevice) {
                            clearSelectedProfileTrust(profileId);
                            updateSelectedProfilePinState(true, false);
                        }
                        Toast.makeText(ProfileSettingsActivity.this,
                                "Trusted device revoked", Toast.LENGTH_SHORT).show();
                        renderTrustedDevicesPage();
                    }
                    @Override public void onError(String error) {
                        if (isFinishing()) return;
                        busy = false;
                        Toast.makeText(ProfileSettingsActivity.this,
                                friendlyError(error), Toast.LENGTH_LONG).show();
                    }
                });
    }

    private JSONArray extractTrustedDevicesArray(JSONObject root) {
        if (root == null) return null;
        String[] keys = new String[]{"trusted_devices", "devices", "results"};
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

    private LinearLayout pageRoot() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        return root;
    }

    private View buildHeader(String titleText, boolean showBack) {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(7), 0, dp(15), 0);

        FrameLayout backTouch = new FrameLayout(this);
        backTouch.setClickable(showBack);
        backTouch.setFocusable(showBack);
        backTouch.setAlpha(showBack ? 1f : 0f);
        ImageView back = icon(R.drawable.ic_settings_back, Color.WHITE);
        back.setContentDescription("Back");
        backTouch.addView(back, new FrameLayout.LayoutParams(dp(25), dp(25), Gravity.CENTER));
        backTouch.setOnClickListener(v -> onBackPressed());
        header.addView(backTouch, new LinearLayout.LayoutParams(dp(48), dp(48)));

        TextView title = text(titleText, tv ? 25f : 23f, TEXT, true);
        title.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        return header;
    }

    private TextView sectionLabel(String value) {
        TextView label = text(value, 12.5f, MUTED, true);
        label.setLetterSpacing(0.08f);
        return label;
    }

    private LinearLayout.LayoutParams sectionLabelParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(26);
        lp.bottomMargin = dp(9);
        return lp;
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(rounded(CARD, 17, BORDER));
        return card;
    }

    private void addCard(LinearLayout content, LinearLayout card) {
        content.addView(card, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private View actionRow(int iconRes, String title, String subtitle, boolean destructive) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(14), dp(14), dp(14));
        row.setMinimumHeight(dp(tv ? 76 : 68));
        row.setClickable(true);
        row.setFocusable(true);

        ImageView icon = icon(iconRes, destructive ? ERROR : ACCENT);
        row.addView(icon, new LinearLayout.LayoutParams(dp(27), dp(27)));

        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams copyLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        copyLp.leftMargin = dp(14);
        row.addView(copy, copyLp);
        copy.addView(text(title, tv ? 16.5f : 15.5f, destructive ? Color.rgb(255, 146, 146) : TEXT, true));
        TextView sub = text(subtitle, tv ? 13.5f : 12.5f, MUTED, false);
        LinearLayout.LayoutParams subLp = wrap();
        subLp.topMargin = dp(3);
        copy.addView(sub, subLp);

        ImageView chevron = icon(R.drawable.ic_profile_chevron_right, Color.rgb(105, 105, 114));
        chevron.setContentDescription(null);
        row.addView(chevron, new LinearLayout.LayoutParams(dp(20), dp(20)));
        return row;
    }

    private View infoRow(int iconRes, String title, String subtitle, String value, boolean destructive) {
        LinearLayout row = (LinearLayout) actionRow(iconRes, title, subtitle, destructive);
        ImageView chevron = (ImageView) row.getChildAt(row.getChildCount() - 1);
        row.removeView(chevron);
        TextView state = text(value, 13.5f, ACCENT, true);
        state.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        row.addView(state);
        row.setClickable(false);
        row.setFocusable(false);
        return row;
    }

    private View divider() {
        View divider = new View(this);
        divider.setBackgroundColor(BORDER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        lp.leftMargin = dp(56);
        divider.setLayoutParams(lp);
        return divider;
    }

    private TextView dialogButton(String label, boolean destructive) {
        TextView button = text(label, 14f, destructive ? ERROR : TEXT, true);
        button.setGravity(Gravity.CENTER);
        button.setClickable(true);
        button.setFocusable(true);
        button.setBackground(rounded(
                destructive ? Color.rgb(38, 22, 26) : PANEL,
                13,
                destructive ? Color.rgb(91, 45, 49) : BORDER));
        return button;
    }

    private ImageView icon(int res, Integer tint) {
        ImageView image = new ImageView(this);
        image.setImageResource(res);
        image.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        if (tint != null) image.setColorFilter(tint);
        return image;
    }

    private TextView text(String value, float size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private GradientDrawable rounded(int fill, int radiusDp, int stroke) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(radiusDp));
        if (Color.alpha(stroke) != 0) drawable.setStroke(dp(1), stroke);
        return drawable;
    }

    private GradientDrawable dotBackground(boolean filled) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.OVAL);
        drawable.setColor(filled ? ACCENT : Color.TRANSPARENT);
        drawable.setStroke(dp(2), filled ? ACCENT : Color.rgb(88, 91, 99));
        return drawable;
    }

    private LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private String displayProfileName() {
        String name = clean(StreamixSession.getSelectedProfileName(this));
        return name.isEmpty() ? "this profile" : name;
    }

    private String friendlyError(String raw) {
        String value = raw == null ? "" : raw.trim();
        String upper = value.toUpperCase(Locale.US);
        if (upper.startsWith("PROFILE_PIN_INVALID")) return "Incorrect Streamix PIN.";
        if (upper.startsWith("PROFILE_PIN_FORMAT_INVALID")) return "Use a 4 or 6 digit PIN.";
        if (upper.startsWith("PROFILE_PIN_RATE_LIMITED")) return "Too many attempts. Wait a moment and try again.";
        if (upper.startsWith("PROFILE_LOCKED")) return "Unlock this profile to continue.";
        int colon = value.indexOf(':');
        if (colon >= 0 && colon + 1 < value.length()) value = value.substring(colon + 1).trim();
        return value.isEmpty() ? "Unable to update profile security." : value;
    }

    private String clean(String value) {
        return value == null ? "" : value.trim();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private boolean isTvDevice() {
        return (getResources().getConfiguration().uiMode & Configuration.UI_MODE_TYPE_MASK)
                == Configuration.UI_MODE_TYPE_TELEVISION;
    }
}
