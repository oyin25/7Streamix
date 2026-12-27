package org.mayweb.streamix.addon.ui;

import android.app.Dialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONArray;
import org.json.JSONObject;
import org.mayweb.streamix.R;
import org.mayweb.streamix.PairTvActivity;
import org.mayweb.streamix.addon.AddonStore;
import org.mayweb.streamix.addon.transfer.AddonTransferSession;
import org.mayweb.streamix.addon.transfer.TvAddonSync;
import org.mayweb.streamix.remote.StreamixRemoteManager;

import java.util.ArrayList;

public class AddonManagerActivity extends AppCompatActivity {

    static final int BG = Color.rgb(7, 7, 10);
    static final int CARD = Color.rgb(17, 17, 22);
    static final int CARD_ALT = Color.rgb(23, 23, 29);
    static final int BORDER = Color.rgb(31, 31, 38);
    static final int TEXT = Color.rgb(244, 244, 246);
    static final int VALUE = Color.rgb(185, 185, 193);
    static final int MUTED = Color.rgb(125, 125, 134);
    static final int ACCENT = Color.rgb(213, 234, 50);
    static final int DANGER = Color.rgb(241, 98, 104);
    static final int SUCCESS = Color.rgb(96, 205, 135);
    static final int WARN = Color.rgb(242, 190, 92);

    private LinearLayout addonContainer;
    private TextView installedCount;

    // ---- paired TV (phone only) ----
    // The TV is the source of truth. These fields only hold the TV's most
    // recent answer; they are dropped as soon as the TV cannot be reached.
    private boolean tvDevice;
    private TvAddonSync.Snapshot tvSnapshot;
    private TvAddonSync.Failure tvFailure;
    private boolean tvChecking;
    private int tvRequestId;
    private LinearLayout tvCardHost;
    private FrameLayout pageHost;
    private TvAddonsPage tvPage;

    /** Keeps this screen right when add-ons change from anywhere. */
    private final AddonStore.ChangeListener storeListener = new AddonStore.ChangeListener() {
        @Override
        public void onAddonsChanged() {
            if (gone()) return;
            renderAddons();
            renderTvCard();
            if (tvPage != null) tvPage.onLocalAddonsChanged();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        tvDevice = AddonTransferTvDialog.isTvDevice(this);
        setContentView(buildPage());
    }

    @Override
    protected void onResume() {
        super.onResume();

        AddonStore.addChangeListener(storeListener);

        // On a TV this screen can host the "accept add-ons?" prompt too.
        if (tvDevice) StreamixRemoteManager.registerTvUiHost(this);

        renderAddons();
        renderTvCard();
        refreshTv();

        if (tvPage != null) tvPage.onShown();
    }

    @Override
    protected void onPause() {
        AddonStore.removeChangeListener(storeListener);

        if (tvDevice) StreamixRemoteManager.unregisterTvUiHost(this);
        if (tvPage != null) tvPage.onHidden();

        super.onPause();
    }

    private View buildPage() {
        pageHost = new FrameLayout(this);
        pageHost.setBackgroundColor(BG);
        pageHost.addView(buildMainPage(), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        return pageHost;
    }

    private View buildMainPage() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setFitsSystemWindows(true);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setPadding(dp(8), 0, dp(16), 0);

        FrameLayout backTouch = new FrameLayout(this);
        ImageView back = new ImageView(this);
        back.setImageResource(R.drawable.ic_settings_back);
        back.setColorFilter(Color.WHITE);
        back.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        back.setContentDescription("Back");
        backTouch.addView(back, new FrameLayout.LayoutParams(dp(25), dp(25), Gravity.CENTER));
        backTouch.setClickable(true);
        backTouch.setOnClickListener(v -> finish());
        header.addView(backTouch, new LinearLayout.LayoutParams(dp(48), dp(56)));

        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        TextView title = text("Streaming Add-ons", 23, TEXT, true);
        installedCount = text("Checking providers…", 12.5f, MUTED, false);
        titleBox.addView(title);
        titleBox.addView(installedCount);
        header.addView(titleBox, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(header, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(64)));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(14), dp(10), dp(14), dp(40));

        TextView intro = text(
                "Add-ons discover playback sources. Keep several providers installed and enable only the ones you trust.",
                14, VALUE, false
        );
        intro.setLineSpacing(0, 1.12f);
        content.addView(intro);

        LinearLayout addCard = actionCard(
                R.drawable.ic_settings_add,
                "Add streaming add-on",
                "Paste a Stremio manifest or open a stremio:// install link.",
                ACCENT
        );
        addCard.setOnClickListener(v -> showAddDialog());
        LinearLayout.LayoutParams addParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        addParams.topMargin = dp(20);
        content.addView(addCard, addParams);

        tvCardHost = new LinearLayout(this);
        tvCardHost.setOrientation(LinearLayout.VERTICAL);

        LinearLayout.LayoutParams transferParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        transferParams.topMargin = dp(10);
        content.addView(tvCardHost, transferParams);
        renderTvCard();

        LinearLayout section = sectionHeader();
        content.addView(section);

        addonContainer = new LinearLayout(this);
        addonContainer.setOrientation(LinearLayout.VERTICAL);
        content.addView(addonContainer);

        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return root;
    }

