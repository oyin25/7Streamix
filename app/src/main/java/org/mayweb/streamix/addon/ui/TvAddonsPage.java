package org.mayweb.streamix.addon.ui;

import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;
import org.mayweb.streamix.R;
import org.mayweb.streamix.addon.AddonStore;
import org.mayweb.streamix.addon.transfer.AddonTransferSession;
import org.mayweb.streamix.addon.transfer.TvAddonSync;

import java.util.ArrayList;

/**
 * "Add-ons on your TV": exactly what the TV says it has installed right now.
 *
 * Nothing on this page comes from memory. It asks the TV when it opens, again
 * every few seconds while it is visible, and after every change. If the TV
 * stops answering, the list is replaced by an explanation instead of showing
 * add-ons that may no longer exist there.
 */
final class TvAddonsPage {

    private static final long POLL_MS = 8000L;

    private final AddonManagerActivity activity;
    private final Handler main = new Handler(Looper.getMainLooper());

    private final LinearLayout root;
    private final LinearLayout content;
    private final TextView subtitle;

    private TvAddonSync.Snapshot snapshot;
    private TvAddonSync.Failure failure;
    private boolean loading;
    private boolean busy;
    private boolean visible;
    private int requestId;

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            if (!visible) return;
            if (!busy) refresh(false);
            main.postDelayed(this, POLL_MS);
        }
    };

    TvAddonsPage(AddonManagerActivity activity) {
        this.activity = activity;

        root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(AddonManagerActivity.BG);
        root.setFitsSystemWindows(true);
        root.setClickable(true); // swallow touches meant for the page below

        // ---- header ----
        LinearLayout header = new LinearLayout(activity);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setPadding(activity.dp(8), 0, activity.dp(8), 0);

        FrameLayout backTouch = new FrameLayout(activity);
        ImageView back = new ImageView(activity);
        back.setImageResource(R.drawable.ic_settings_back);
        back.setColorFilter(Color.WHITE);
        back.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        back.setContentDescription("Back");
        backTouch.addView(back, new FrameLayout.LayoutParams(
                activity.dp(25), activity.dp(25), Gravity.CENTER));
        backTouch.setClickable(true);
        backTouch.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                activity.closeTvPage();
            }
        });
        header.addView(backTouch, new LinearLayout.LayoutParams(
                activity.dp(48), activity.dp(56)));

        LinearLayout titleBox = new LinearLayout(activity);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        titleBox.addView(activity.text(
                "Add-ons on your TV", 21, AddonManagerActivity.TEXT, true));
        subtitle = activity.text(
                "Asking your TV\u2026", 12.5f, AddonManagerActivity.MUTED, false);
        titleBox.addView(subtitle);
        header.addView(titleBox, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        FrameLayout refreshTouch = new FrameLayout(activity);
        ImageView refresh = new ImageView(activity);
        refresh.setImageResource(R.drawable.ic_sport_refresh);
        refresh.setColorFilter(AddonManagerActivity.VALUE);
        refresh.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        refresh.setContentDescription("Refresh");
        refreshTouch.addView(refresh, new FrameLayout.LayoutParams(
                activity.dp(22), activity.dp(22), Gravity.CENTER));
        refreshTouch.setClickable(true);
        refreshTouch.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                refresh(true);
            }
        });
        header.addView(refreshTouch, new LinearLayout.LayoutParams(
                activity.dp(48), activity.dp(56)));

        root.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, activity.dp(64)));

        // ---- body ----
        ScrollView scroll = new ScrollView(activity);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);

        content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(activity.dp(14), activity.dp(10), activity.dp(14), activity.dp(40));
        scroll.addView(content);

        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        render();
    }

    View getView() {
        return root;
    }

    // ---------------------------------------------------------------------
    // Lifecycle
    // ---------------------------------------------------------------------

    void onShown() {
        visible = true;
        refresh(true);
        main.removeCallbacks(poll);
        main.postDelayed(poll, POLL_MS);
    }

    void onHidden() {
        visible = false;
        requestId++;
        main.removeCallbacksAndMessages(null);
    }

    /** The phone's own list changed (installed, updated, removed). */
    void onLocalAddonsChanged() {
        if (visible) render();
    }

    // ---------------------------------------------------------------------
    // Data
    // ---------------------------------------------------------------------

    private void refresh(boolean showProgress) {
        final int id = ++requestId;

        if (showProgress) {
            loading = true;
            render();
        }

        TvAddonSync.fetch(activity, new TvAddonSync.FetchCallback() {
            @Override
            public void onSuccess(TvAddonSync.Snapshot fresh) {
                if (id != requestId || !visible) return;

                loading = false;
                snapshot = fresh;
                failure = null;
                activity.onTvSnapshot(fresh);
                render();
            }

            @Override
            public void onFailure(TvAddonSync.Failure problem) {
                if (id != requestId || !visible) return;

                // Cannot confirm what the TV has, so show nothing about it.
                loading = false;
                snapshot = null;
                failure = problem;
                activity.onTvFailure(problem);
                render();
            }
        });
    }

    private void applySnapshot(TvAddonSync.Snapshot after) {
        busy = false;
        loading = false;
        snapshot = after;
        failure = null;
        activity.onTvSnapshot(after);
        render();
    }

    private void changeFailed(TvAddonSync.Failure problem) {
        busy = false;
        Toast.makeText(activity, problem.message, Toast.LENGTH_LONG).show();

        // The TV may have changed since the list was drawn. Ask again.
        refresh(false);
    }

    // ---------------------------------------------------------------------
    // Rendering
    // ---------------------------------------------------------------------

    private void render() {
        content.removeAllViews();

        String tvName = TvAddonSync.tvName(activity);

        if (snapshot == null) {
            subtitle.setText(loading ? "Asking " + tvName + "\u2026" : tvName);

            if (loading) {
                content.addView(message(
                        "Checking what is installed on " + tvName + "\u2026",
                        AddonManagerActivity.VALUE));
            } else if (failure != null) {
                content.addView(problemCard(failure));
            }
            return;
        }

        int count = snapshot.addons.size();
        subtitle.setText(
                tvName + " \u2022 " + count
                        + (count == 1 ? " add-on" : " add-ons"));

        // ---- on the TV ----
        content.addView(section("ON " + tvName.toUpperCase(), count, null, null));

        if (snapshot.addons.isEmpty()) {
            content.addView(message(
                    "No streaming add-ons on your TV yet. Send some from this phone below.",
                    AddonManagerActivity.VALUE));
        }

        JSONArray phone = AddonStore.getAll(activity);

        for (TvAddonSync.TvAddon addon : snapshot.addons) {
            content.addView(tvAddonCard(addon, phoneEntryFor(phone, addon)));
        }

        // ---- on the phone but not the TV ----
        final ArrayList<String> missingUrls = new ArrayList<String>();
        final ArrayList<JSONObject> missing = new ArrayList<JSONObject>();

        for (int i = 0; i < phone.length(); i++) {
            JSONObject entry = phone.optJSONObject(i);
            if (entry == null || entry.optJSONObject("manifest") == null) continue;

            if (snapshot.findFor(entry) == null) {
                missing.add(entry);
                missingUrls.add(entry.optString("manifestUrl", "").trim());
            }
        }

        if (!missing.isEmpty()) {
            content.addView(section(
                    "ON THIS PHONE, NOT ON TV",
                    missing.size(),
                    missing.size() > 1 ? "Send all" : null,
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            activity.startTransfer(missingUrls);
                        }
                    }));

            for (JSONObject entry : missing) {
                content.addView(phoneOnlyCard(entry));
            }
        }
    }

    private JSONObject phoneEntryFor(JSONArray phone, TvAddonSync.TvAddon addon) {
        for (int i = 0; i < phone.length(); i++) {
            JSONObject entry = phone.optJSONObject(i);
            if (entry == null) continue;

            TvAddonSync.TvAddon found = snapshot.findFor(entry);
            if (found != null && found.urlKey.equals(addon.urlKey)) {
                return entry;
            }
        }
        return null;
    }

    private View tvAddonCard(final TvAddonSync.TvAddon addon, final JSONObject phoneEntry) {
        LinearLayout card = card();

        LinearLayout top = new LinearLayout(activity);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        top.addView(iconShell(addon.enabled), new LinearLayout.LayoutParams(
                activity.dp(46), activity.dp(46)));

        LinearLayout copy = new LinearLayout(activity);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.addView(activity.text(addon.displayName(), 17, AddonManagerActivity.TEXT, true));

        StringBuilder meta = new StringBuilder();
        if (!addon.version.isEmpty()) meta.append("Version ").append(addon.version);
        if (!addon.host.isEmpty()) {
            if (meta.length() > 0) meta.append(" \u2022 ");
            meta.append(addon.host);
        }
        TextView metaView = activity.text(meta.toString(), 11.5f, AddonManagerActivity.MUTED, false);
        metaView.setSingleLine(true);
        metaView.setEllipsize(TextUtils.TruncateAt.END);
        copy.addView(metaView);

        LinearLayout.LayoutParams copyParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        copyParams.leftMargin = activity.dp(12);
        top.addView(copy, copyParams);

        Switch toggle = new Switch(activity);
        toggle.setShowText(false);
        toggle.setChecked(addon.enabled);
        toggle.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton button, boolean isChecked) {
                if (!button.isPressed() || busy) return;

                busy = true;
                TvAddonSync.setEnabled(activity, addon, isChecked, new TvAddonSync.ChangeCallback() {
                    @Override
                    public void onDone(TvAddonSync.Snapshot after) {
                        applySnapshot(after);
                    }

                    @Override
                    public void onFailure(TvAddonSync.Failure problem) {
                        changeFailed(problem);
                    }
                });
            }
        });
        top.addView(toggle);
        card.addView(top);

        // ---- where else it lives ----
        LinearLayout tags = new LinearLayout(activity);
        tags.setOrientation(LinearLayout.HORIZONTAL);
        tags.setGravity(Gravity.CENTER_VERTICAL);

        boolean differs = false;
        if (phoneEntry == null) {
            tags.addView(tag("Only on your TV", AddonManagerActivity.MUTED));
        } else {
            differs = snapshot.match(phoneEntry) == TvAddonSync.Match.ON_TV_DIFFERENT;
            tags.addView(tag(
                    differs ? "Different version on this phone" : "Also on this phone",
                    differs ? AddonManagerActivity.WARN : AddonManagerActivity.SUCCESS));
        }
        if (!addon.enabled) {
            tags.addView(tag("Turned off", AddonManagerActivity.MUTED));
        }

        LinearLayout.LayoutParams tagsParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        tagsParams.topMargin = activity.dp(12);
        card.addView(tags, tagsParams);

        // ---- actions ----
        LinearLayout actions = new LinearLayout(activity);
        actions.setOrientation(LinearLayout.HORIZONTAL);

        if (differs && phoneEntry != null) {
            final String url = phoneEntry.optString("manifestUrl", "").trim();

            LinearLayout update = activity.smallAction(R.drawable.ic_settings_edit, "Update on TV");
            update.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    ArrayList<String> one = new ArrayList<String>();
                    one.add(url);
                    activity.startTransfer(one);
                }
            });
            actions.addView(update, new LinearLayout.LayoutParams(0, activity.dp(46), 1f));
        }

        LinearLayout remove = activity.smallAction(R.drawable.ic_settings_delete, "Remove from TV");
        TextView removeText = (TextView) remove.getTag();
        if (removeText != null) removeText.setTextColor(AddonManagerActivity.DANGER);
        remove.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmRemove(addon);
            }
        });

        LinearLayout.LayoutParams removeParams =
                new LinearLayout.LayoutParams(0, activity.dp(46), 1f);
        if (actions.getChildCount() > 0) removeParams.leftMargin = activity.dp(8);
        actions.addView(remove, removeParams);

        LinearLayout.LayoutParams actionsParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, activity.dp(46));
        actionsParams.topMargin = activity.dp(12);
        card.addView(actions, actionsParams);

        return wrapCard(card);
    }

    private View phoneOnlyCard(final JSONObject entry) {
        JSONObject manifest = entry.optJSONObject("manifest");
        String name = manifest == null ? "" : manifest.optString("name", "").trim();
        String version = manifest == null ? "" : manifest.optString("version", "").trim();
        final String url = entry.optString("manifestUrl", "").trim();

        LinearLayout card = card();

        LinearLayout top = new LinearLayout(activity);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        top.addView(iconShell(false), new LinearLayout.LayoutParams(
                activity.dp(46), activity.dp(46)));

        LinearLayout copy = new LinearLayout(activity);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.addView(activity.text(
                name.isEmpty() ? "Streaming add-on" : name,
                17, AddonManagerActivity.TEXT, true));
        copy.addView(activity.text(
                (version.isEmpty() ? "" : "Version " + version + " \u2022 ")
                        + activity.hostFromUrl(url),
                11.5f, AddonManagerActivity.MUTED, false));

        LinearLayout.LayoutParams copyParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        copyParams.leftMargin = activity.dp(12);
        top.addView(copy, copyParams);

        TextView send = activity.text("Send", 13, Color.rgb(20, 20, 20), true);
        send.setGravity(Gravity.CENTER);
        send.setPadding(activity.dp(16), activity.dp(9), activity.dp(16), activity.dp(9));
        send.setBackground(activity.roundRect(
                AddonManagerActivity.ACCENT, 10, AddonManagerActivity.ACCENT));
        send.setClickable(true);
        send.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ArrayList<String> one = new ArrayList<String>();
                one.add(url);
                activity.startTransfer(one);
            }
        });
        top.addView(send);

        card.addView(top);
        return wrapCard(card);
    }

    private void confirmRemove(final TvAddonSync.TvAddon addon) {
        activity.showConfirmSheet(
                "Remove " + addon.displayName() + " from your TV?",
                "It stops working on the TV. Your phone keeps its own copy, and you can send it again any time.",
                "Remove from TV",
                true,
                new Runnable() {
                    @Override
                    public void run() {
                        busy = true;

                        TvAddonSync.remove(activity, addon, new TvAddonSync.ChangeCallback() {
                            @Override
                            public void onDone(TvAddonSync.Snapshot after) {
                                applySnapshot(after);
                                Toast.makeText(
                                        activity,
                                        addon.displayName() + " removed from your TV.",
                                        Toast.LENGTH_SHORT).show();
                            }

                            @Override
                            public void onFailure(TvAddonSync.Failure problem) {
                                changeFailed(problem);
                            }
                        });
                    }
                });
    }

    // ---------------------------------------------------------------------
    // Pieces
    // ---------------------------------------------------------------------

    private View problemCard(final TvAddonSync.Failure problem) {
        LinearLayout card = card();

        card.addView(activity.text(
                titleFor(problem), 17, AddonManagerActivity.TEXT, true));

        TextView detail = activity.text(problem.message, 13.5f, AddonManagerActivity.VALUE, false);
        detail.setLineSpacing(0, 1.1f);
        LinearLayout.LayoutParams detailParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        detailParams.topMargin = activity.dp(8);
        card.addView(detail, detailParams);

        boolean pair = problem.kind == TvAddonSync.FailureKind.NOT_PAIRED;

        LinearLayout action = activity.smallAction(
                pair ? R.drawable.ic_live_tv : R.drawable.ic_sport_refresh,
                pair ? "Pair TV" : "Try again");
        action.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (problem.kind == TvAddonSync.FailureKind.NOT_PAIRED) {
                    activity.openRemoteTv();
                } else {
                    refresh(true);
                }
            }
        });
        LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, activity.dp(46));
        actionParams.topMargin = activity.dp(14);
        card.addView(action, actionParams);

        return wrapCard(card);
    }

    private String titleFor(TvAddonSync.Failure problem) {
        switch (problem.kind) {
            case NOT_PAIRED:
                return "TV not paired";
            case TV_NOT_READY:
                return "Open Streamix on your TV";
            case TV_OUTDATED:
                return "Your TV needs an update";
            case OFFLINE:
                return "Can't reach your TV";
            default:
                return "Couldn't load your TV's add-ons";
        }
    }

    private View section(
            String label,
            int count,
            String actionLabel,
            View.OnClickListener action) {

        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(activity.dp(4), 0, 0, 0);

        TextView text = activity.text(
                label + "  \u2022  " + count, 12.5f, AddonManagerActivity.MUTED, true);
        text.setSingleLine(true);
        text.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(text, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (actionLabel != null && action != null) {
            TextView button = activity.text(actionLabel, 13, AddonManagerActivity.ACCENT, true);
            button.setPadding(activity.dp(10), activity.dp(8), activity.dp(10), activity.dp(8));
            button.setClickable(true);
            button.setOnClickListener(action);
            row.addView(button);
        }

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, activity.dp(48));
        params.topMargin = activity.dp(8);
        row.setLayoutParams(params);
        return row;
    }

    private View message(String text, int color) {
        TextView view = activity.text(text, 14, color, false);
        view.setLineSpacing(0, 1.1f);
        view.setPadding(activity.dp(18), activity.dp(18), activity.dp(18), activity.dp(18));
        view.setBackground(activity.roundRect(
                AddonManagerActivity.CARD, 16, AddonManagerActivity.BORDER));

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = activity.dp(12);
        view.setLayoutParams(params);
        return view;
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(activity.dp(16), activity.dp(16), activity.dp(16), activity.dp(14));
        card.setBackground(activity.roundRect(
                AddonManagerActivity.CARD, 16, AddonManagerActivity.BORDER));
        return card;
    }

    private View wrapCard(LinearLayout card) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = activity.dp(12);
        card.setLayoutParams(params);
        return card;
    }

    private View iconShell(boolean enabled) {
        FrameLayout shell = new FrameLayout(activity);
        shell.setBackground(activity.roundRect(
                AddonManagerActivity.CARD_ALT, 12, AddonManagerActivity.BORDER));

        ImageView icon = new ImageView(activity);
        icon.setImageResource(R.drawable.ic_settings_addons);
        icon.setColorFilter(enabled ? AddonManagerActivity.ACCENT : AddonManagerActivity.MUTED);
        icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        shell.addView(icon, new FrameLayout.LayoutParams(
                activity.dp(24), activity.dp(24), Gravity.CENTER));
        return shell;
    }

    private View tag(String label, int color) {
        TextView tag = activity.text(label, 11.5f, color, true);
        tag.setPadding(activity.dp(9), activity.dp(4), activity.dp(9), activity.dp(4));
        tag.setBackground(activity.roundRect(
                AddonManagerActivity.CARD_ALT, 8, Color.TRANSPARENT));

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        params.rightMargin = activity.dp(8);
        tag.setLayoutParams(params);
        return tag;
    }
}
