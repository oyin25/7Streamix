package org.mayweb.streamix;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;

/**
 * Premium hub.
 *
 *  - Status hero: plan state, days left, free-download credits and streak.
 *  - What Premium includes.
 *  - Plans (same server endpoint as PaymentActivity; checkout is unchanged).
 *  - Free access: a 7-day check-in timeline and daily tasks that end in one
 *    free download. The server decides everything; this screen only shows it.
 */
public class PremiumActivity extends AppCompatActivity {

    public static final String EXTRA_FOCUS_REWARDS = "focus_rewards";

    private static final int REQUEST_CHECKOUT = 7410;

    private static final String PAYMENT_CACHE_PREFS = "streamix_payment_cache";
    private static final String CACHE_SUBSCRIPTION_PLANS = "subscription_plans_json";

    // Palette
    private static final int BG = Color.rgb(8, 8, 10);
    private static final int CARD = Color.rgb(16, 16, 20);
    private static final int CARD_ALT = Color.rgb(24, 24, 29);
    private static final int BORDER = Color.rgb(34, 34, 41);
    private static final int TEXT = Color.rgb(244, 244, 246);
    private static final int VALUE = Color.rgb(190, 190, 198);
    private static final int MUTED = Color.rgb(122, 122, 132);
    private static final int ACCENT = Color.rgb(213, 234, 50);
    private static final int ACCENT_DIM = Color.argb(46, 213, 234, 50);
    private static final int ON_ACCENT = Color.rgb(16, 18, 6);
    private static final int SUCCESS = Color.rgb(76, 205, 126);

    private static final class Plan {
        int id;
        String name = "";
        String description = "";
        String billing = "";
        String pricePrimary = "";
        String priceSecondary = "";
        boolean hasEntitlements;
        boolean streaming = true;
        boolean downloads;
        String maxQuality = "";
        int maxStreams = -1;
        int maxDevices = -1;
        int trialDays;
    }

    private StreamixAccountApiClient accountApi;

    private ScrollView scroll;
    private FrameLayout heroContainer;
    private LinearLayout plansContainer;
    private LinearLayout rewardsContainer;
    private TextView benefitsLabelView;
    private View plansLabelView;
    private View orDividerView;
    private View freeLabelView;
    private View bottomBarView;
    private TextView ctaText;
    private LinearLayout ctaButton;

    private final ArrayList<Plan> plans = new ArrayList<Plan>();
    private Plan selectedPlan;
    private boolean plansLoading;
    private String plansError = "";

    private JSONObject rewards;
    private boolean rewardsLoading;
    private boolean rewardsBusy;
    private String rewardsError = "";
    private boolean rewardsAnimated;
    private boolean focusDone;

    private ValueAnimator pulse;

