package org.mayweb.streamix.addon.ui;

import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import org.mayweb.streamix.R;
import org.mayweb.streamix.addon.transfer.TvAddonSync;

import java.util.ArrayList;

/**
 * "Send to TV" progress and result, as one bottom sheet.
 *
 * The phone asks the paired TV; the TV downloads and checks the add-ons and
 * then asks its viewer to accept. This sheet stays up while that happens and
 * then says plainly what the TV did: added, already had it, declined, or why
 * it could not be done and what to try next.
 */
final class TvSendSheet {

    interface Listener {
        /** The TV answered; this is its list afterwards. */
        void onTvSnapshot(TvAddonSync.Snapshot snapshot);

        /** The sheet failed in a way that says the TV state is unknown. */
        void onTvFailure(TvAddonSync.Failure failure);
    }

    private final AddonManagerActivity activity;
    private final ArrayList<String> urls;
    private final ArrayList<String> names;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());

    private Dialog dialog;
    private LinearLayout body;
    private boolean closed;

    TvSendSheet(
            AddonManagerActivity activity,
            ArrayList<String> urls,
            ArrayList<String> names,
            Listener listener) {

        this.activity = activity;
        this.urls = urls;
        this.names = names;
        this.listener = listener;
    }

    void show() {
        dialog = activity.bottomDialog();

        LinearLayout root = activity.dialogRoot();
        body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        root.addView(body);

        dialog.setContentView(root);
        dialog.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(android.content.DialogInterface ignored) {
                closed = true;
                main.removeCallbacksAndMessages(null);
            }
        });

        activity.showBottom(dialog);
        send();
    }

    // ---------------------------------------------------------------------

    private void send() {
        renderSending();

        TvAddonSync.send(activity, urls, new TvAddonSync.SendCallback() {
            @Override
            public void onApplied(int added, int updated, int failed, TvAddonSync.Snapshot after) {
                listener.onTvSnapshot(after);
                if (closed) return;

                int saved = added + updated;
                String title = "Added to " + after.tvName;

                String detail;
                if (urls.size() == 1 && names.size() == 1) {
                    detail = names.get(0) + " is ready on your TV.";
                } else {
                    detail = saved + (saved == 1 ? " add-on is" : " add-ons are")
                            + " ready on your TV.";
                }

                if (failed > 0) {
                    detail += " " + failed
                            + (failed == 1 ? " add-on was" : " add-ons were")
                            + " skipped because the TV could not verify "
                            + (failed == 1 ? "it." : "them.");
                }

                renderDone(title, detail, failed > 0);
            }

            @Override
            public void onUnchanged(TvAddonSync.Snapshot after) {
                listener.onTvSnapshot(after);
                if (closed) return;

                renderDone(
                        "Already on " + after.tvName,
                        urls.size() == 1
                                ? "Your TV already has this add-on."
                                : "Your TV already has these add-ons.",
                        false);
            }

            @Override
            public void onDeclined(TvAddonSync.Snapshot after) {
                listener.onTvSnapshot(after);
                if (closed) return;

                renderProblem(
                        "Not added",
                        "Someone on the TV chose Not now, so nothing changed.",
                        null);
            }

            @Override
            public void onFailure(TvAddonSync.Failure failure) {
                if (failure.kind != TvAddonSync.FailureKind.TIMED_OUT
                        && failure.kind != TvAddonSync.FailureKind.REJECTED) {
                    listener.onTvFailure(failure);
                }
                if (closed) return;

                renderProblem("Couldn't send to your TV", failure.message, failure);
            }
        });
    }

    // ---------------------------------------------------------------------
    // States
    // ---------------------------------------------------------------------

    private void renderSending() {
        body.removeAllViews();

        body.addView(header("Sending to " + TvAddonSync.tvName(activity)));

        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        ProgressBar spinner = new ProgressBar(activity);
        spinner.setIndeterminate(true);
        spinner.setIndeterminateTintList(ColorStateList.valueOf(AddonManagerActivity.ACCENT));
        row.addView(spinner, new LinearLayout.LayoutParams(activity.dp(26), activity.dp(26)));

        LinearLayout copy = new LinearLayout(activity);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.addView(activity.text(
                "Accept it on your TV",
                15, AddonManagerActivity.TEXT, true));
        copy.addView(activity.text(
                "A prompt is showing on the screen. Use your TV remote to choose Add to TV.",
                12.5f, AddonManagerActivity.MUTED, false));

        LinearLayout.LayoutParams copyParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        copyParams.leftMargin = activity.dp(14);
        row.addView(copy, copyParams);

        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        rowParams.topMargin = activity.dp(20);
        body.addView(row, rowParams);

        addNames();
    }

    private void renderDone(String title, String detail, boolean warning) {
        body.removeAllViews();
        body.addView(header(title));

        TextView message = activity.text(
                detail,
                14,
                warning ? AddonManagerActivity.WARN : AddonManagerActivity.VALUE,
                false);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = activity.dp(12);
        body.addView(message, params);

        // Nothing left to decide: close by itself, unless there is a warning
        // the person should get to read.
        if (!warning) {
            main.postDelayed(new Runnable() {
                @Override
                public void run() {
                    dismiss();
                }
            }, 1600L);
        } else {
            body.addView(buttons(button("Done", true, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    dismiss();
                }
            }), null));
        }
    }

    private void renderProblem(
            String title,
            String detail,
            final TvAddonSync.Failure failure) {

        body.removeAllViews();
        body.addView(header(title));

        TextView message = activity.text(detail, 14, AddonManagerActivity.VALUE, false);
        message.setLineSpacing(0, 1.1f);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = activity.dp(12);
        body.addView(message, params);

        TvAddonSync.FailureKind kind = failure == null ? null : failure.kind;

        View primary;
        View secondary;

        if (kind == TvAddonSync.FailureKind.NOT_PAIRED) {
            primary = button("Pair TV", true, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    dismiss();
                    activity.openRemoteTv();
                }
            });
            secondary = button("Use QR code", false, qrClick());

        } else if (kind == TvAddonSync.FailureKind.TV_OUTDATED) {
            primary = button("Use QR code", true, qrClick());
            secondary = button("Close", false, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    dismiss();
                }
            });

        } else if (failure == null) {
            // Declined on the TV: offering to ask again is the useful step.
            primary = button("Send again", true, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    send();
                }
            });
            secondary = button("Close", false, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    dismiss();
                }
            });

        } else {
            primary = button("Try again", true, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    send();
                }
            });
            secondary = button("Use QR code", false, qrClick());
        }

        body.addView(buttons(primary, secondary));
    }

    // ---------------------------------------------------------------------
    // Pieces
    // ---------------------------------------------------------------------

    private View header(String title) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        ImageView icon = new ImageView(activity);
        icon.setImageResource(R.drawable.ic_live_tv);
        icon.setColorFilter(AddonManagerActivity.ACCENT);
        row.addView(icon, new LinearLayout.LayoutParams(activity.dp(24), activity.dp(24)));

        TextView text = activity.text(title, 20, AddonManagerActivity.TEXT, true);
        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textParams.leftMargin = activity.dp(12);
        row.addView(text, textParams);

        return row;
    }

    private void addNames() {
        if (names.isEmpty()) return;

        StringBuilder list = new StringBuilder();
        int shown = Math.min(3, names.size());
        for (int i = 0; i < shown; i++) {
            if (i > 0) list.append("  \u2022  ");
            list.append(names.get(i));
        }
        if (names.size() > shown) {
            list.append("  \u2022  +").append(names.size() - shown).append(" more");
        }

        TextView chips = activity.text(list.toString(), 13, AddonManagerActivity.VALUE, false);
        chips.setPadding(activity.dp(12), activity.dp(9), activity.dp(12), activity.dp(9));
        chips.setBackground(activity.roundRect(AddonManagerActivity.CARD_ALT, 11, Color.TRANSPARENT));

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = activity.dp(18);
        body.addView(chips, params);
    }

    private TextView button(String label, boolean primary, View.OnClickListener click) {
        TextView button = activity.text(
                label,
                14,
                primary ? Color.rgb(20, 20, 20) : AddonManagerActivity.VALUE,
                true);
        button.setGravity(Gravity.CENTER);
        button.setClickable(true);
        button.setBackground(activity.roundRect(
                primary ? AddonManagerActivity.ACCENT : AddonManagerActivity.CARD_ALT,
                12,
                primary ? AddonManagerActivity.ACCENT : AddonManagerActivity.BORDER));
        button.setOnClickListener(click);
        return button;
    }

    private View buttons(View primary, View secondary) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);

        if (secondary != null) {
            row.addView(secondary, new LinearLayout.LayoutParams(0, activity.dp(50), 1f));
        }

        LinearLayout.LayoutParams primaryParams =
                new LinearLayout.LayoutParams(0, activity.dp(50), 1.2f);
        if (secondary != null) primaryParams.leftMargin = activity.dp(10);
        row.addView(primary, primaryParams);

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = activity.dp(20);
        row.setLayoutParams(params);
        return row;
    }

    private View.OnClickListener qrClick() {
        return new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dismiss();
                activity.openQrTransfer(urls);
            }
        };
    }

    private void dismiss() {
        if (dialog != null && dialog.isShowing()) {
            try {
                dialog.dismiss();
            } catch (Exception ignored) {
            }
        }
    }
}
