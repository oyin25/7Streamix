package org.mayweb.streamix.remote;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.mayweb.streamix.R;
import org.mayweb.streamix.addon.transfer.AddonTransferSession;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * TV prompt shown when a paired phone asks to add streaming add-ons.
 *
 * It lists what the TV itself downloaded and verified (not what the phone
 * claimed), marks each as new or an update, and nothing is saved unless the
 * viewer picks "Add to TV". Same look and D-pad behaviour as the engine
 * confirmation in {@link StreamixRemoteManager}.
 */
final class StreamixRemoteAddonConfirm {

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final long WAIT_SECONDS = 60L;
    private static final int MAX_ROWS = 5;

    private static final int ACCENT = Color.rgb(213, 234, 50);
    private static final int WARNING = Color.rgb(242, 190, 92);

    private static WeakReference<Dialog> activeDialog =
            new WeakReference<Dialog>(null);

    private StreamixRemoteAddonConfirm() {
    }

    /**
     * Blocks the calling (worker) thread until the viewer answers.
     *
     * @return one of the StreamixRemoteManager.ENGINE_CONFIRM_* values
     */
    static int request(
            final String phoneName,
            final AddonTransferSession.Plan plan) {

        final Activity activity = StreamixRemoteManager.getActiveTvActivity();

        if (!usable(activity)) {
            return StreamixRemoteManager.ENGINE_CONFIRM_UNAVAILABLE;
        }

        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicInteger decision =
                new AtomicInteger(StreamixRemoteManager.ENGINE_CONFIRM_DECLINED);
        final AtomicBoolean answered = new AtomicBoolean(false);

        MAIN.post(new Runnable() {
            @Override
            public void run() {
                show(activity, phoneName, plan, decision, answered, latch);
            }
        });

        try {
            boolean completed = latch.await(WAIT_SECONDS, TimeUnit.SECONDS);

            if (!completed) {
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        Dialog dialog = activeDialog.get();
                        if (dialog != null && dialog.isShowing()) {
                            try {
                                dialog.dismiss();
                            } catch (Throwable ignored) {
                            }
                        }
                    }
                });