    // ------------------------------------------------------------------

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);

        accountApi = new StreamixAccountApiClient(this);

        setContentView(buildPage());

        renderHero();
        applyMode();

        loadCachedPlans();
        renderPlans();
        loadPlans();

        renderRewards();
        loadRewards();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        stopPulse();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == REQUEST_CHECKOUT && resultCode == RESULT_OK) {
            // Hand the outcome to whoever opened this page (Profile refreshes the account).
            setResult(RESULT_OK, data);
            finish();
        }
    }

    // ------------------------------------------------------------------
    // Page
    // ------------------------------------------------------------------

    private View buildPage() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setFitsSystemWindows(true);

        root.addView(buildTopBar(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(4), dp(16), dp(24));

        heroContainer = new FrameLayout(this);
        content.addView(heroContainer);

        TextView benefitsLabel = sectionLabel("WHAT YOU GET");
        benefitsLabelView = benefitsLabel;
        content.addView(benefitsLabel, marginTop(24));
        View benefits = buildBenefits();
        content.addView(benefits, marginTop(10));

        View plansLabel = sectionLabel("CHOOSE YOUR PLAN");
        plansLabelView = plansLabel;
        content.addView(plansLabel, marginTop(26));
        plansContainer = new LinearLayout(this);
        plansContainer.setOrientation(LinearLayout.VERTICAL);
        content.addView(plansContainer, marginTop(10));

        View orDivider = buildOrDivider();
        orDividerView = orDivider;
        content.addView(orDivider, marginTop(22));

        View freeLabel = sectionLabel("FREE ACCESS");
        freeLabelView = freeLabel;
        content.addView(freeLabel, marginTop(18));
        rewardsContainer = new LinearLayout(this);
        rewardsContainer.setOrientation(LinearLayout.VERTICAL);
        content.addView(rewardsContainer, marginTop(10));

        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        bottomBarView = buildBottomBar();
        root.addView(bottomBarView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        // Calm staggered entrance, once.
        View[] sections = new View[] {
                heroContainer, benefitsLabel, benefits, plansLabel, plansContainer, orDivider, freeLabel, rewardsContainer
        };
        for (int i = 0; i < sections.length; i++) {
            View section = sections[i];
            section.setAlpha(0f);
            section.setTranslationY(dp(14));
            section.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setStartDelay(60L + i * 45L)
                    .setDuration(320L)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        }

        return root;
    }

    private View buildTopBar() {
        FrameLayout bar = new FrameLayout(this);

        ImageView back = new ImageView(this);
        back.setImageResource(R.drawable.ic_settings_back);
        back.setColorFilter(TEXT);
        back.setPadding(dp(13), dp(13), dp(13), dp(13));
        back.setFocusable(true);
        back.setClickable(true);
        back.setContentDescription("Back");
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        bar.addView(back, new FrameLayout.LayoutParams(dp(48), dp(48),
                Gravity.CENTER_VERTICAL | Gravity.START));

        bar.addView(text("Premium", 17, TEXT, true), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));

        return bar;
    }

    // ------------------------------------------------------------------
    // Hero
    // ------------------------------------------------------------------

    private void renderHero() {
        if (heroContainer == null) return;
        heroContainer.removeAllViews();

        boolean loggedIn = StreamixSession.isLoggedIn(this);
        boolean pro = hasActiveSubscription();
        boolean expired = loggedIn && !pro && isExpired();

        String name = StreamixSession.getName(this);
        if (name == null || name.trim().isEmpty()) name = "Guest";
        name = name.trim();

        GradientDrawable background = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                pro
                        ? new int[] { Color.rgb(24, 29, 9), Color.rgb(14, 14, 18) }
                        : new int[] { Color.rgb(22, 22, 27), Color.rgb(13, 13, 17) });
        background.setCornerRadius(dp(14));
        background.setStroke(dp(1), pro ? Color.argb(90, 213, 234, 50) : BORDER);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        card.setBackground(background);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        TextView avatar = text(name.substring(0, 1).toUpperCase(Locale.US), 16, ON_ACCENT, true);
        avatar.setGravity(Gravity.CENTER);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(ACCENT);
        avatar.setBackground(circle);
        top.addView(avatar, new LinearLayout.LayoutParams(dp(42), dp(42)));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams colParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        colParams.leftMargin = dp(12);
        colParams.rightMargin = dp(8);

        TextView nameView = text(name, 15, TEXT, true);
        nameView.setSingleLine(true);
        nameView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        col.addView(nameView);

        String status;
        if (!loggedIn) {
            status = "Sign in to see your plan";
        } else if (expired) {
            status = "Expired on " + dateOnly(StreamixSession.getProExpiresAt(this)) + ". Pick a plan to continue.";
        } else if (pro) {
            int days = daysLeft(StreamixSession.getProExpiresAt(this));
            String until = dateOnly(StreamixSession.getProExpiresAt(this));
            status = days >= 0
                    ? "Active until " + until + "  \u00B7  " + days + (days == 1 ? " day left" : " days left")
                    : "Premium active";
        } else {
            status = "Unlock downloads, TV cast and remote.";
        }
        TextView statusView = text(status, 12, pro ? SUCCESS : (expired ? Color.rgb(238, 150, 95) : MUTED), false);
        LinearLayout.LayoutParams statusParams = wrap();
        statusParams.topMargin = dp(2);
        col.addView(statusView, statusParams);
        top.addView(col, colParams);

        TextView pill = text(pro ? "PREMIUM" : (expired ? "EXPIRED" : "FREE"), 10.5f, pro ? ON_ACCENT : VALUE, true);
        pill.setLetterSpacing(0.08f);
        pill.setPadding(dp(9), dp(4), dp(9), dp(4));
        pill.setBackground(rect(pro ? ACCENT : CARD_ALT, 6, pro ? ACCENT : BORDER, 1));
        top.addView(pill, wrap());

        card.addView(top);

        if (rewards != null) {
            LinearLayout chips = new LinearLayout(this);
            chips.setOrientation(LinearLayout.HORIZONTAL);

            int credits = rewards.optInt("download_credits", 0);
            int streak = rewards.optInt("streak", 0);

            chips.addView(statChip(
                    credits + (credits == 1 ? " free download" : " free downloads"),
                    credits > 0));

            LinearLayout.LayoutParams streakParams = wrap();
            streakParams.leftMargin = dp(8);
            chips.addView(statChip(streak + (streak == 1 ? " day streak" : " day streak"), streak > 0), streakParams);

            card.addView(chips, marginTop(14));
        }

        heroContainer.addView(card);
        applyMode();
    }

    private View statChip(String label, boolean highlight) {
        TextView chip = text(label, 11.5f, highlight ? ACCENT : VALUE, true);
        chip.setPadding(dp(10), dp(5), dp(10), dp(5));
        chip.setBackground(rect(
                highlight ? ACCENT_DIM : CARD_ALT, 7,
                highlight ? Color.argb(70, 213, 234, 50) : BORDER, 1));
        return chip;
    }

    /** Milliseconds of the subscription end, or 0 when unknown. */
    private long expiryMillis(String value) {
        String v = value == null ? "" : value.trim();
        if (v.length() < 10) return 0L;

        String[] patterns = new String[] { "yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd'T'HH:mm:ss" };
        for (String pattern : patterns) {
            try {
                if (v.length() >= 19) {
                    Date d = new SimpleDateFormat(pattern, Locale.US).parse(v.substring(0, 19));
                    if (d != null) return d.getTime();
                }
            } catch (Exception ignored) {
            }
        }

        try {
            Date d = new SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(v.substring(0, 10));
            return d == null ? 0L : d.getTime() + 86_399_000L;
        } catch (Exception ignored) {
            return 0L;
        }
    }

    /** Signed in, flagged Premium, and not past its end date. */
    private boolean hasActiveSubscription() {
        if (!StreamixSession.isLoggedIn(this) || !StreamixSession.isPro(this)) return false;
        long end = expiryMillis(StreamixSession.getProExpiresAt(this));
        return end == 0L || end > System.currentTimeMillis();
    }

    private boolean isExpired() {
        long end = expiryMillis(StreamixSession.getProExpiresAt(this));
        return end > 0L && end <= System.currentTimeMillis();
    }

    /**
     * Subscribers do not see plans, the Renew button or (when their plan
     * already includes downloads) the free-download tasks. They come back
     * when the subscription ends or if they never had one.
     */
    private void applyMode() {
        if (plansLabelView == null || bottomBarView == null) return;

        boolean active = hasActiveSubscription();

        boolean showPlans = !active;
        boolean showFree = !active
                || (rewards != null && !rewards.optBoolean("downloads_included", false));

        benefitsLabelView.setText(active ? "YOUR BENEFITS" : "WHAT YOU GET");

        plansLabelView.setVisibility(showPlans ? View.VISIBLE : View.GONE);
        plansContainer.setVisibility(showPlans ? View.VISIBLE : View.GONE);
        bottomBarView.setVisibility(showPlans ? View.VISIBLE : View.GONE);

        freeLabelView.setVisibility(showFree ? View.VISIBLE : View.GONE);
        rewardsContainer.setVisibility(showFree ? View.VISIBLE : View.GONE);

        orDividerView.setVisibility(showPlans && showFree ? View.VISIBLE : View.GONE);
    }

    private View buildOrDivider() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        View left = new View(this);
        left.setBackgroundColor(BORDER);
        row.addView(left, new LinearLayout.LayoutParams(0, 1, 1f));

        TextView or = text("OR", 11, MUTED, true);
        or.setLetterSpacing(0.1f);
        LinearLayout.LayoutParams orParams = wrap();
        orParams.leftMargin = dp(12);
        orParams.rightMargin = dp(12);
        row.addView(or, orParams);

        View right = new View(this);
        right.setBackgroundColor(BORDER);
        row.addView(right, new LinearLayout.LayoutParams(0, 1, 1f));
        return row;
    }

    private int daysLeft(String expiresAt) {
        try {
            String d = dateOnly(expiresAt);
            if (d.length() < 10) return -1;
            Date end = new SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(d);
            long diff = end.getTime() - System.currentTimeMillis();
            return (int) Math.max(0L, (diff + 86_399_999L) / 86_400_000L);
        } catch (Exception ignored) {
            return -1;
        }
    }

    private String dateOnly(String value) {
        String v = value == null ? "" : value.trim();
        return v.length() >= 10 ? v.substring(0, 10) : v;
    }

    // ------------------------------------------------------------------
    // Benefits
    // ------------------------------------------------------------------

    private View buildBenefits() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);

        row.addView(benefitTile(R.drawable.ic_settings_storage_cache, "Downloads", "Watch offline"),
                tileParams(false));
        row.addView(benefitTile(R.drawable.ic_settings_tv_server, "Cast", "Play on your TV"),
                tileParams(true));
        row.addView(benefitTile(R.drawable.ic_settings_player, "Remote", "Control from phone"),
                tileParams(true));
        return row;
    }

    private LinearLayout.LayoutParams tileParams(boolean margin) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (margin) p.leftMargin = dp(8);
        return p;
    }

    private View benefitTile(int iconRes, String title, String subtitle) {
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setPadding(dp(12), dp(12), dp(12), dp(12));
        tile.setBackground(rect(CARD, 12, BORDER, 1));

        FrameLayout iconBox = new FrameLayout(this);
        iconBox.setBackground(rect(ACCENT_DIM, 9, Color.TRANSPARENT, 0));
        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setColorFilter(ACCENT);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iconBox.addView(icon, new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
        tile.addView(iconBox, new LinearLayout.LayoutParams(dp(34), dp(34)));

        LinearLayout.LayoutParams titleParams = wrap();
        titleParams.topMargin = dp(10);
        tile.addView(text(title, 13, TEXT, true), titleParams);

        LinearLayout.LayoutParams subParams = wrap();
        subParams.topMargin = dp(2);
        tile.addView(text(subtitle, 11.5f, MUTED, false), subParams);
        return tile;
    }

    // ------------------------------------------------------------------
    // Bottom bar
    // ------------------------------------------------------------------

    private View buildBottomBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setBackgroundColor(BG);

        View line = new View(this);
        line.setBackgroundColor(BORDER);
        bar.addView(line, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1));

        LinearLayout inner = new LinearLayout(this);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setPadding(dp(16), dp(12), dp(16), dp(10));

        ctaButton = new LinearLayout(this);
        ctaButton.setOrientation(LinearLayout.HORIZONTAL);
        ctaButton.setGravity(Gravity.CENTER);
        ctaButton.setClickable(true);
        ctaButton.setFocusable(true);
        ctaText = text("Continue", 15, ON_ACCENT, true);
        ctaButton.addView(ctaText, wrap());
        pressable(ctaButton);
        ctaButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                continueToCheckout();
            }
        });
        inner.addView(ctaButton, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(50)));

        TextView note = text("Prices are confirmed by Streamix before you pay.", 11.5f, MUTED, false);
        note.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams noteParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        noteParams.topMargin = dp(8);
        inner.addView(note, noteParams);

        bar.addView(inner);
        updateCta();
        return bar;
    }

    // ------------------------------------------------------------------
    // Plans
    // ------------------------------------------------------------------

    private void loadCachedPlans() {
        try {
            SharedPreferences prefs = getSharedPreferences(PAYMENT_CACHE_PREFS, Context.MODE_PRIVATE);
            String raw = prefs.getString(CACHE_SUBSCRIPTION_PLANS, "");
            if (raw != null && !raw.trim().isEmpty()) {
                applyPlans(new JSONObject(raw));
            }
        } catch (Exception ignored) {
        }
    }

    private void loadPlans() {
        if (plansLoading) return;
        plansLoading = true;
        plansError = "";
        renderPlans();

        accountApi.getSubscriptionPlans(new StreamixAccountApiClient.Callback<JSONObject>() {
            @Override
            public void onSuccess(JSONObject root) {
                plansLoading = false;
                if (!applyPlans(root)) {
                    plansError = "No Premium plan is available right now.";
                } else {
                    try {
                        getSharedPreferences(PAYMENT_CACHE_PREFS, Context.MODE_PRIVATE)
                                .edit()
                                .putString(CACHE_SUBSCRIPTION_PLANS, root.toString())
                                .putLong("subscription_plans_at", System.currentTimeMillis())
                                .apply();
                    } catch (Exception ignored) {
                    }
                }
                renderPlans();
            }

            @Override
            public void onError(String error) {
                plansLoading = false;
                if (plans.isEmpty()) {
                    plansError = error != null && !error.trim().isEmpty()
                            ? error
                            : "Could not load plans.";
                }
                renderPlans();
            }
        });
    }

    private boolean applyPlans(JSONObject root) {
        JSONArray array = extractPlansArray(root);
        if (array == null) return false;

        ArrayList<Plan> parsed = new ArrayList<Plan>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.optJSONObject(i);
            if (item == null) continue;

            int id = item.optInt("id", 0);
            if (id <= 0) continue;

            JSONArray options = item.optJSONArray("purchase_options");
            if (options == null) options = item.optJSONArray("purchaseOptions");
            if (options == null || options.length() == 0) continue;

            Plan plan = new Plan();
            plan.id = id;
            plan.name = item.optString("name", "Streamix Premium");
            plan.description = item.optString("description", "");
            plan.billing = billingLabel(
                    item.optString("billingInterval", item.optString("billing_interval", "")),
                    item.optInt("billingIntervalCount", item.optInt("billing_interval_count", 1)));

            JSONObject ent = item.optJSONObject("entitlements");
            plan.hasEntitlements = ent != null;
            if (ent != null) {
                plan.streaming = ent.optBoolean("streaming", true);
                plan.downloads = ent.optBoolean("downloads", false);
                plan.maxQuality = ent.isNull("maxQuality") ? "" : ent.optString("maxQuality", "");
                plan.maxStreams = ent.isNull("maxConcurrentStreams") ? -1 : ent.optInt("maxConcurrentStreams", -1);
                plan.maxDevices = ent.isNull("maxDevices") ? -1 : ent.optInt("maxDevices", -1);
            }
            plan.trialDays = item.isNull("trialDays") ? 0 : item.optInt("trialDays", 0);

            String price = priceLabel(options);
            int split = price.indexOf(" / ");
            plan.pricePrimary = split > 0 ? price.substring(0, split) : price;
            plan.priceSecondary = split > 0 ? price.substring(split + 3) : "";
            parsed.add(plan);
        }

        if (parsed.isEmpty()) return false;

        int keepId = selectedPlan != null ? selectedPlan.id : 0;
        plans.clear();
        plans.addAll(parsed);

        selectedPlan = null;
        for (Plan plan : plans) {
            if (plan.id == keepId) selectedPlan = plan;
        }
        if (selectedPlan == null) selectedPlan = plans.get(0);
        return true;
    }

    private JSONArray extractPlansArray(JSONObject root) {
        if (root == null) return null;

        JSONArray array = root.optJSONArray("plans");
        if (array != null) return array;

        Object data = root.opt("data");
        if (data instanceof JSONArray) return (JSONArray) data;
        if (data instanceof JSONObject) {
            array = ((JSONObject) data).optJSONArray("plans");
            if (array != null) return array;
            array = ((JSONObject) data).optJSONArray("results");
            if (array != null) return array;
        }
        return root.optJSONArray("results");
    }

    private String priceLabel(JSONArray options) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < options.length(); i++) {
            JSONObject option = options.optJSONObject(i);
            if (option == null) continue;

            String display = option.optString("display_amount", option.optString("displayAmount", ""));
            if (display.trim().isEmpty()) {
                String currency = option.optString("currency", "");
                String amount = option.optString("amount", "");
                display = (currency + " " + amount).trim();
            }
            if (display.isEmpty()) continue;

            if (out.length() > 0) out.append(" / ");
            out.append(display);
        }
        return out.toString();
    }

    private String billingLabel(String interval, int count) {
        String value = interval == null ? "" : interval.trim().toLowerCase(Locale.US);
        if (value.isEmpty()) return "";
        int n = Math.max(1, count);
        return n == 1 ? "per " + value : "every " + n + " " + value + "s";
    }

    private void renderPlans() {
        if (plansContainer == null) return;
        plansContainer.removeAllViews();

        if (hasActiveSubscription()) {
            updateCta();
            return;
        }

        if (plans.isEmpty()) {
            if (plansLoading) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                for (int i = 0; i < 3; i++) {
                    View sk = skeletonCard(132);
                    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(132), 1f);
                    if (i > 0) p.leftMargin = dp(8);
                    row.addView(sk, p);
                }
                plansContainer.addView(row);
            } else {
                plansContainer.addView(messageCard(
                        plansError.isEmpty() ? "No plan available." : plansError,
                        "Try again",
                        new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                loadPlans();
                            }
                        }));
            }
            updateCta();
            return;
        }

        int count = plans.size();
        int columns = count <= 3 ? Math.max(1, count) : (count == 4 ? 2 : 3);

        LinearLayout row = null;
        for (int i = 0; i < count; i++) {
            if (i % columns == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setBaselineAligned(false);
                plansContainer.addView(row, marginTop(i == 0 ? 0 : 8));
            }

            LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            if (i % columns > 0) cardParams.leftMargin = dp(8);
            row.addView(planCard(plans.get(i)), cardParams);
        }

        // Keep the last row's cards the same width as the rows above.
        int missing = (columns - (count % columns)) % columns;
        for (int i = 0; i < missing && row != null; i++) {
            View spacer = new View(this);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, 1, 1f);
            p.leftMargin = dp(8);
            row.addView(spacer, p);
        }

        if (selectedPlan != null) {
            View details = buildPlanDetails(selectedPlan);
            plansContainer.addView(details, marginTop(10));

            if (detailsShouldAnimate) {
                detailsShouldAnimate = false;
                details.setAlpha(0f);
                details.setTranslationY(dp(6));
                details.animate().alpha(1f).translationY(0f).setDuration(200L).start();
            }
        }
        updateCta();
    }

    private boolean detailsShouldAnimate;

    /** One selectable plan in the grid. */
    private View planCard(final Plan plan) {
        final boolean selected = selectedPlan != null && selectedPlan.id == plan.id;

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(dp(10), dp(14), dp(10), dp(10));
        card.setClickable(true);
        card.setFocusable(true);
        card.setBackground(PremiumCardBackground.planCard(
                getResources().getDisplayMetrics().density, selected));
        pressable(card);

        TextView name = text(plan.name, 13, TEXT, true);
        name.setGravity(Gravity.CENTER);
        name.setMaxLines(2);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        card.addView(name, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (!plan.billing.isEmpty()) {
            TextView billing = text(plan.billing, 11.5f, MUTED, false);
            billing.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams p = wrap();
            p.topMargin = dp(2);
            card.addView(billing, p);
        }

        TextView price = text(plan.pricePrimary, 18, selected ? ACCENT : TEXT, true);
        price.setGravity(Gravity.CENTER);
        price.setSingleLine(true);
        androidx.core.widget.TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
                price, 12, 18, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        LinearLayout.LayoutParams priceParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        priceParams.topMargin = dp(12);
        card.addView(price, priceParams);

        if (!plan.priceSecondary.isEmpty()) {
            TextView secondary = text(plan.priceSecondary, 11.5f, MUTED, false);
            secondary.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams p = wrap();
            p.topMargin = dp(1);
            card.addView(secondary, p);
        }

        // Pushes the pill to the bottom so every card in a row lines up.
        card.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1f));

        TextView pill = text(selected ? "\u2713  Selected" : "View details", 11.5f,
                selected ? ON_ACCENT : VALUE, true);
        pill.setGravity(Gravity.CENTER);
        pill.setBackground(rect(selected ? ACCENT : CARD_ALT, 8, selected ? ACCENT : BORDER, 1));
        LinearLayout.LayoutParams pillParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(30));
        pillParams.topMargin = dp(12);
        card.addView(pill, pillParams);

        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (selectedPlan != null && selectedPlan.id == plan.id) return;
                selectedPlan = plan;
                detailsShouldAnimate = true;
                renderPlans();
            }
        });
        return card;
    }

    /** What the selected plan allows, taken from the plan's own entitlements. */
    private View buildPlanDetails(Plan plan) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setBackground(PremiumCardBackground.detailsPanel(
                getResources().getDisplayMetrics().density));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.addView(text(plan.name, 15, TEXT, true));
        if (!plan.billing.isEmpty()) {
            LinearLayout.LayoutParams p = wrap();
            p.topMargin = dp(1);
            titles.addView(text(plan.billing, 12, MUTED, false), p);
        }
        head.addView(titles, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        String prices = plan.pricePrimary
                + (plan.priceSecondary.isEmpty() ? "" : "  \u00B7  " + plan.priceSecondary);
        head.addView(text(prices, 13, ACCENT, true), wrap());
        card.addView(head);

        if (!plan.description.isEmpty()) {
            TextView desc = text(plan.description, 12.5f, VALUE, false);
            desc.setLineSpacing(0f, 1.1f);
            card.addView(desc, marginTop(10));
        }

        View line = new View(this);
        line.setBackgroundColor(BORDER);
        LinearLayout.LayoutParams lineParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1);
        lineParams.topMargin = dp(12);
        card.addView(line, lineParams);

        card.addView(sectionLabel("THIS PLAN INCLUDES"), marginTop(12));

        boolean any = false;

        if (plan.hasEntitlements) {
            if (plan.streaming) {
                card.addView(featureRow("Streaming in Streamix", true), marginTop(9));
                any = true;
            }

            card.addView(featureRow(
                    plan.downloads ? "Offline downloads" : "Offline downloads not included",
                    plan.downloads), marginTop(any ? 7 : 9));
            any = true;

            String quality = qualityLabel(plan.maxQuality);
            if (!quality.isEmpty()) {
                card.addView(featureRow(quality, true), marginTop(7));
            }
            if (plan.maxStreams > 0) {
                card.addView(featureRow(
                        plan.maxStreams + (plan.maxStreams == 1 ? " stream at a time" : " streams at the same time"),
                        true), marginTop(7));
            }
            if (plan.maxDevices > 0) {
                card.addView(featureRow(
                        "Up to " + plan.maxDevices + (plan.maxDevices == 1 ? " device" : " devices"),
                        true), marginTop(7));
            }
        }

        if (plan.trialDays > 0) {
            card.addView(featureRow(plan.trialDays + "-day free trial", true), marginTop(any ? 7 : 9));
            any = true;
        }

        if (!any && !plan.hasEntitlements) {
            card.addView(text("Full details are shown at checkout.", 12.5f, MUTED, false), marginTop(9));
        }

        return card;
    }

    private View featureRow(String label, boolean included) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        TextView mark = text(included ? "\u2713" : "\u2013", 11, included ? ON_ACCENT : MUTED, true);
        mark.setGravity(Gravity.CENTER);
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(included ? ACCENT : CARD_ALT);
        if (!included) dot.setStroke(dp(1), BORDER);
        mark.setBackground(dot);
        row.addView(mark, new LinearLayout.LayoutParams(dp(18), dp(18)));

        TextView t = text(label, 13, included ? TEXT : MUTED, false);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        p.leftMargin = dp(10);
        row.addView(t, p);
        return row;
    }

    private String qualityLabel(String value) {
        String v = value == null ? "" : value.trim().toLowerCase(Locale.US);
        if (v.isEmpty()) return "";
        if (v.equals("2160") || v.equals("2160p") || v.equals("4k")) return "Up to 4K quality";
        String digits = v.replace("p", "");
        return digits.matches("\\d{3,4}") ? "Up to " + digits + "p quality" : "";
    }

    private void updateCta() {
        if (ctaText == null || ctaButton == null) return;

        boolean ready = selectedPlan != null;
        String label = "Continue";
        if (ready && !selectedPlan.pricePrimary.isEmpty()) {
            label += "  \u00B7  " + selectedPlan.pricePrimary;
        }
        ctaText.setText(ready ? label : "Plans unavailable");
        ctaText.setTextColor(ready ? ON_ACCENT : MUTED);
        ctaButton.setBackground(rect(ready ? ACCENT : CARD_ALT, 11, ready ? ACCENT : BORDER, 1));
        ctaButton.setEnabled(ready);
    }

    private void continueToCheckout() {
        if (selectedPlan == null) return;

        if (!StreamixSession.isLoggedIn(this)) {
            Toast.makeText(this, "Please sign in to continue.", Toast.LENGTH_SHORT).show();
            startActivity(new Intent(this, LoginActivity.class));
            return;
        }

        Intent intent = new Intent(this, PaymentActivity.class);
        intent.putExtra(PaymentActivity.EXTRA_PAYMENT_PURPOSE, PaymentActivity.PURPOSE_SUBSCRIPTION);
        intent.putExtra(PaymentActivity.EXTRA_PLAN_ID, selectedPlan.id);
        intent.putExtra(PaymentActivity.EXTRA_DISPLAY_TITLE, selectedPlan.name);
        if (!selectedPlan.description.isEmpty()) {
            intent.putExtra(PaymentActivity.EXTRA_DISPLAY_SUBTITLE, selectedPlan.description);
        }
        startActivityForResult(intent, REQUEST_CHECKOUT);
    }

    // ------------------------------------------------------------------
    // Rewards
    // ------------------------------------------------------------------

    private void loadRewards() {
        if (!StreamixSession.isLoggedIn(this)) {
            renderRewards();
            return;
        }
        if (rewardsLoading) return;

        rewardsLoading = true;
        rewardsError = "";
        renderRewards();

        accountApi.getRewards(new StreamixAccountApiClient.Callback<JSONObject>() {
            @Override
            public void onSuccess(JSONObject root) {
                rewardsLoading = false;
                rewards = StreamixRewards.unwrap(root);
                renderHero();
                renderRewards();
                focusRewardsIfRequested();
            }

            @Override
            public void onError(String error) {
                rewardsLoading = false;
                rewardsError = friendlyRewardsError(error);
                renderRewards();
            }
        });
    }

    private String friendlyRewardsError(String error) {
        String e = error == null ? "" : error.trim();
        if (e.isEmpty() || e.equalsIgnoreCase("Route not found.")) {
            return "Daily tasks are not available on this server yet.";
        }
        return e;
    }

    private void focusRewardsIfRequested() {
        if (focusDone || !getIntent().getBooleanExtra(EXTRA_FOCUS_REWARDS, false)) return;
        focusDone = true;
        scroll.postDelayed(new Runnable() {
            @Override
            public void run() {
                scroll.smoothScrollTo(0, Math.max(0, rewardsContainer.getTop() - dp(48)));
            }
        }, 380L);
    }

    private void renderRewards() {
        if (rewardsContainer == null) return;
        stopPulse();
        rewardsContainer.removeAllViews();

        if (!StreamixSession.isLoggedIn(this)) {
            rewardsContainer.addView(messageCard(
                    "Sign in to earn a free download every day.",
                    "Sign in",
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            startActivity(new Intent(PremiumActivity.this, LoginActivity.class));
                        }
                    }));
            return;
        }

        if (rewards == null) {
            if (rewardsLoading) {
                rewardsContainer.addView(skeletonCard(190));
            } else {
                rewardsContainer.addView(messageCard(
                        rewardsError.isEmpty() ? "Daily tasks are unavailable right now." : rewardsError,
                        "Try again",
                        new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                loadRewards();
                            }
                        }));
            }
            return;
        }

        final boolean animate = !rewardsAnimated;
        rewardsAnimated = true;

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(14), dp(14), dp(14));
        card.setBackground(PremiumCardBackground.freeAccess(
                getResources().getDisplayMetrics().density));

        card.addView(text("Earn a free download", 15, TEXT, true));
        TextView sub = text("Check in and watch for 10 minutes today to unlock one free download.",
                12.5f, MUTED, false);
        LinearLayout.LayoutParams subParams = wrap();
        subParams.topMargin = dp(3);
        card.addView(sub, subParams);

        card.addView(buildTimeline(), marginTop(18));

        JSONArray tasks = rewards.optJSONArray("tasks");
        if (tasks != null) {
            for (int i = 0; i < tasks.length(); i++) {
                JSONObject task = tasks.optJSONObject(i);
                if (task != null) card.addView(taskRow(task, animate), marginTop(i == 0 ? 14 : 0));
            }
        }

        card.addView(buildClaimButton(), marginTop(14));

        card.addView(text(
                "A free download is applied automatically to your next download. Tasks reset every day.",
                11.5f, MUTED, false), marginTop(10));

        rewardsContainer.addView(card);
    }

    /** Seven connected nodes: done, today (pulsing), upcoming, and the day-7 bonus. */
    private View buildTimeline() {
        JSONArray week = rewards.optJSONArray("week");
        int streak = rewards.optInt("streak", 0);

        boolean[] done = new boolean[7];
        boolean[] bonus = new boolean[7];
        for (int i = 0; i < 7; i++) {
            JSONObject day = week != null ? week.optJSONObject(i) : null;
            done[i] = day != null ? day.optBoolean("done", false) : i < (streak % 8);
            bonus[i] = day != null ? day.optBoolean("bonus", i == 6) : i == 6;
        }

        boolean checkedInToday = false;
        JSONArray tasks = rewards.optJSONArray("tasks");
        if (tasks != null) {
            for (int i = 0; i < tasks.length(); i++) {
                JSONObject t = tasks.optJSONObject(i);
                if (t != null && "checkin".equals(t.optString("id")) && t.optBoolean("done", false)) {
                    checkedInToday = true;
                }
            }
        }

        int next = -1;
        if (!checkedInToday) {
            for (int i = 0; i < 7; i++) {
                if (!done[i]) {
                    next = i;
                    break;
                }
            }
        }

        LinearLayout strip = new LinearLayout(this);
        strip.setOrientation(LinearLayout.HORIZONTAL);

        for (int i = 0; i < 7; i++) {
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);

            FrameLayout track = new FrameLayout(this);

            LinearLayout lines = new LinearLayout(this);
            lines.setOrientation(LinearLayout.HORIZONTAL);

            View left = new View(this);
            View right = new View(this);
            boolean leftOn = i > 0 && done[i - 1] && done[i];
            boolean rightOn = i < 6 && done[i] && done[i + 1];
            left.setBackgroundColor(i == 0 ? Color.TRANSPARENT : (leftOn ? ACCENT : BORDER));
            right.setBackgroundColor(i == 6 ? Color.TRANSPARENT : (rightOn ? ACCENT : BORDER));
            lines.addView(left, new LinearLayout.LayoutParams(0, dp(2), 1f));
            lines.addView(right, new LinearLayout.LayoutParams(0, dp(2), 1f));
            track.addView(lines, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(2), Gravity.CENTER_VERTICAL));

            TextView node = new TextView(this);
            node.setGravity(Gravity.CENTER);
            node.setTextSize(11f);
            node.setTypeface(Typeface.DEFAULT, Typeface.BOLD);

            GradientDrawable shape = new GradientDrawable();
            shape.setShape(GradientDrawable.OVAL);

            if (done[i]) {
                shape.setColor(ACCENT);
                node.setText("\u2713");
                node.setTextColor(ON_ACCENT);
            } else if (i == next) {
                shape.setColor(Color.rgb(20, 23, 11));
                shape.setStroke(dp(2), ACCENT);
                node.setText(String.valueOf(i + 1));
                node.setTextColor(ACCENT);
            } else if (bonus[i]) {
                shape.setColor(CARD_ALT);
                shape.setStroke(dp(1), Color.rgb(96, 104, 40));
                node.setText("+1");
                node.setTextColor(ACCENT);
            } else {
                shape.setColor(CARD_ALT);
                shape.setStroke(dp(1), BORDER);
                node.setText(String.valueOf(i + 1));
                node.setTextColor(MUTED);
            }
            node.setBackground(shape);

            track.addView(node, new FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER));
            if (i == next) startPulse(node);

            cell.addView(track, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(28)));

            TextView label = text(i == 6 ? "Bonus" : "Day " + (i + 1), 10.5f,
                    done[i] ? VALUE : MUTED, false);
            LinearLayout.LayoutParams labelParams = wrap();
            labelParams.topMargin = dp(5);
            cell.addView(label, labelParams);

            strip.addView(cell, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        return strip;
    }

    private View taskRow(final JSONObject task, boolean animate) {
        final String id = task.optString("id", "");
        boolean done = task.optBoolean("done", false);
        int target = Math.max(1, task.optInt("target", 1));
        int progress = Math.min(target, task.optInt("progress", done ? target : 0));
        String unit = task.optString("unit", "");

        LinearLayout wrapper = new LinearLayout(this);
        wrapper.setOrientation(LinearLayout.VERTICAL);

        View line = new View(this);
        line.setBackgroundColor(BORDER);
        wrapper.addView(line, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(12), 0, dp(12));

        RingView ring = new RingView(this);
        ring.setState(progress / (float) target, done, animate);
        row.addView(ring, new LinearLayout.LayoutParams(dp(34), dp(34)));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams colParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        colParams.leftMargin = dp(12);
        colParams.rightMargin = dp(8);

        col.addView(text(task.optString("title", "Task"), 14, TEXT, true));

        String detail = task.optString("description", "");
        if (target > 1) {
            detail = progress + " of " + target + (unit.isEmpty() ? "" : " " + unit);
        }
        if (!detail.isEmpty()) {
            LinearLayout.LayoutParams p = wrap();
            p.topMargin = dp(1);
            col.addView(text(detail, 12, MUTED, false), p);
        }
        row.addView(col, colParams);

        boolean actionable = "checkin".equals(id) && !done;

        TextView state = text(
                done ? "Done" : (actionable ? "Check in" : "In progress"),
                12.5f,
                done ? SUCCESS : (actionable ? ON_ACCENT : MUTED),
                true);
        state.setGravity(Gravity.CENTER);
        state.setPadding(dp(14), 0, dp(14), 0);

        if (actionable) {
            state.setBackground(rect(ACCENT, 8, ACCENT, 1));
            state.setClickable(true);
            state.setFocusable(true);
            pressable(state);
            state.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    doCheckIn();
                }
            });
        }

        LinearLayout.LayoutParams stateParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(32));
        row.addView(state, stateParams);

        wrapper.addView(row);
        return wrapper;
    }

    private View buildClaimButton() {
        boolean claimable = rewards.optBoolean("reward_claimable", false);
        boolean claimedToday = rewards.optBoolean("reward_claimed_today", false);

        String label;
        if (rewardsBusy) label = "Please wait\u2026";
        else if (claimedToday) label = "Claimed today \u2013 come back tomorrow";
        else if (claimable) label = "Claim free download";
        else label = "Finish today\u2019s tasks to claim";

        final boolean enabled = claimable && !claimedToday && !rewardsBusy;

        LinearLayout button = new LinearLayout(this);
        button.setGravity(Gravity.CENTER);
        button.setClickable(enabled);
        button.setFocusable(enabled);
        button.setBackground(enabled
                ? rect(ACCENT, 11, ACCENT, 1)
                : rect(CARD_ALT, 11, BORDER, 1));
        button.addView(text(label, 14, enabled ? ON_ACCENT : MUTED, true), wrap());
        button.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46)));

        if (enabled) {
            pressable(button);
            button.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    doClaim();
                }
            });
        }
        return button;
    }

    private void doCheckIn() {
        if (rewardsBusy) return;
        rewardsBusy = true;
        renderRewards();

        accountApi.rewardsCheckIn(new StreamixAccountApiClient.Callback<JSONObject>() {
            @Override
            public void onSuccess(JSONObject root) {
                rewardsBusy = false;
                rewards = StreamixRewards.unwrap(root);
                renderHero();
                renderRewards();
            }

            @Override
            public void onError(String error) {
                rewardsBusy = false;
                renderRewards();
                toast(error, "Could not check in. Try again.");
            }
        });
    }

    private void doClaim() {
        if (rewardsBusy) return;
        rewardsBusy = true;
        renderRewards();

        accountApi.rewardsClaim(new StreamixAccountApiClient.Callback<JSONObject>() {
            @Override
            public void onSuccess(JSONObject root) {
                rewardsBusy = false;
                rewards = StreamixRewards.unwrap(root);
                renderHero();
                renderRewards();
                Toast.makeText(PremiumActivity.this,
                        "Free download added. It will be used on your next download.",
                        Toast.LENGTH_LONG).show();
            }

            @Override
            public void onError(String error) {
                rewardsBusy = false;
                renderRewards();
                toast(error, "Could not claim right now. Try again.");
            }
        });
    }

    private void toast(String message, String fallback) {
        Toast.makeText(this,
                message != null && !message.trim().isEmpty() ? message : fallback,
                Toast.LENGTH_LONG).show();
    }

    // ------------------------------------------------------------------
    // Pulse (today's node)
    // ------------------------------------------------------------------

    private void startPulse(final View node) {
        stopPulse();
        pulse = ValueAnimator.ofFloat(1f, 1.12f);
        pulse.setDuration(900L);
        pulse.setRepeatMode(ValueAnimator.REVERSE);
        pulse.setRepeatCount(ValueAnimator.INFINITE);
        pulse.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float v = (Float) animation.getAnimatedValue();
                node.setScaleX(v);
                node.setScaleY(v);
            }
        });
        pulse.start();
    }

    private void stopPulse() {
        if (pulse != null) {
            pulse.cancel();
            pulse = null;
        }
    }

    // ------------------------------------------------------------------
    // Progress ring
    // ------------------------------------------------------------------

    private static final class RingView extends View {

        private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF bounds = new RectF();
        private final Path check = new Path();

        private float progress;
        private boolean done;

        RingView(Context context) {
            super(context);

            float density = context.getResources().getDisplayMetrics().density;

            track.setStyle(Paint.Style.STROKE);
            track.setStrokeWidth(3f * density);
            track.setColor(Color.rgb(38, 38, 46));

            arc.setStyle(Paint.Style.STROKE);
            arc.setStrokeWidth(3f * density);
            arc.setStrokeCap(Paint.Cap.ROUND);
            arc.setColor(ACCENT);

            fill.setStyle(Paint.Style.FILL);
            fill.setColor(ACCENT);

            tick.setStyle(Paint.Style.STROKE);
            tick.setStrokeWidth(2.2f * density);
            tick.setStrokeCap(Paint.Cap.ROUND);
            tick.setStrokeJoin(Paint.Join.ROUND);
            tick.setColor(ON_ACCENT);
        }

        void setState(float target, boolean isDone, boolean animate) {
            done = isDone;
            final float to = Math.max(0f, Math.min(1f, target));

            if (!animate) {
                progress = to;
                invalidate();
                return;
            }

            ValueAnimator animator = ValueAnimator.ofFloat(0f, to);
            animator.setDuration(650L);
            animator.setInterpolator(new DecelerateInterpolator());
            animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator animation) {
                    progress = (Float) animation.getAnimatedValue();
                    invalidate();
                }
            });
            animator.start();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            float inset = track.getStrokeWidth() / 2f + 1f;
            bounds.set(inset, inset, w - inset, h - inset);

            if (done) {
                canvas.drawOval(bounds, fill);

                check.reset();
                check.moveTo(w * 0.30f, h * 0.52f);
                check.lineTo(w * 0.44f, h * 0.66f);
                check.lineTo(w * 0.70f, h * 0.36f);
                canvas.drawPath(check, tick);
                return;
            }

            canvas.drawOval(bounds, track);
            if (progress > 0.001f) {
                canvas.drawArc(bounds, -90f, 360f * progress, false, arc);
            }
        }
    }

    // ------------------------------------------------------------------
    // View helpers
    // ------------------------------------------------------------------

    private void pressable(final View view) {
        view.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    v.animate().scaleX(0.985f).scaleY(0.985f).setDuration(90L).start();
                } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    v.animate().scaleX(1f).scaleY(1f).setDuration(140L).start();
                }
                return false;
            }
        });
    }

    private View skeletonCard(int heightDp) {
        View view = new View(this);
        view.setBackground(rect(CARD, 12, BORDER, 1));
        view.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(heightDp)));
        view.setAlpha(0.6f);
        view.animate().alpha(1f).setDuration(700L).start();
        return view;
    }

    private View messageCard(String message, String actionLabel, View.OnClickListener action) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(14), dp(14), dp(14));
        card.setBackground(rect(CARD, 12, BORDER, 1));

        card.addView(text(message, 13.5f, VALUE, false));

        if (actionLabel != null && action != null) {
            TextView button = text(actionLabel, 13.5f, ACCENT, true);
            button.setPadding(0, dp(10), dp(12), dp(4));
            button.setClickable(true);
            button.setFocusable(true);
            button.setOnClickListener(action);
            card.addView(button, wrap());
        }
        return card;
    }

    private TextView sectionLabel(String label) {
        TextView view = text(label, 11, MUTED, true);
        view.setLetterSpacing(0.1f);
        return view;
    }

    private LinearLayout.LayoutParams marginTop(int topDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(topDp);
        return params;
    }

    private LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private TextView text(String value, float size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private GradientDrawable rect(int fill, float radiusDp, int stroke, float strokeDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0f) drawable.setStroke(Math.max(1, Math.round(dp(strokeDp))), stroke);
        return drawable;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
