package org.mayweb.streamix;

import android.animation.ObjectAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.app.UiModeManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Vibrator;
import android.os.VibrationEffect;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class StreamixProfileUnlockCoordinator {

    public interface Callback {
        void onGranted();
        void onCancelled();
        void onError(String message);
    }

    private StreamixProfileUnlockCoordinator() {}

    public static void ensureSelectedProfileAccess(final Activity activity, final Callback callback) {
        if (activity == null || callback == null) return;
        ensureProfileAccess(
                activity,
                StreamixSession.getSelectedProfileId(activity),
                StreamixSession.getSelectedProfileName(activity),
                StreamixSession.isSelectedProfilePinProtected(activity),
                callback
        );
    }

    public static void recoverSelectedProfileAccess(final Activity activity, final Callback callback) {
        StreamixProfileAccess.clear();
        ensureSelectedProfileAccess(activity, callback);
    }

    public static void ensureProfileAccess(
            final Activity activity,
            final int profileId,
            final String profileName,
            final boolean pinProtected,
            final Callback callback
    ) {
        if (activity == null || callback == null) return;
        if (profileId <= 0 || !pinProtected) { callback.onGranted(); return; }
        if (StreamixProfileAccess.hasActiveToken(profileId)) { callback.onGranted(); return; }

        final int userId = StreamixSession.getUserId(activity);
        if (userId <= 0) {
            callback.onError("Sign in again before unlocking this profile.");
            return;
        }

        boolean hasStored = StreamixProfileCredentialStore.hasCredential(activity, userId, profileId);
        if (!hasStored) {
            showPinDialog(activity, profileId, profileName, callback, true, false);
            return;
        }

        if (isTvDevice(activity)) {
            exchangeTrustedCredential(activity, profileId, profileName, callback);
            return;
        }

        StreamixDeviceAuth.authenticate(
                activity,
                safeProfileName(profileName),
                new StreamixDeviceAuth.Callback() {
                    @Override public void onAuthenticated() {
                        if (isActivityUsable(activity)) {
                            exchangeTrustedCredential(activity, profileId, profileName, callback);
                        }
                    }
                    @Override public void onUseStreamixPin() {
                        if (isActivityUsable(activity)) {
                            showPinDialog(activity, profileId, profileName, callback, true, false);
                        }
                    }
                    @Override public void onCancelled() {
                        if (isActivityUsable(activity)) callback.onCancelled();
                    }
                    @Override public void onError(String message) {
                        if (isActivityUsable(activity)) {
                            showPinDialog(activity, profileId, profileName, callback, true, false);
                        }
                    }
                }
        );
    }

    private static void exchangeTrustedCredential(
            final Activity activity,
            final int profileId,
            final String profileName,
            final Callback callback
    ) {
        final int userId = StreamixSession.getUserId(activity);
        final String stored = StreamixProfileCredentialStore.readCredential(activity, userId, profileId);

        if (stored == null || stored.trim().isEmpty()) {
            showPinDialog(activity, profileId, profileName, callback, true, false);
            return;
        }

        final StreamixAccountApiClient api = new StreamixAccountApiClient(activity);
        api.unlockProfileWithTrustToken(
                profileId,
                stored,
                new StreamixAccountApiClient.Callback<JSONObject>() {
                    @Override public void onSuccess(JSONObject result) {
                        api.shutdown();
                        if (isActivityUsable(activity)) {
                            handleUnlockSuccess(activity, profileId, result, true, callback);
                        }
                    }
                    @Override public void onError(String error) {
                        api.shutdown();
                        if (!isActivityUsable(activity)) return;
                        StreamixProfileCredentialStore.removeCredential(activity, userId, profileId);
                        StreamixProfileAccess.clear();
                        showPinDialog(activity, profileId, profileName, callback, true, false);
                    }
                }
        );
    }

    private static final String PIN_HINT = "Enter your 4 or 6 digit PIN";
    private static final int LIME = Color.parseColor("#D5EA32");

    private interface PinInput {
        void digit(int d);
        void backspace();
    }

    /**
     * Always asks for the Streamix PIN, even if this profile already has an
     * active token or the device has a trusted credential. Use this for
     * security-sensitive changes such as changing or removing a profile PIN.
     */
    public static void verifyProfilePin(
            final Activity activity,
            final int profileId,
            final String profileName,
            final Callback callback
    ) {
        if (activity == null || callback == null) return;
        if (profileId <= 0) {
            callback.onError("Invalid profile");
            return;
        }
        showPinDialog(activity, profileId, profileName, callback, false, true);
    }

    private static void showPinDialog(
            final Activity activity,
            final int profileId,
            final String profileName,
            final Callback callback,
            final boolean allowTrust,
            final boolean verificationOnly
    ) {
        if (!isActivityUsable(activity)) return;

        final boolean tv = isTvDevice(activity);
        final Configuration cfg = activity.getResources().getConfiguration();
        final int screenW = cfg.screenWidthDp > 0 ? cfg.screenWidthDp : 360;
        final int screenH = cfg.screenHeightDp > 0 ? cfg.screenHeightDp : 640;

        // TV and landscape phones use a two-column card: info on the left, keypad on the right.
        final boolean wide = tv || screenW > screenH;

        final int scenePadH = tv ? 48 : 16;
        final int scenePadV = tv ? 24 : 16;
        final int cardPad = tv ? 28 : (wide ? 18 : 20);
        final int closeSize = tv ? 48 : 40;
        final int closeMargin = tv ? 12 : 8;
        final int wideTopPad = closeSize + closeMargin; // keeps the keypad clear of the close button

        // Key height adapts to the available screen height, so nothing is clipped.
        final int keyH;
        if (wide) {
            int avail = screenH - (2 * scenePadV) - wideTopPad - cardPad;
            keyH = Math.min(tv ? 60 : 52, Math.max(40, (avail / 4) - 8));
        } else {
            keyH = screenH < 640 ? 46 : (screenH < 760 ? 52 : 56);
        }

        final Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(!tv);

        final boolean[] resolved = new boolean[]{false};
        final boolean[] submitting = new boolean[]{false};
        final StringBuilder pinValue = new StringBuilder();
        final Handler handler = new Handler(Looper.getMainLooper());
        final Runnable[] countdown = new Runnable[1];

        // Scene: ScrollView is only a safety net for very short screens; normally it never scrolls.
        final ScrollView scroll = new ScrollView(activity);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setClipToPadding(false);
        scroll.setPadding(dp(activity, scenePadH), dp(activity, scenePadV), dp(activity, scenePadH), dp(activity, scenePadV));

        final FrameLayout holder = new FrameLayout(activity);
        scroll.addView(holder, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final FrameLayout card = new FrameLayout(activity);
        card.setClickable(true); // swallows taps so only the dim area dismisses
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(Color.parseColor("#F713151B"));
        cardBg.setCornerRadius(dp(activity, 20));
        cardBg.setStroke(dp(activity, 1), Color.parseColor("#242830"));
        card.setBackground(cardBg);

        final LinearLayout content = new LinearLayout(activity);
        content.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        content.setGravity(wide ? Gravity.CENTER_VERTICAL : Gravity.CENTER_HORIZONTAL);
        content.setPadding(
                dp(activity, cardPad),
                dp(activity, wide ? wideTopPad : cardPad),
                dp(activity, cardPad),
                dp(activity, cardPad));
        card.addView(content, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Close button, pinned to the top-right corner of the card.
        final ImageView close = new ImageView(activity);
        close.setImageResource(R.drawable.ic_parental_pin_close);
        close.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        close.setContentDescription("Close PIN screen");
        close.setPadding(dp(activity, 10), dp(activity, 10), dp(activity, 10), dp(activity, 10));
        close.setBackground(circleBackground(activity, "#20232A"));
        close.setClickable(true);
        close.setFocusable(true);
        FrameLayout.LayoutParams closeLp = new FrameLayout.LayoutParams(dp(activity, closeSize), dp(activity, closeSize), Gravity.END | Gravity.TOP);
        closeLp.setMargins(0, dp(activity, closeMargin), dp(activity, closeMargin), 0);
        card.addView(close, closeLp);

        // ---- Info column: shield, title, subtitle, dots, status ----
        final LinearLayout info = new LinearLayout(activity);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setGravity(Gravity.CENTER_HORIZONTAL);

        final int shieldSize = tv ? 52 : 44;
        ImageView shield = new ImageView(activity);
        shield.setImageResource(R.drawable.ic_parental_pin_shield);
        shield.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        shield.setContentDescription("Protected profile");
        info.addView(shield, new LinearLayout.LayoutParams(dp(activity, shieldSize), dp(activity, shieldSize)));

        TextView title = new TextView(activity);
        title.setText(verificationOnly ? "Confirm " + safeProfileName(profileName) + " PIN" : "Unlock " + safeProfileName(profileName));
        title.setTextColor(Color.WHITE);
        title.setTextSize(tv ? 24f : 20f);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleLp.topMargin = dp(activity, 10);
        info.addView(title, titleLp);

        TextView subtitle = new TextView(activity);
        subtitle.setText(verificationOnly ? "Enter the current Streamix PIN to confirm this security change." : "Enter the Streamix profile PIN to continue.");
        subtitle.setTextColor(Color.parseColor("#8D9199"));
        subtitle.setTextSize(tv ? 15f : 13f);
        subtitle.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(activity, 4);
        info.addView(subtitle, subLp);

        final LinearLayout dots = new LinearLayout(activity);
        dots.setOrientation(LinearLayout.HORIZONTAL);
        dots.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams dotsLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dotsLp.topMargin = dp(activity, 16);
        info.addView(dots, dotsLp);

        final TextView[] dotViews = new TextView[6];
        for (int i = 0; i < dotViews.length; i++) {
            TextView dot = new TextView(activity);
            dot.setBackground(dotBackground(activity, false));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(activity, 12), dp(activity, 12));
            if (i > 0) lp.leftMargin = dp(activity, 12);
            dots.addView(dot, lp);
            dotViews[i] = dot;
        }

        // One status line: shows the PIN hint normally, and the error or countdown when needed.
        final TextView status = new TextView(activity);
        status.setTextSize(tv ? 14f : 12.5f);
        status.setGravity(Gravity.CENTER);
        status.setMinHeight(dp(activity, 18));
        setStatus(status, PIN_HINT, false);
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statusLp.topMargin = dp(activity, 12);
        info.addView(status, statusLp);

        // ---- Keypad ----
        final GridLayout keypad = new GridLayout(activity);
        keypad.setColumnCount(3);
        keypad.setRowCount(4);
        keypad.setAlignmentMode(GridLayout.ALIGN_BOUNDS);
        keypad.setUseDefaultMargins(false);

        final View[] digitButtons = new View[10];
        final PinInput[] inputHolder = new PinInput[1];

        for (int n = 1; n <= 9; n++) {
            final int digit = n;
            TextView key = createDigitKey(activity, String.valueOf(n), tv);
            digitButtons[n] = key;
            keypad.addView(key, keypadCell(activity, keyH));
            key.setOnClickListener(v -> inputHolder[0].digit(digit));
            if (tv) attachFocusScale(key, 1.06f);
        }

        // Empty cell keeps zero centered.
        View blank = new View(activity);
        blank.setFocusable(false);
        keypad.addView(blank, keypadCell(activity, keyH));

        TextView zero = createDigitKey(activity, "0", tv);
        digitButtons[0] = zero;
        keypad.addView(zero, keypadCell(activity, keyH));
        zero.setOnClickListener(v -> inputHolder[0].digit(0));
        if (tv) attachFocusScale(zero, 1.06f);

        ImageView backspace = new ImageView(activity);
        backspace.setImageResource(R.drawable.ic_parental_pin_backspace);
        backspace.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        backspace.setContentDescription("Delete last digit");
        int bsPad = dp(activity, Math.round(keyH * 0.3f));
        backspace.setPadding(bsPad, bsPad, bsPad, bsPad);
        backspace.setBackground(keyBackground(activity));
        backspace.setClickable(true);
        backspace.setFocusable(true);
        keypad.addView(backspace, keypadCell(activity, keyH));
        backspace.setOnClickListener(v -> inputHolder[0].backspace());
        if (tv) attachFocusScale(backspace, 1.06f);

        inputHolder[0] = new PinInput() {
            @Override public void digit(int d) {
                if (submitting[0] || pinValue.length() >= 6) return;
                performKeyHaptic(card);
                pinValue.append(d);
                updateDots(dotViews, pinValue.length());
                setStatus(status, PIN_HINT, false);
            }

            @Override public void backspace() {
                if (submitting[0] || pinValue.length() == 0) return;
                performKeyHaptic(card);
                pinValue.deleteCharAt(pinValue.length() - 1);
                updateDots(dotViews, pinValue.length());
                setStatus(status, PIN_HINT, false);
            }
        };

        // ---- Footer: trust checkbox + unlock ----
        final LinearLayout footer = new LinearLayout(activity);
        footer.setOrientation(LinearLayout.VERTICAL);
        footer.setGravity(Gravity.CENTER_HORIZONTAL);

        final CheckBox trust = new CheckBox(activity);
        trust.setText(tv ? "Trust this TV for this profile" : "Trust this device for this profile");
        trust.setTextColor(Color.parseColor("#C6C9CE"));
        trust.setTextSize(tv ? 14f : 13f);
        trust.setButtonTintList(android.content.res.ColorStateList.valueOf(LIME));
        trust.setMinHeight(dp(activity, 40));
        trust.setMinimumHeight(dp(activity, 40));
        trust.setBackground(focusRing(activity, 10));
        trust.setPadding(dp(activity, 6), 0, dp(activity, 10), 0);
        trust.setVisibility(allowTrust ? View.VISIBLE : View.GONE);
        footer.addView(trust, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (tv) attachFocusScale(trust, 1.04f);

        final TextView unlock = new TextView(activity);
        unlock.setText(verificationOnly ? "Verify PIN" : "Unlock");
        unlock.setGravity(Gravity.CENTER);
        unlock.setTextSize(tv ? 16f : 15f);
        unlock.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        unlock.setTextColor(Color.BLACK);
        unlock.setBackground(actionBackground(activity, true));
        unlock.setClickable(true);
        unlock.setFocusable(true);
        LinearLayout.LayoutParams unlockLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, tv ? 50 : 48));
        unlockLp.topMargin = dp(activity, 6);
        footer.addView(unlock, unlockLp);
        if (tv) attachFocusScale(unlock, 1.03f);

        // ---- Assemble the two layouts ----
        if (wide) {
            info.addView(footer, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            ((LinearLayout.LayoutParams) footer.getLayoutParams()).topMargin = dp(activity, 14);
            content.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            LinearLayout.LayoutParams keypadLp = new LinearLayout.LayoutParams(dp(activity, tv ? 330 : 290), ViewGroup.LayoutParams.WRAP_CONTENT);
            keypadLp.leftMargin = dp(activity, 24);
            content.addView(keypad, keypadLp);
        } else {
            content.addView(info, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            LinearLayout.LayoutParams keypadLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            keypadLp.topMargin = dp(activity, 10);
            content.addView(keypad, keypadLp);
            LinearLayout.LayoutParams footerLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            footerLp.topMargin = dp(activity, 8);
            content.addView(footer, footerLp);
        }

        final Runnable submit = new Runnable() {
            @Override public void run() {
                if (submitting[0]) return;
                String value = pinValue.toString();
                if (!(value.length() == 4 || value.length() == 6)) {
                    setStatus(status, "Enter a 4 or 6 digit PIN", true);
                    shake(dots, activity);
                    return;
                }

                submitting[0] = true;
                setKeypadEnabled(keypad, false);
                trust.setEnabled(false);
                unlock.setEnabled(false);
                unlock.setAlpha(0.5f);
                unlock.setText(verificationOnly ? "Verifying…" : "Unlocking…");
                setStatus(status, PIN_HINT, false);

                final StreamixAccountApiClient api = new StreamixAccountApiClient(activity);
                api.unlockProfileWithPin(profileId, value, allowTrust && trust.isChecked(), new StreamixAccountApiClient.Callback<JSONObject>() {
                    @Override public void onSuccess(JSONObject result) {
                        api.shutdown();
                        if (!isActivityUsable(activity)) return;
                        resolved[0] = true;
                        dialog.dismiss();
                        handleUnlockSuccess(activity, profileId, result, false, callback);
                    }

                    @Override public void onError(String error) {
                        api.shutdown();
                        if (!isActivityUsable(activity)) return;
                        String code = error != null ? error.toUpperCase(Locale.US) : "";
                        if (code.startsWith("PROFILE_PIN_RATE_LIMITED")) {
                            pinValue.setLength(0);
                            updateDots(dotViews, 0);
                            startRateLimitCountdown(
                                    activity,
                                    extractRetrySeconds(error),
                                    keypad,
                                    trust,
                                    unlock,
                                    status,
                                    handler,
                                    countdown,
                                    submitting
                            );
                            return;
                        }

                        submitting[0] = false;
                        setKeypadEnabled(keypad, true);
                        trust.setEnabled(true);
                        unlock.setEnabled(true);
                        unlock.setAlpha(1f);
                        unlock.setText(verificationOnly ? "Verify PIN" : "Unlock");
                        pinValue.setLength(0);
                        updateDots(dotViews, 0);
                        setStatus(status, friendlySecurityError(error), true);
                        shake(dots, activity);
                    }
                });
            }
        };

        unlock.setOnClickListener(v -> submit.run());

        close.setOnClickListener(v -> {
            resolved[0] = true;
            dialog.dismiss();
            callback.onCancelled();
        });
        if (tv) attachFocusScale(close, 1.08f);

        // Tapping the dimmed area closes the dialog on phones.
        holder.setOnClickListener(v -> {
            if (!tv && !submitting[0]) close.performClick();
        });

        // Hardware keyboard / TV remote number keys.
        dialog.setOnKeyListener((d, keyCode, event) -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (keyCode >= KeyEvent.KEYCODE_0 && keyCode <= KeyEvent.KEYCODE_9) {
                inputHolder[0].digit(keyCode - KeyEvent.KEYCODE_0);
                return true;
            }
            if (keyCode >= KeyEvent.KEYCODE_NUMPAD_0 && keyCode <= KeyEvent.KEYCODE_NUMPAD_9) {
                inputHolder[0].digit(keyCode - KeyEvent.KEYCODE_NUMPAD_0);
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DEL || keyCode == KeyEvent.KEYCODE_FORWARD_DEL) {
                inputHolder[0].backspace();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) {
                submit.run();
                return true;
            }
            return false;
        });

        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override public void onDismiss(DialogInterface d) {
                if (countdown[0] != null) handler.removeCallbacks(countdown[0]);
                if (!resolved[0]) {
                    resolved[0] = true;
                    callback.onCancelled();
                }
            }
        });

        int cardMaxDp = wide ? (tv ? 760 : 640) : 400;
        int cardWidthDp = Math.min(screenW - (2 * scenePadH), cardMaxDp);
        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                dp(activity, cardWidthDp),
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
        );
        holder.addView(card, cardLp);
        dialog.setContentView(scroll);
        dialog.show();

        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
            WindowManager.LayoutParams params = window.getAttributes();
            // ChooseProfileActivity already supplies its own cinematic blur/dim layer.
            // Keep the keypad readable without hiding the centered profile avatar behind it.
            params.dimAmount = activity instanceof ChooseProfileActivity ? 0.38f : 0.82f;
            window.setAttributes(params);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }

        // On TV start on the middle key so the D-pad can reach everything in one move.
        if (tv && digitButtons[5] != null) digitButtons[5].requestFocus();
    }

    private static void handleUnlockSuccess(Activity activity, int profileId, JSONObject result, boolean trustedExchange, Callback callback) {
        if (result == null) { callback.onError("Profile authorization was not returned."); return; }
        String credential = result.optString("profile_token", result.optString("trust_token", ""));
        credential = credential != null ? credential.trim() : "";
        if (credential.isEmpty()) { callback.onError("Profile authorization was not returned."); return; }

        boolean trusted = result.optBoolean("trusted", trustedExchange);
        String expiresAt = result.optString("profile_expires_at", result.optString("trust_expires_at", ""));
        int userId = StreamixSession.getUserId(activity);

        if (trusted) {
            StreamixProfileCredentialStore.saveCredential(activity, userId, profileId, credential, expiresAt);
        } else if (!trustedExchange) {
            StreamixProfileCredentialStore.removeCredential(activity, userId, profileId);
        }

        StreamixProfileAccess.activate(profileId, credential);

        if (StreamixSession.getSelectedProfileId(activity) == profileId) {
            StreamixSession.saveSelectedProfile(
                    activity,
                    profileId,
                    StreamixSession.getSelectedProfileName(activity),
                    StreamixSession.getSelectedProfileAvatar(activity),
                    StreamixSession.isSelectedProfileKids(activity),
                    StreamixSession.getSelectedProfileMaturityRating(activity),
                    StreamixSession.isSelectedProfilePinProtected(activity),
                    trusted
            );
            StreamixProfileAccess.activate(profileId, credential);
        }

        callback.onGranted();
    }

    private static void startRateLimitCountdown(
            final Activity activity,
            int seconds,
            final GridLayout keypad,
            final CheckBox trust,
            final TextView unlock,
            final TextView status,
            final Handler handler,
            final Runnable[] holder,
            final boolean[] submitting
    ) {
        final long end = android.os.SystemClock.elapsedRealtime() + Math.max(1, seconds) * 1000L;
        setKeypadEnabled(keypad, false);
        trust.setEnabled(false);
        unlock.setEnabled(false);
        unlock.setAlpha(0.48f);

        holder[0] = new Runnable() {
            @Override public void run() {
                if (!isActivityUsable(activity)) return;
                long ms = end - android.os.SystemClock.elapsedRealtime();
                int sec = (int) Math.ceil(Math.max(0L, ms) / 1000d);

                if (sec <= 0) {
                    submitting[0] = false;
                    setStatus(status, "You can try your Streamix PIN again.", false);
                    setKeypadEnabled(keypad, true);
                    trust.setEnabled(true);
                    unlock.setEnabled(true);
                    unlock.setAlpha(1f);
                    unlock.setText("Unlock");
                    return;
                }

                setStatus(status, "Too many attempts. Try again in " + sec + "s.", true);
                unlock.setText("Wait " + sec + "s");
                handler.postDelayed(this, 1000L);
            }
        };
        holder[0].run();
    }

    private static void setStatus(TextView view, String text, boolean error) {
        if (view == null) return;
        view.setText(text);
        view.setTextColor(Color.parseColor(error ? "#FF8D8D" : "#7A7F88"));
    }

    private static void shake(View view, Context context) {
        if (view == null) return;
        try {
            ObjectAnimator.ofFloat(view, "translationX",
                    0f, -dp(context, 8), dp(context, 8), -dp(context, 5), dp(context, 5), 0f)
                    .setDuration(260)
                    .start();
        } catch (Throwable ignored) {}
    }

    // Lime scale-up used for D-pad focus on TV.
    private static void attachFocusScale(final View view, final float scale) {
        view.setOnFocusChangeListener((v, hasFocus) ->
                v.animate().scaleX(hasFocus ? scale : 1f).scaleY(hasFocus ? scale : 1f).setDuration(120).start());
    }

    private static TextView createDigitKey(Context context, String text, boolean tv) {
        TextView key = new TextView(context);
        key.setText(text);
        key.setTextColor(Color.WHITE);
        key.setTextSize(tv ? 22f : 20f);
        key.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        key.setGravity(Gravity.CENTER);
        key.setBackground(keyBackground(context));
        key.setClickable(true);
        key.setFocusable(true);
        key.setContentDescription("PIN digit " + text);
        return key;
    }

    private static GridLayout.LayoutParams keypadCell(Context context, int keyHeightDp) {
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
        lp.width = 0;
        lp.height = dp(context, keyHeightDp);
        lp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
        lp.setMargins(dp(context, 4), dp(context, 4), dp(context, 4), dp(context, 4));
        return lp;
    }

    private static GradientDrawable roundedShape(Context context, int radiusDp, String fill, String stroke, int strokeDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(Color.parseColor(fill));
        d.setCornerRadius(dp(context, radiusDp));
        if (stroke != null) d.setStroke(dp(context, strokeDp), Color.parseColor(stroke));
        return d;
    }

    private static StateListDrawable keyBackground(Context context) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed, android.R.attr.state_focused}, roundedShape(context, 12, "#2E323D", "#D5EA32", 2));
        s.addState(new int[]{android.R.attr.state_focused}, roundedShape(context, 12, "#2A2D36", "#D5EA32", 2));
        s.addState(new int[]{android.R.attr.state_pressed}, roundedShape(context, 12, "#2E323D", "#3A3F4B", 1));
        s.addState(new int[]{}, roundedShape(context, 12, "#202229", "#252830", 1));
        return s;
    }

    private static StateListDrawable focusRing(Context context, int radiusDp) {
        StateListDrawable s = new StateListDrawable();
        GradientDrawable focused = new GradientDrawable();
        focused.setColor(Color.TRANSPARENT);
        focused.setCornerRadius(dp(context, radiusDp));
        focused.setStroke(dp(context, 2), Color.parseColor("#D5EA32"));
        s.addState(new int[]{android.R.attr.state_focused}, focused);
        s.addState(new int[]{}, new ColorDrawable(Color.TRANSPARENT));
        return s;
    }

    private static StateListDrawable circleBackground(Context context, String color) {
        GradientDrawable normal = new GradientDrawable();
        normal.setShape(GradientDrawable.OVAL);
        normal.setColor(Color.parseColor(color));

        GradientDrawable focused = new GradientDrawable();
        focused.setShape(GradientDrawable.OVAL);
        focused.setColor(Color.parseColor("#2A2D36"));
        focused.setStroke(dp(context, 2), Color.parseColor("#D5EA32"));

        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, focused);
        s.addState(new int[]{}, normal);
        return s;
    }

    private static GradientDrawable dotBackground(Context context, boolean filled) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(filled ? Color.parseColor("#D5EA32") : Color.TRANSPARENT);
        d.setStroke(dp(context, 2), filled ? Color.parseColor("#D5EA32") : Color.parseColor("#555A64"));
        return d;
    }

    private static StateListDrawable actionBackground(Context context, boolean primary) {
        String base = primary ? "#D5EA32" : "#202229";
        String pressed = primary ? "#C2D62A" : "#2A2D36";
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, roundedShape(context, 12, base, "#FFFFFF", 2));
        s.addState(new int[]{android.R.attr.state_pressed}, roundedShape(context, 12, pressed, null, 0));
        s.addState(new int[]{}, roundedShape(context, 12, base, null, 0));
        return s;
    }

    private static void updateDots(TextView[] dots, int count) {
        if (dots == null) return;
        for (int i = 0; i < dots.length; i++) {
            if (dots[i] != null) dots[i].setBackground(dotBackground(dots[i].getContext(), i < count));
        }
    }

    private static void setKeypadEnabled(ViewGroup group, boolean enabled) {
        if (group == null) return;
        group.setEnabled(enabled);
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            child.setEnabled(enabled);
            child.setAlpha(enabled ? 1f : 0.45f);
            if (child instanceof ViewGroup) setKeypadEnabled((ViewGroup) child, enabled);
        }
    }

    private static void performKeyHaptic(View view) {
        if (view == null) return;
        try { view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); } catch (Throwable ignored) {}
    }

    private static int extractRetrySeconds(String error) {
        String value = error != null ? error : "";
        Pattern[] patterns = new Pattern[]{
                Pattern.compile("retry_after_seconds\\D{0,12}(\\d{1,4})", Pattern.CASE_INSENSITIVE),
                Pattern.compile("retry\\D{0,12}(\\d{1,4})\\s*(?:s|sec|seconds)", Pattern.CASE_INSENSITIVE),
                Pattern.compile("wait\\D{0,12}(\\d{1,4})\\s*(?:s|sec|seconds)", Pattern.CASE_INSENSITIVE)
        };
        for (Pattern p : patterns) {
            Matcher m = p.matcher(value);
            if (m.find()) {
                try { return Math.max(1, Integer.parseInt(m.group(1))); } catch (Exception ignored) {}
            }
        }
        return 30;
    }

    private static String friendlySecurityError(String raw) {
        String v = raw != null ? raw.trim() : "";
        String u = v.toUpperCase(Locale.US);
        if (u.startsWith("PROFILE_PIN_INVALID")) return "Incorrect Streamix PIN. Try again.";
        if (u.startsWith("PROFILE_PIN_FORMAT_INVALID")) return "Use a 4 or 6 digit PIN.";
        if (u.startsWith("PROFILE_PIN_RATE_LIMITED")) return "Too many attempts. Wait a moment and try again.";
        if (u.startsWith("PROFILE_DEVICE_REQUIRED") || u.startsWith("PROFILE_DEVICE_MISMATCH")) {
            return "This device must sign in again before it can unlock this profile.";
        }
        if (u.startsWith("PROFILE_LOCKED")) return "Unlock this profile to continue.";
        if (v.isEmpty()) return "Unable to unlock this profile.";
        int colon = v.indexOf(':');
        return colon >= 0 && colon + 1 < v.length() ? v.substring(colon + 1).trim() : v;
    }

    public static boolean isProfileLockedError(String error) {
        return error != null && error.trim().toUpperCase(Locale.US).startsWith("PROFILE_LOCKED");
    }

    public static String friendlyContentError(String error) {
        if (error == null || error.trim().isEmpty()) return "Please try again.";
        String v = error.trim();
        String u = v.toUpperCase(Locale.US);
        if (u.startsWith("PROFILE_LOCKED")) return "Unlock this profile to continue.";
        if (u.startsWith("KIDS_CONTENT_RESTRICTED")) return "This title is not available for this Kids profile.";
        int colon = v.indexOf(':');
        if (colon > 0 && colon + 1 < v.length()) {
            String code = v.substring(0, colon).trim();
            if (code.matches("^[A-Z0-9_]+$")) {
                String message = v.substring(colon + 1).trim();
                if (!message.isEmpty()) return message;
            }
        }
        return v;
    }

    private static String safeProfileName(String name) {
        String clean = name != null ? name.trim() : "";
        return clean.isEmpty() ? "this profile" : clean;
    }

    private static boolean isTvDevice(Context context) {
        int type = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_TYPE_MASK;
        if (type == Configuration.UI_MODE_TYPE_TELEVISION) return true;
        try {
            UiModeManager manager = (UiModeManager) context.getSystemService(Context.UI_MODE_SERVICE);
            return manager != null && manager.getCurrentModeType() == Configuration.UI_MODE_TYPE_TELEVISION;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static boolean isActivityUsable(Activity activity) {
        return activity != null
                && !activity.isFinishing()
                && (Build.VERSION.SDK_INT < Build.VERSION_CODES.JELLY_BEAN_MR1 || !activity.isDestroyed());
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