    private void handleAddonTransfer() {
        if (AddonTransferTvDialog.isTvDevice(this)) {
            AddonTransferTvDialog.show(
                    this,
                    new AddonTransferTvDialog.Listener() {
                        @Override
                        public void onTransferComplete(int added, int updated, int failed) {
                            renderAddons();
                            Toast.makeText(
                                    AddonManagerActivity.this,
                                    "TV add-ons updated.",
                                    Toast.LENGTH_SHORT
                            ).show();
                        }

                        @Override
                        public void onCancelled() {
                        }
                    }
            );
            return;
        }

        openQrTransfer(null);
    }


    private LinearLayout sectionHeader() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(4), 0, 0, 0);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(48)
        );
        p.topMargin = dp(16);
        row.setLayoutParams(p);

        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_settings_addons);
        icon.setColorFilter(MUTED);
        row.addView(icon, new LinearLayout.LayoutParams(dp(18), dp(18)));

        TextView label = text("INSTALLED PROVIDERS", 12.5f, MUTED, true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        lp.leftMargin = dp(10);
        row.addView(label, lp);
        return row;
    }

    private void renderAddons() {
        if (addonContainer == null) return;
        addonContainer.removeAllViews();

        JSONArray addons = AddonStore.getAll(this);
        int count = 0;

        for (int i = 0; i < addons.length(); i++) {
            JSONObject entry = addons.optJSONObject(i);
            if (entry == null || entry.optJSONObject("manifest") == null) continue;
            addProviderCard(entry);
            count++;
        }

        installedCount.setText(count + (count == 1 ? " provider installed" : " providers installed"));

        if (count == 0) {
            LinearLayout empty = new LinearLayout(this);
            empty.setOrientation(LinearLayout.HORIZONTAL);
            empty.setGravity(Gravity.CENTER_VERTICAL);
            empty.setPadding(dp(18), dp(20), dp(18), dp(20));
            empty.setBackground(roundRect(CARD, 16, BORDER));

            ImageView icon = new ImageView(this);
            icon.setImageResource(R.drawable.ic_settings_addons);
            icon.setColorFilter(MUTED);
            empty.addView(icon, new LinearLayout.LayoutParams(dp(26), dp(26)));

            TextView message = text("No streaming add-ons installed yet.", 14, VALUE, false);
            LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            mp.leftMargin = dp(14);
            empty.addView(message, mp);
            addonContainer.addView(empty);
        }
    }

    private void addProviderCard(final JSONObject entry) {
        final JSONObject manifest = entry.optJSONObject("manifest");
        final String manifestUrl = entry.optString("manifestUrl", "").trim();
        final boolean enabled = entry.optBoolean("enabled", true);

        String name = manifest.optString("name", "Playback provider").trim();
        String version = manifest.optString("version", "").trim();
        String description = manifest.optString("description", "").trim();

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(16), dp(16), dp(14));
        card.setBackground(roundRect(CARD, 16, BORDER));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout iconShell = new FrameLayout(this);
        iconShell.setBackground(roundRect(CARD_ALT, 12, BORDER));
        ImageView addonIcon = new ImageView(this);
        addonIcon.setImageResource(R.drawable.ic_settings_addons);
        addonIcon.setColorFilter(enabled ? ACCENT : MUTED);
        addonIcon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        iconShell.addView(addonIcon, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
        top.addView(iconShell, new LinearLayout.LayoutParams(dp(46), dp(46)));

        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        TextView nameView = text(name, 18, TEXT, true);
        TextView meta = text(
                (version.isEmpty() ? "" : "Version " + version + " • ") + hostFromUrl(manifestUrl),
                11.5f,
                MUTED,
                false
        );
        copy.addView(nameView);
        copy.addView(meta);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cp.leftMargin = dp(12);
        top.addView(copy, cp);

        Switch toggle = new Switch(this);
        toggle.setShowText(false);
        toggle.setChecked(enabled);
        toggle.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                AddonStore.setEnabled(AddonManagerActivity.this, manifestUrl, isChecked);
                renderAddons();
            }
        });
        top.addView(toggle);
        card.addView(top);

        if (!description.isEmpty()) {
            TextView desc = text(description, 13, VALUE, false);
            desc.setMaxLines(3);
            desc.setEllipsize(android.text.TextUtils.TruncateAt.END);
            desc.setLineSpacing(0, 1.08f);
            LinearLayout.LayoutParams dpv = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            );
            dpv.topMargin = dp(14);
            card.addView(desc, dpv);
        }

        TextView capabilities = text(buildCapabilities(manifest), 12, VALUE, false);
        capabilities.setPadding(dp(12), dp(9), dp(12), dp(9));
        capabilities.setBackground(roundRect(CARD_ALT, 11, Color.TRANSPARENT));
        LinearLayout.LayoutParams cap = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        cap.topMargin = dp(14);
        card.addView(capabilities, cap);

        if (!tvDevice) {
            card.addView(buildTvStrip(entry, manifestUrl));
        }

        View divider = new View(this);
        divider.setBackgroundColor(BORDER);
        LinearLayout.LayoutParams div = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(1)
        );
        div.topMargin = dp(14);
        card.addView(divider, div);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout update = smallAction(R.drawable.ic_settings_edit, "Update");
        update.setOnClickListener(v -> {
            Intent intent = new Intent(AddonManagerActivity.this, AddonInstallActivity.class);
            intent.setData(Uri.parse(manifestUrl));
            startActivity(intent);
        });
        actions.addView(update, new LinearLayout.LayoutParams(0, dp(48), 1f));

        LinearLayout remove = smallAction(R.drawable.ic_settings_delete, "Remove");
        TextView removeText = (TextView) remove.getTag();
        if (removeText != null) removeText.setTextColor(DANGER);
        remove.setOnClickListener(v -> confirmRemove(name, manifestUrl, entry));
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(0, dp(48), 1f);
        rp.leftMargin = dp(8);
        actions.addView(remove, rp);

        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(48)
        );
        ap.topMargin = dp(8);
        card.addView(actions, ap);

        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        cardParams.bottomMargin = dp(12);
        addonContainer.addView(card, cardParams);
    }

    private LinearLayout actionCard(int iconRes, String title, String subtitle, int iconColor) {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setGravity(Gravity.CENTER_VERTICAL);
        root.setPadding(dp(16), dp(14), dp(14), dp(14));
        root.setBackground(roundRect(CARD, 16, BORDER));
        root.setClickable(true);

        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setColorFilter(iconColor);
        root.addView(icon, new LinearLayout.LayoutParams(dp(24), dp(24)));

        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.addView(text(title, 15, TEXT, true));
        copy.addView(text(subtitle, 11.5f, MUTED, false));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cp.leftMargin = dp(14);
        root.addView(copy, cp);

        ImageView chevron = new ImageView(this);
        chevron.setImageResource(R.drawable.ic_settings_chevron_right);
        chevron.setColorFilter(MUTED);
        root.addView(chevron, new LinearLayout.LayoutParams(dp(18), dp(18)));
        return root;
    }

    LinearLayout smallAction(int iconRes, String label) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        row.setBackground(roundRect(CARD_ALT, 11, BORDER));
        row.setClickable(true);

        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setColorFilter(VALUE);
        row.addView(icon, new LinearLayout.LayoutParams(dp(18), dp(18)));

        TextView text = text(label, 13, VALUE, true);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        tp.leftMargin = dp(8);
        row.addView(text, tp);
        row.setTag(text);
        return row;
    }

    private void showAddDialog() {
        final Dialog dialog = bottomDialog();
        LinearLayout root = dialogRoot();
        root.addView(text("Add streaming add-on", 20, TEXT, true));

        TextView help = text("Paste a stremio:// link or an HTTPS manifest URL.", 13, MUTED, false);
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        hp.topMargin = dp(7);
        root.addView(help, hp);

        final EditText input = new EditText(this);
        input.setHint("stremio://provider/manifest.json");
        input.setTextColor(TEXT);
        input.setHintTextColor(MUTED);
        input.setTextSize(14);
        input.setSingleLine(false);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setPadding(dp(14), dp(12), dp(14), dp(12));
        input.setBackground(roundRect(CARD_ALT, 12, Color.rgb(48,48,57)));
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        ip.topMargin = dp(18);
        root.addView(input, ip);

        LinearLayout install = smallAction(R.drawable.ic_settings_add, "Check add-on");
        install.setBackground(roundRect(ACCENT, 12, ACCENT));
        TextView installText = (TextView) install.getTag();
        if (installText != null) installText.setTextColor(Color.rgb(20,20,20));
        ImageView installIcon = (ImageView) install.getChildAt(0);
        installIcon.setColorFilter(Color.rgb(20,20,20));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(50)
        );
        bp.topMargin = dp(16);
        root.addView(install, bp);

        install.setOnClickListener(v -> {
            String value = input.getText().toString().trim();
            if (value.isEmpty()) {
                Toast.makeText(this, "Paste an add-on link first.", Toast.LENGTH_SHORT).show();
                return;
            }
            try {
                Intent intent = new Intent(this, AddonInstallActivity.class);
                intent.setData(Uri.parse(value));
                startActivity(intent);
                dialog.dismiss();
            } catch (Exception e) {
                Toast.makeText(this, "That add-on link is invalid.", Toast.LENGTH_SHORT).show();
            }
        });

        dialog.setContentView(root);
        showBottom(dialog);
    }

    private void confirmRemove(
            final String name,
            final String manifestUrl,
            final JSONObject entry) {

        final Dialog dialog = bottomDialog();
        LinearLayout root = dialogRoot();

        // Only offered when the TV itself just told us it has this add-on.
        final TvAddonSync.TvAddon onTv =
                tvSnapshot == null ? null : tvSnapshot.findFor(entry);

        root.addView(text("Remove " + name + "?", 20, TEXT, true));
        TextView message = text(
                onTv == null
                        ? "This provider will stop appearing in source discovery. You can install it again later."
                        : "This provider will stop appearing here. Your TV also has it, so you can remove it there too.",
                13, VALUE, false);
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        mp.topMargin = dp(10);
        root.addView(message, mp);

        LinearLayout remove = smallAction(
                R.drawable.ic_settings_delete,
                onTv == null ? "Remove add-on" : "Remove from this phone");
        remove.setBackground(roundRect(Color.rgb(49,24,28), 12, Color.rgb(104,44,50)));
        TextView t = (TextView) remove.getTag();
        if (t != null) t.setTextColor(DANGER);
        ImageView i = (ImageView) remove.getChildAt(0);
        i.setColorFilter(DANGER);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(50));
        rp.topMargin = dp(18);
        root.addView(remove, rp);

        remove.setOnClickListener(v -> {
            AddonStore.remove(this, manifestUrl);
            dialog.dismiss();
            renderAddons();
        });

        if (onTv != null) {
            LinearLayout both = smallAction(
                    R.drawable.ic_settings_delete, "Remove from phone and TV");
            both.setBackground(roundRect(Color.rgb(49,24,28), 12, Color.rgb(104,44,50)));
            TextView bt = (TextView) both.getTag();
            if (bt != null) bt.setTextColor(DANGER);
            ((ImageView) both.getChildAt(0)).setColorFilter(DANGER);

            both.setOnClickListener(v -> {
                dialog.dismiss();

                // TV first. If it cannot be reached nothing changes anywhere,
                // so the two devices never disagree about what was removed.
                TvAddonSync.remove(this, onTv, new TvAddonSync.ChangeCallback() {
                    @Override
                    public void onDone(TvAddonSync.Snapshot after) {
                        AddonStore.remove(AddonManagerActivity.this, manifestUrl);
                        onTvSnapshot(after);
                        Toast.makeText(
                                AddonManagerActivity.this,
                                name + " removed from this phone and your TV.",
                                Toast.LENGTH_SHORT).show();
                    }

                    @Override
                    public void onFailure(TvAddonSync.Failure failure) {
                        onTvFailure(failure);
                        Toast.makeText(
                                AddonManagerActivity.this,
                                "Couldn't reach your TV, so nothing was removed.",
                                Toast.LENGTH_LONG).show();
                    }
                });
            });

            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(50));
            bp.topMargin = dp(10);
            root.addView(both, bp);
        }

        dialog.setContentView(root);
        showBottom(dialog);
    }

    // =====================================================================
    // Sending add-ons to a TV
    //
    // Paired TV (Remote TV, Premium):  one tap -> the TV shows a prompt.
    // Everything shown about the TV is asked of the TV, never remembered.
    //
    // Not paired / not Premium:  the QR code transfer still works.
    // =====================================================================

    /** Is a TV paired and usable from this phone right now? */
    private boolean tvLinked() {
        return !tvDevice
                && TvAddonSync.remoteAvailable(this)
                && TvAddonSync.pairedTv(this) != null;
    }

    private boolean gone() {
        return isFinishing() || isDestroyed();
    }

    /** Asks the TV what it has. Cheap: one short request on the local network. */
    void refreshTv() {
        if (tvDevice) return;

        if (!tvLinked()) {
            tvRequestId++;
            tvSnapshot = null;
            tvFailure = null;
            tvChecking = false;
            renderTv();
            return;
        }

        final int id = ++tvRequestId;

        // A very recent answer may stay on screen while we re-check; an old
        // one must not, or the screen would be guessing.
        boolean fresh = tvSnapshot != null
                && System.currentTimeMillis() - tvSnapshot.at < 15000L;
        if (!fresh) tvSnapshot = null;

        tvFailure = null;
        tvChecking = true;
        renderTv();

        TvAddonSync.fetch(this, new TvAddonSync.FetchCallback() {
            @Override
            public void onSuccess(TvAddonSync.Snapshot snapshot) {
                if (id != tvRequestId || gone()) return;
                onTvSnapshot(snapshot);
            }

            @Override
            public void onFailure(TvAddonSync.Failure failure) {
                if (id != tvRequestId || gone()) return;
                onTvFailure(failure);
            }
        });
    }

    /** The TV just told us its list (fetch, or reply to a change). */
    void onTvSnapshot(TvAddonSync.Snapshot snapshot) {
        if (gone()) return;

        tvSnapshot = snapshot;
        tvFailure = null;
        tvChecking = false;
        renderTv();
    }

    /** We could not confirm what the TV has, so we show nothing about it. */
    void onTvFailure(TvAddonSync.Failure failure) {
        if (gone()) return;

        tvSnapshot = null;
        tvFailure = failure;
        tvChecking = false;
        renderTv();
    }

    private void renderTv() {
        renderTvCard();
        renderAddons();
    }

    /**
     * Single entry point for every "send to TV" button.
     *
     * @param urls manifest URLs to send, or null for all add-ons
     */
    void startTransfer(ArrayList<String> urls) {
        final ArrayList<String> targets = new ArrayList<String>();
        final ArrayList<String> names = new ArrayList<String>();

        JSONArray all = AddonStore.getAll(this);
        for (int i = 0; i < all.length(); i++) {
            JSONObject entry = all.optJSONObject(i);
            if (entry == null || entry.optJSONObject("manifest") == null) continue;

            String url = entry.optString("manifestUrl", "").trim();
            if (url.isEmpty()) continue;

            if (urls != null && !containsUrl(urls, url)) continue;

            targets.add(url);
            names.add(entry.optJSONObject("manifest").optString("name", "Add-on").trim());
        }

        if (targets.isEmpty()) {
            Toast.makeText(
                    this,
                    "Install at least one streaming add-on first.",
                    Toast.LENGTH_SHORT
            ).show();
            return;
        }

        if (!TvAddonSync.remoteAvailable(this)) {
            openQrTransfer(targets);
            return;
        }

        if (TvAddonSync.pairedTv(this) == null) {
            showPairChoice(targets);
            return;
        }

        new TvSendSheet(this, targets, names, new TvSendSheet.Listener() {
            @Override
            public void onTvSnapshot(TvAddonSync.Snapshot snapshot) {
                AddonManagerActivity.this.onTvSnapshot(snapshot);
                if (tvPage != null) tvPage.onLocalAddonsChanged();
            }

            @Override
            public void onTvFailure(TvAddonSync.Failure failure) {
                AddonManagerActivity.this.onTvFailure(failure);
            }
        }).show();
    }

    private boolean containsUrl(ArrayList<String> urls, String url) {
        String key = AddonTransferSession.urlKey(url);
        for (String candidate : urls) {
            if (key.equals(AddonTransferSession.urlKey(candidate))) return true;
        }
        return false;
    }

    private void showPairChoice(final ArrayList<String> targets) {
        final Dialog dialog = bottomDialog();
        LinearLayout root = dialogRoot();

        root.addView(text("Pair your TV first", 20, TEXT, true));

        TextView message = text(
                "Pair once in Remote TV and add-ons can be sent in one tap, with a prompt on your TV. "
                        + "No QR code needed.",
                13.5f, VALUE, false);
        message.setLineSpacing(0, 1.1f);
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        mp.topMargin = dp(10);
        root.addView(message, mp);

        TextView pair = text("Open Remote TV", 14, Color.rgb(20, 20, 20), true);
        pair.setGravity(Gravity.CENTER);
        pair.setClickable(true);
        pair.setBackground(roundRect(ACCENT, 12, ACCENT));
        pair.setOnClickListener(v -> {
            dialog.dismiss();
            openRemoteTv();
        });
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(50));
        pp.topMargin = dp(18);
        root.addView(pair, pp);

        TextView qr = text("Use a QR code instead", 14, VALUE, true);
        qr.setGravity(Gravity.CENTER);
        qr.setClickable(true);
        qr.setBackground(roundRect(CARD_ALT, 12, BORDER));
        qr.setOnClickListener(v -> {
            dialog.dismiss();
            openQrTransfer(targets);
        });
        LinearLayout.LayoutParams qp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(50));
        qp.topMargin = dp(10);
        root.addView(qr, qp);

        dialog.setContentView(root);
        showBottom(dialog);
    }

    /** The original flow: scan the QR code shown on the TV. */
    void openQrTransfer(ArrayList<String> urls) {
        int count = urls == null
                ? AddonTransferSession.countTransferable(this)
                : urls.size();

        if (count <= 0) {
            Toast.makeText(
                    this,
                    "Install at least one streaming add-on first.",
                    Toast.LENGTH_SHORT
            ).show();
            return;
        }

        Intent intent = new Intent(this, PairTvActivity.class);
        intent.putExtra(PairTvActivity.EXTRA_MODE, PairTvActivity.MODE_ADDON_TRANSFER);
        intent.putExtra(PairTvActivity.EXTRA_ADDON_COUNT, count);
        if (urls != null) {
            intent.putExtra(
                    PairTvActivity.EXTRA_ADDON_URLS,
                    urls.toArray(new String[0]));
        }
        startActivity(intent);
    }

    void openRemoteTv() {
        StreamixRemoteManager.openRemoteTvScreen(this);
    }

    // ---- TV add-ons page ----

    void openTvPage() {
        if (tvPage != null || pageHost == null) return;

        tvPage = new TvAddonsPage(this);
        pageHost.addView(tvPage.getView(), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        tvPage.onShown();
    }

    void closeTvPage() {
        if (tvPage == null) return;

        tvPage.onHidden();
        pageHost.removeView(tvPage.getView());
        tvPage = null;

        // The page may have changed things on the TV.
        refreshTv();
    }

    @Override
    public void onBackPressed() {
        if (tvPage != null) {
            closeTvPage();
            return;
        }
        super.onBackPressed();
    }

    // ---- TV card ----

    private void renderTvCard() {
        if (tvCardHost == null) return;

        tvCardHost.removeAllViews();

        // TV, or phone without Premium: the original QR card.
        if (tvDevice || !TvAddonSync.remoteAvailable(this)) {
            tvCardHost.addView(buildQrCard());
            return;
        }

        if (!tvLinked()) {
            tvCardHost.addView(buildUnpairedCard());
            return;
        }

        tvCardHost.addView(buildPairedCard());
    }

    private View buildQrCard() {
        int transferCount = AddonTransferSession.countTransferable(this);

        String title = tvDevice
                ? "Receive add-ons from phone"
                : "Send add-ons to TV";

        String subtitle;
        if (tvDevice) {
            subtitle = "A paired phone can send add-ons straight here from its Add-ons screen. Or show a QR code to copy them.";
        } else if (transferCount > 0) {
            subtitle = transferCount
                    + (transferCount == 1 ? " installed provider" : " installed providers")
                    + " \u2022 scan the code shown on your TV.";
        } else {
            subtitle = "Install a streaming add-on first, then scan the code shown on your TV.";
        }

        LinearLayout card = actionCard(
                R.drawable.ic_settings_addons, title, subtitle, ACCENT);
        card.setOnClickListener(v -> handleAddonTransfer());
        return card;
    }

    private View buildUnpairedCard() {
        LinearLayout card = tvCardShell();

        card.addView(tvCardHeader(
                "Send add-ons to your TV",
                "Pair your TV once in Remote TV, then send add-ons with one tap. Your TV asks you to accept.",
                MUTED));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);

        LinearLayout pair = smallAction(R.drawable.ic_live_tv, "Pair TV");
        pair.setOnClickListener(v -> openRemoteTv());
        row.addView(pair, new LinearLayout.LayoutParams(0, dp(46), 1f));

        LinearLayout qr = smallAction(R.drawable.ic_settings_addons, "Use QR code");
        qr.setOnClickListener(v -> openQrTransfer(null));
        LinearLayout.LayoutParams qp = new LinearLayout.LayoutParams(0, dp(46), 1f);
        qp.leftMargin = dp(8);
        row.addView(qr, qp);

        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        rp.topMargin = dp(14);
        card.addView(row, rp);
        return card;
    }

    private View buildPairedCard() {
        LinearLayout card = tvCardShell();

        String name = TvAddonSync.tvName(this);

        String status;
        int dot;
        if (tvSnapshot != null) {
            int count = tvSnapshot.addons.size();
            status = count == 0
                    ? "Connected \u2022 no add-ons yet"
                    : "Connected \u2022 " + count + (count == 1 ? " add-on" : " add-ons") + " on TV";
            dot = SUCCESS;
        } else if (tvChecking) {
            status = "Checking your TV\u2026";
            dot = MUTED;
        } else if (tvFailure != null) {
            switch (tvFailure.kind) {
                case NOT_PAIRED:
                    status = "Needs pairing again";
                    break;
                case TV_OUTDATED:
                    status = "TV app needs an update";
                    break;
                case TV_NOT_READY:
                    status = "Open Streamix on your TV";
                    break;
                default:
                    status = "Not reachable right now";
                    break;
            }
            dot = WARN;
        } else {
            status = "Paired";
            dot = MUTED;
        }

        card.addView(tvCardHeader(name, status, dot));

        if (tvFailure != null && tvSnapshot == null && !tvChecking) {
            TextView detail = text(tvFailure.message, 12.5f, VALUE, false);
            detail.setLineSpacing(0, 1.1f);
            LinearLayout.LayoutParams dp0 = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            dp0.topMargin = dp(10);
            card.addView(detail, dp0);
        }

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);

        boolean needsPairing = tvFailure != null
                && tvFailure.kind == TvAddonSync.FailureKind.NOT_PAIRED;

        if (needsPairing) {
            LinearLayout pair = smallAction(R.drawable.ic_live_tv, "Pair TV again");
            pair.setOnClickListener(v -> openRemoteTv());
            row.addView(pair, new LinearLayout.LayoutParams(0, dp(46), 1f));
        } else {
            LinearLayout sendAll = smallAction(R.drawable.ic_settings_addons, "Send all to TV");
            sendAll.setOnClickListener(v -> startTransfer(null));
            row.addView(sendAll, new LinearLayout.LayoutParams(0, dp(46), 1f));

            LinearLayout manage = smallAction(R.drawable.ic_live_tv, "TV add-ons");
            manage.setOnClickListener(v -> openTvPage());
            LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(0, dp(46), 1f);
            mp.leftMargin = dp(8);
            row.addView(manage, mp);
        }

        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        rp.topMargin = dp(14);
        card.addView(row, rp);
        return card;
    }

    private LinearLayout tvCardShell() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(16), dp(16), dp(14));
        card.setBackground(roundRect(CARD, 16, BORDER));
        return card;
    }

    private View tvCardHeader(String title, String status, int dotColor) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout shell = new FrameLayout(this);
        shell.setBackground(roundRect(CARD_ALT, 12, BORDER));
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_live_tv);
        icon.setColorFilter(ACCENT);
        icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        shell.addView(icon, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
        row.addView(shell, new LinearLayout.LayoutParams(dp(46), dp(46)));

        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);

        TextView titleView = text(title, 16, TEXT, true);
        titleView.setSingleLine(true);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        copy.addView(titleView);

        LinearLayout statusRow = new LinearLayout(this);
        statusRow.setOrientation(LinearLayout.HORIZONTAL);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);

        View dot = new View(this);
        dot.setBackground(roundRect(dotColor, 4, Color.TRANSPARENT));
        statusRow.addView(dot, new LinearLayout.LayoutParams(dp(7), dp(7)));

        TextView statusView = text(status, 12, VALUE, false);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        sp.leftMargin = dp(7);
        statusRow.addView(statusView, sp);

        LinearLayout.LayoutParams srp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        srp.topMargin = dp(3);
        copy.addView(statusRow, srp);

        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cp.leftMargin = dp(12);
        row.addView(copy, cp);
        return row;
    }

    // ---- per add-on TV strip ----

    private View buildTvStrip(final JSONObject entry, final String manifestUrl) {
        boolean remote = !tvDevice && TvAddonSync.remoteAvailable(this);
        boolean paired = remote && TvAddonSync.pairedTv(this) != null;

        final ArrayList<String> one = new ArrayList<String>();
        one.add(manifestUrl);

        String tvName = TvAddonSync.tvName(this);

        String label;
        int tint = MUTED;
        String action = "Send to TV";
        View.OnClickListener click = v -> startTransfer(one);

        if (!remote) {
            label = "Send this add-on to your TV";
        } else if (!paired) {
            label = "Pair your TV to send in one tap";
        } else if (tvSnapshot != null) {
            TvAddonSync.Match match = tvSnapshot.match(entry);
            TvAddonSync.TvAddon onTv = tvSnapshot.findFor(entry);

            if (match == TvAddonSync.Match.ON_TV) {
                label = "On " + tvName
                        + (onTv != null && !onTv.enabled ? " \u2022 turned off" : "");
                tint = SUCCESS;
                action = "Manage";
                click = v -> openTvPage();
            } else if (match == TvAddonSync.Match.ON_TV_DIFFERENT) {
                label = "On " + tvName + " \u2022 different version";
                tint = WARN;
                action = "Update on TV";
            } else {
                label = "Not on " + tvName;
            }
        } else if (tvChecking) {
            label = "Checking your TV\u2026";
        } else if (tvFailure != null) {
            tint = WARN;
            if (tvFailure.kind == TvAddonSync.FailureKind.NOT_PAIRED) {
                label = "Pair your TV again";
                action = "Pair TV";
                click = v -> openRemoteTv();
            } else if (tvFailure.kind == TvAddonSync.FailureKind.TV_OUTDATED) {
                label = "Your TV needs a Streamix update";
            } else {
                label = "Can't reach your TV right now";
            }
        } else {
            label = "Send this add-on to your TV";
        }

        LinearLayout strip = new LinearLayout(this);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.setGravity(Gravity.CENTER_VERTICAL);
        strip.setPadding(dp(12), dp(7), dp(7), dp(7));
        strip.setBackground(roundRect(CARD_ALT, 11, Color.TRANSPARENT));

        ImageView tvIcon = new ImageView(this);
        tvIcon.setImageResource(R.drawable.ic_live_tv);
        tvIcon.setColorFilter(tint);
        strip.addView(tvIcon, new LinearLayout.LayoutParams(dp(17), dp(17)));

        TextView status = text(label, 12.5f, tint == MUTED ? VALUE : tint, false);
        status.setSingleLine(true);
        status.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        sp.leftMargin = dp(10);
        strip.addView(status, sp);

        boolean primary = "Send to TV".equals(action) || "Update on TV".equals(action);
        TextView button = text(action, 12.5f, primary ? Color.rgb(20, 20, 20) : VALUE, true);
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(13), dp(8), dp(13), dp(8));
        button.setClickable(true);
        button.setBackground(roundRect(primary ? ACCENT : CARD, 9, primary ? ACCENT : BORDER));
        button.setOnClickListener(click);
        strip.addView(button);

        LinearLayout.LayoutParams stripParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        stripParams.topMargin = dp(10);
        strip.setLayoutParams(stripParams);
        return strip;
    }

    // ---- shared confirm sheet ----

    void showConfirmSheet(
            String title,
            String message,
            String actionLabel,
            boolean danger,
            final Runnable onConfirm) {

        final Dialog dialog = bottomDialog();
        LinearLayout root = dialogRoot();

        root.addView(text(title, 20, TEXT, true));

        TextView body = text(message, 13.5f, VALUE, false);
        body.setLineSpacing(0, 1.1f);
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        mp.topMargin = dp(10);
        root.addView(body, mp);

        LinearLayout confirm = smallAction(
                danger ? R.drawable.ic_settings_delete : R.drawable.ic_settings_addons,
                actionLabel);
        if (danger) {
            confirm.setBackground(roundRect(Color.rgb(49, 24, 28), 12, Color.rgb(104, 44, 50)));
            TextView t = (TextView) confirm.getTag();
            if (t != null) t.setTextColor(DANGER);
            ((ImageView) confirm.getChildAt(0)).setColorFilter(DANGER);
        }
        confirm.setOnClickListener(v -> {
            dialog.dismiss();
            onConfirm.run();
        });
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(50));
        cp.topMargin = dp(18);
        root.addView(confirm, cp);

        dialog.setContentView(root);
        showBottom(dialog);
    }

    private String buildCapabilities(JSONObject manifest) {
        JSONArray types = manifest.optJSONArray("types");
        ArrayList<String> parts = new ArrayList<String>();
        if (types != null) {
            for (int i = 0; i < types.length(); i++) {
                String type = types.optString(i, "").toLowerCase();
                if ("movie".equals(type) && !parts.contains("Movies")) parts.add("Movies");
                if ("series".equals(type) && !parts.contains("TV Series")) parts.add("TV Series");
                if ("anime".equals(type) && !parts.contains("Anime")) parts.add("Anime");
            }
        }
        parts.add("Playback sources");
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) out.append("  •  ");
            out.append(parts.get(i));
        }
        return out.toString();
    }

    String hostFromUrl(String value) {
        try {
            String host = Uri.parse(value).getHost();
            return host == null ? "Provider" : host;
        } catch (Exception ignored) {
            return "Provider";
        }
    }

    TextView text(String value, float size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    GradientDrawable roundRect(int fill, int radiusDp, int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radiusDp));
        if (Color.alpha(stroke) > 0) d.setStroke(dp(1), stroke);
        return d;
    }

    Dialog bottomDialog() {
        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        return dialog;
    }

    LinearLayout dialogRoot() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(22), dp(20), dp(22), dp(28));
        GradientDrawable d = new GradientDrawable();
        d.setColor(Color.rgb(20,20,25));
        float r = dp(25);
        d.setCornerRadii(new float[]{r,r,r,r,0,0,0,0});
        d.setStroke(dp(1), BORDER);
        root.setBackground(d);
        return root;
    }

    void showBottom(Dialog dialog) {
        dialog.show();
        Window window = dialog.getWindow();
        if (window == null) return;
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setGravity(Gravity.BOTTOM);
        WindowManager.LayoutParams lp = window.getAttributes();
        lp.width = WindowManager.LayoutParams.MATCH_PARENT;
        lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
        lp.dimAmount = 0.58f;
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.setAttributes(lp);
    }

    int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