                return StreamixRemoteManager.ENGINE_CONFIRM_TIMEOUT;
            }

            return decision.get();

        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return StreamixRemoteManager.ENGINE_CONFIRM_TIMEOUT;
        }
    }

    private static boolean usable(Activity activity) {
        return activity != null
                && !activity.isFinishing()
                && !(Build.VERSION.SDK_INT >= 17 && activity.isDestroyed());
    }

    private static void answer(
            AtomicInteger decision,
            AtomicBoolean answered,
            CountDownLatch latch,
            int value) {

        if (answered.compareAndSet(false, true)) {
            decision.set(value);
            latch.countDown();
        }
    }

    private static void show(
            final Activity activity,
            String phoneName,
            AddonTransferSession.Plan plan,
            final AtomicInteger decision,
            final AtomicBoolean answered,
            final CountDownLatch latch) {

        if (!usable(activity)) {
            answer(
                    decision,
                    answered,
                    latch,
                    StreamixRemoteManager.ENGINE_CONFIRM_UNAVAILABLE
            );
            return;
        }

        Dialog previous = activeDialog.get();
        if (previous != null && previous.isShowing()) {
            try {
                previous.dismiss();
            } catch (Throwable ignored) {
            }
        }

        final Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(false);

        // Only what would actually change.
        ArrayList<AddonTransferSession.PlanItem> pending =
                new ArrayList<AddonTransferSession.PlanItem>();
        for (AddonTransferSession.PlanItem item : plan.items) {
            if (item.kind != AddonTransferSession.KIND_SAME) pending.add(item);
        }

        boolean single = pending.size() == 1;

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(
                dp(activity, 28), dp(activity, 26),
                dp(activity, 28), dp(activity, 26));
        root.setBackground(StreamixRemoteManager.roundedBackground(
                Color.rgb(18, 18, 23),
                Color.rgb(49, 49, 58),
                dp(activity, 20)));

        ImageView icon = new ImageView(activity);
        icon.setImageResource(R.drawable.ic_settings_addons);
        icon.setColorFilter(ACCENT);
        icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        LinearLayout.LayoutParams iconParams =
                new LinearLayout.LayoutParams(dp(activity, 50), dp(activity, 50));
        iconParams.gravity = Gravity.CENTER_HORIZONTAL;
        root.addView(icon, iconParams);

        TextView title = new TextView(activity);
        title.setText(
                single
                        ? "Add \u201C" + displayName(pending.get(0)) + "\u201D?"
                        : "Add " + pending.size() + " streaming add-ons?");
        title.setTextColor(Color.WHITE);
        title.setTextSize(22f);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams titleParams = matchWrap();
        titleParams.topMargin = dp(activity, 14);
        root.addView(title, titleParams);

        TextView body = new TextView(activity);
        body.setText(
                phoneName
                        + " wants to add "
                        + (single ? "this provider" : "these providers")
                        + " to this TV.");
        body.setTextColor(Color.rgb(190, 190, 198));
        body.setTextSize(15f);
        body.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams bodyParams = matchWrap();
        bodyParams.topMargin = dp(activity, 10);
        root.addView(body, bodyParams);

        LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams listParams = matchWrap();
        listParams.topMargin = dp(activity, 18);
        root.addView(list, listParams);

        int shown = Math.min(MAX_ROWS, pending.size());
        for (int i = 0; i < shown; i++) {
            LinearLayout.LayoutParams rowParams = matchWrap();
            if (i > 0) rowParams.topMargin = dp(activity, 8);
            list.addView(buildRow(activity, pending.get(i)), rowParams);
        }

        if (pending.size() > shown) {
            TextView more = new TextView(activity);
            more.setText("and " + (pending.size() - shown) + " more");
            more.setTextColor(Color.rgb(150, 150, 160));
            more.setTextSize(13f);
            more.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams moreParams = matchWrap();
            moreParams.topMargin = dp(activity, 8);
            list.addView(more, moreParams);
        }

        if (plan.failed > 0) {
            TextView skipped = new TextView(activity);
            skipped.setText(
                    plan.failed == 1
                            ? "1 add-on could not be verified and was skipped."
                            : plan.failed + " add-ons could not be verified and were skipped.");
            skipped.setTextColor(WARNING);
            skipped.setTextSize(13f);
            skipped.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams skippedParams = matchWrap();
            skippedParams.topMargin = dp(activity, 12);
            root.addView(skipped, skippedParams);
        }

        TextView note = new TextView(activity);
        note.setText("Add-ons find playback sources for what you watch. Only accept providers you trust.");
        note.setTextColor(Color.rgb(125, 125, 134));
        note.setTextSize(12.5f);
        note.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams noteParams = matchWrap();
        noteParams.topMargin = dp(activity, 14);
        root.addView(note, noteParams);

        LinearLayout actions = new LinearLayout(activity);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER);

        final TextView no = StreamixRemoteManager.engineDialogButton(
                activity, "Not now", false);
        final TextView yes = StreamixRemoteManager.engineDialogButton(
                activity,
                single ? "Add to TV" : "Add " + pending.size() + " to TV",
                true);

        LinearLayout.LayoutParams noParams =
                new LinearLayout.LayoutParams(0, dp(activity, 52), 1f);
        LinearLayout.LayoutParams yesParams =
                new LinearLayout.LayoutParams(0, dp(activity, 52), 1.3f);
        yesParams.leftMargin = dp(activity, 12);
        actions.addView(no, noParams);
        actions.addView(yes, yesParams);

        LinearLayout.LayoutParams actionsParams = matchWrap();
        actionsParams.topMargin = dp(activity, 22);
        root.addView(actions, actionsParams);

        // D-pad: wire left/right explicitly. Focus guessing inside a dialog
        // built in code is unreliable on several Android TV firmwares.
        no.setOnKeyListener(new View.OnKeyListener() {
            @Override
            public boolean onKey(View v, int keyCode, KeyEvent event) {
                if (event == null || event.getAction() != KeyEvent.ACTION_DOWN) {
                    return false;
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    yes.requestFocus();
                    return true;
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                        || keyCode == KeyEvent.KEYCODE_ENTER) {
                    v.performClick();
                    return true;
                }
                return false;
            }
        });

        yes.setOnKeyListener(new View.OnKeyListener() {
            @Override
            public boolean onKey(View v, int keyCode, KeyEvent event) {
                if (event == null || event.getAction() != KeyEvent.ACTION_DOWN) {
                    return false;
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                    no.requestFocus();
                    return true;
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                        || keyCode == KeyEvent.KEYCODE_ENTER) {
                    v.performClick();
                    return true;
                }
                return false;
            }
        });

        no.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                answer(decision, answered, latch,
                        StreamixRemoteManager.ENGINE_CONFIRM_DECLINED);
                if (dialog.isShowing()) dialog.dismiss();
            }
        });

        yes.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                answer(decision, answered, latch,
                        StreamixRemoteManager.ENGINE_CONFIRM_ACCEPTED);
                if (dialog.isShowing()) dialog.dismiss();
            }
        });

        dialog.setOnKeyListener(new DialogInterface.OnKeyListener() {
            @Override
            public boolean onKey(DialogInterface ignored, int keyCode, KeyEvent event) {
                if (event == null || event.getAction() != KeyEvent.ACTION_DOWN) {
                    return false;
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                    no.requestFocus();
                    return true;
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                        || keyCode == KeyEvent.KEYCODE_DPAD_UP
                        || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    yes.requestFocus();
                    return true;
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                        || keyCode == KeyEvent.KEYCODE_ENTER) {
                    if (no.hasFocus()) no.performClick();
                    else yes.performClick();
                    return true;
                }
                return false;
            }
        });

        // Back / outside dismissal counts as "Not now".
        dialog.setOnCancelListener(new DialogInterface.OnCancelListener() {
            @Override
            public void onCancel(DialogInterface ignored) {
                answer(decision, answered, latch,
                        StreamixRemoteManager.ENGINE_CONFIRM_DECLINED);
            }
        });

        dialog.setContentView(root);
        dialog.show();
        activeDialog = new WeakReference<Dialog>(dialog);

        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);

            WindowManager.LayoutParams params = window.getAttributes();
            params.width = Math.min(
                    activity.getResources().getDisplayMetrics().widthPixels
                            - dp(activity, 100),
                    dp(activity, 650));
            params.height = WindowManager.LayoutParams.WRAP_CONTENT;
            params.gravity = Gravity.CENTER;
            params.dimAmount = 0.78f;
            window.setAttributes(params);
        }

        // requestFocus() right at show() is unreliable on some TV firmwares.
        yes.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (dialog.isShowing() && yes.isEnabled()) {
                    yes.requestFocus();
                }
            }
        }, 120L);
    }

    private static View buildRow(
            Context context,
            AddonTransferSession.PlanItem item) {

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(
                dp(context, 16), dp(context, 11),
                dp(context, 14), dp(context, 11));
        row.setBackground(StreamixRemoteManager.roundedBackground(
                Color.rgb(26, 26, 32),
                Color.rgb(44, 44, 52),
                dp(context, 12)));

        LinearLayout copy = new LinearLayout(context);
        copy.setOrientation(LinearLayout.VERTICAL);

        TextView name = new TextView(context);
        name.setText(displayName(item));
        name.setTextColor(Color.WHITE);
        name.setTextSize(16f);
        name.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        copy.addView(name);

        StringBuilder sub = new StringBuilder();
        if (!item.version.isEmpty()) sub.append("Version ").append(item.version);
        if (!item.host.isEmpty()) {
            if (sub.length() > 0) sub.append("  \u2022  ");
            sub.append(item.host);
        }
        if (!item.enabled) {
            if (sub.length() > 0) sub.append("  \u2022  ");
            sub.append("added turned off");
        }

        if (sub.length() > 0) {
            TextView meta = new TextView(context);
            meta.setText(sub.toString());
            meta.setTextColor(Color.rgb(140, 140, 150));
            meta.setTextSize(12.5f);
            meta.setSingleLine(true);
            meta.setEllipsize(TextUtils.TruncateAt.END);
            copy.addView(meta);
        }

        row.addView(copy, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        boolean isNew = item.kind == AddonTransferSession.KIND_NEW;

        TextView tag = new TextView(context);
        tag.setText(isNew ? "NEW" : "UPDATE");
        tag.setTextSize(11f);
        tag.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        tag.setLetterSpacing(0.08f);
        tag.setTextColor(isNew ? Color.rgb(20, 20, 20) : Color.rgb(210, 210, 218));
        tag.setPadding(
                dp(context, 9), dp(context, 4),
                dp(context, 9), dp(context, 4));
        tag.setBackground(StreamixRemoteManager.roundedBackground(
                isNew ? ACCENT : Color.rgb(52, 52, 62),
                isNew ? ACCENT : Color.rgb(70, 70, 82),
                dp(context, 7)));

        LinearLayout.LayoutParams tagParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        tagParams.leftMargin = dp(context, 12);
        row.addView(tag, tagParams);

        return row;
    }

    private static String displayName(AddonTransferSession.PlanItem item) {
        return item.name.isEmpty() ? "Streaming add-on" : item.name;
    }

    private static LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private static int dp(Context context, float value) {
        return StreamixRemoteManager.dp(context, value);
    }
}
