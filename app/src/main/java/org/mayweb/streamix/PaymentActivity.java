package org.mayweb.streamix;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.LinearInterpolator;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.bumptech.glide.Glide;
import com.airbnb.lottie.LottieAnimationView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Locale;

/**
 * Provider-neutral Streamix hosted checkout screen.
 *
 * Security/architecture rules:
 * - provider options, price and currency come only from Streamix PHP;
 * - Android never converts NGN/USD and never sends an amount or currency;
 * - new Android checkout requests always send an explicit provider;
 * - closing a Custom Tab/browser is not payment proof;
 * - subscription access is confirmed only by /subscription/status;
 * - download access is confirmed by DownloadActivity through /downloads/access.
 */
public class PaymentActivity extends AppCompatActivity {

    public static final String PURPOSE_SUBSCRIPTION = "subscription";
    public static final String PURPOSE_DOWNLOAD = "download";

    public static final String EXTRA_PAYMENT_PURPOSE = "payment_purpose";
    public static final String EXTRA_PLAN_ID = "plan_id";
    public static final String EXTRA_DISPLAY_TITLE = "display_title";
    public static final String EXTRA_DISPLAY_SUBTITLE = "display_subtitle";
    public static final String EXTRA_ARTWORK_URL = "artwork_url";

    /** Legacy only. New code never trusts or displays caller-provided price. */
    public static final String EXTRA_AMOUNT_TEXT = "amount_text";

    public static final String EXTRA_MEDIA_TYPE = "media_type";
    public static final String EXTRA_TMDB_ID = "tmdb_id";
    public static final String EXTRA_SEASON_NUMBER = "season_number";
    public static final String EXTRA_EPISODE_NUMBER = "episode_number";
    public static final String EXTRA_EPISODE_TMDB_ID = "episode_tmdb_id";

    /** Server purchase_options JSON array passed by Profile/Download Activity. */
    public static final String EXTRA_PURCHASE_OPTIONS_JSON = "purchase_options_json";

    /** True only when Streamix itself confirmed subscription access. */
    public static final String EXTRA_PAYMENT_SUCCESS = "payment_success";

    /**
     * Means the hosted checkout was opened and the user returned to Streamix.
     * It is deliberately NOT evidence that payment succeeded.
     */
    public static final String EXTRA_PAYMENT_RETURNED = "payment_returned";

    public static final String EXTRA_CHECKOUT_REFERENCE = "checkout_reference";
    public static final String EXTRA_PAYMENT_PROVIDER = "payment_provider";

    private static final String STATE_REFERENCE = "payment_reference";
    private static final String STATE_REDIRECT_URL = "payment_redirect_url";
    private static final String STATE_BROWSER_OPENED = "payment_browser_opened";
    private static final String STATE_BROWSER_LAUNCHED_ONCE = "payment_browser_launched_once";
    private static final String STATE_BROWSER_PAUSE_OBSERVED = "payment_browser_pause_observed";
    private static final String STATE_PROVIDER = "payment_provider";
    private static final String STATE_AMOUNT = "payment_amount";
    private static final String STATE_OPTIONS = "payment_options";
    private static final String STATE_PLAN_ID = "payment_plan_id";
    private static final String STATE_DOWNLOAD_VERIFY_ATTEMPT = "download_verify_attempt";

    private static final int SUBSCRIPTION_STATUS_MAX_POLLS = 6;
    private static final long SUBSCRIPTION_STATUS_POLL_DELAY_MS = 1500L;

    /*
     * Hosted checkout return can race the provider/webhook. For downloads,
     * retry the authoritative verification itself (not only /downloads/access)
     * before handing control back to DownloadActivity.
     */
    private static final int DOWNLOAD_VERIFY_MAX_POLLS = 6;
    private static final long DOWNLOAD_VERIFY_POLL_DELAY_MS = 1500L;

    private static final String PAYMENT_CACHE_PREFS = "streamix_payment_cache";
    private static final String CACHE_SUBSCRIPTION_PLANS = "subscription_plans_json";
    private static final String CACHE_SUBSCRIPTION_PLANS_AT = "subscription_plans_at";
    private static final long SUBSCRIPTION_PLAN_CACHE_MAX_AGE_MS = 15L * 60L * 1000L;

    private static final String PAYMENT_RETURN_HOST = "api.streamix-app.online";
    private static final String PAYMENT_RETURN_PATH = "/app/payment/return";

    private StreamixAccountApiClient accountApi;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private View backButton;
    private TextView titleView;
    private TextView subtitleView;
    private TextView purposeBadge;
    private TextView amountView;
    private ImageView artworkView;
    private View artworkShell;
    private LinearLayout providerContainer;
    private TextView secureMessage;
    private TextView primaryButton;
    private TextView verifyButton;
    private TextView statusView;
    private ProgressBar progressBar;
    private LinearLayout paymentEmptyState;
    private LottieAnimationView paymentEmptyLottie;
    private TextView paymentEmptyTitle;
    private TextView paymentEmptyMessage;
    private TextView paymentEmptyAction;

    private String purpose = PURPOSE_SUBSCRIPTION;
    private int planId = 0;
    private String displayTitle = "";
    private String displaySubtitle = "";
    private String artworkUrl = "";

    private String mediaType = "movie";
    private int tmdbId = 0;
    private int seasonNumber = -1;
    private int episodeNumber = 0;
    private int episodeTmdbId = 0;

    private final ArrayList<PurchaseOption> purchaseOptions = new ArrayList<>();
    private final ArrayList<SubscriptionPlan> subscriptionPlans = new ArrayList<>();
    private final ArrayList<ShimmerBarView> shimmerBars = new ArrayList<>();

    private String purchaseOptionsJson = "";
    private PurchaseOption selectedOption;
    private SubscriptionPlan selectedPlan;
    private ValueAnimator shimmerAnimator;

    private String checkoutReference = "";
    private String redirectUrl = "";
    private String paymentProvider = "";
    private String authoritativeAmountText = "";

    private boolean browserOpened = false;
    private boolean browserLaunchedOnce = false;
    private boolean browserPauseObserved = false;
    private boolean requestRunning = false;
    private boolean handlingBrowserReturn = false;
    private boolean paymentReturnIntent = false;
    private boolean subscriptionPlansLoading = false;
    private boolean subscriptionLoadFailed = false;
    private int subscriptionStatusPollAttempt = 0;
    private int downloadVerificationPollAttempt = 0;

    private static final class PurchaseOption {
        final String provider;
        final String currency;
        final String amount;
        final String displayAmount;

        PurchaseOption(String provider, String currency, String amount, String displayAmount) {
            this.provider = cleanStatic(provider).toLowerCase(Locale.US);
            this.currency = cleanStatic(currency).toUpperCase(Locale.US);
            this.amount = cleanStatic(amount);
            this.displayAmount = cleanStatic(displayAmount);
        }

        String providerName() {
            if ("paystack".equals(provider)) return "Paystack";
            if ("lemonsqueezy".equals(provider) || "lemon_squeezy".equals(provider)) {
                return "Lemon Squeezy";
            }
            return provider.isEmpty() ? "Payment provider" : provider;
        }

        String providerLetter() {
            if ("paystack".equals(provider)) return "P";
            if ("lemonsqueezy".equals(provider) || "lemon_squeezy".equals(provider)) return "L";
            return "S";
        }

        String detail() {
            if ("paystack".equals(provider)) return "Naira payment • NGN";
            if ("lemonsqueezy".equals(provider) || "lemon_squeezy".equals(provider)) {
                return "International payment • USD";
            }
            return currency.isEmpty() ? "Secure hosted checkout" : "Secure checkout • " + currency;
        }

        String safeDisplayAmount() {
            if (!displayAmount.isEmpty()) return displayAmount;
            return formatAmountStatic(currency, amount);
        }
    }


    private static final class SubscriptionPlan {
        final int id;
        final String name;
        final String description;
        final String billingLabel;
        final ArrayList<PurchaseOption> options;

        SubscriptionPlan(
                int id,
                String name,
                String description,
                String billingLabel,
                ArrayList<PurchaseOption> options
        ) {
            this.id = id;
            this.name = cleanStatic(name);
            this.description = cleanStatic(description);
            this.billingLabel = cleanStatic(billingLabel);
            this.options = options != null ? options : new ArrayList<>();
        }

        String displayAmounts() {
            StringBuilder result = new StringBuilder();
            for (PurchaseOption option : options) {
                String amount = option != null ? option.safeDisplayAmount() : "";
                if (amount.isEmpty()) continue;
                if (result.length() > 0) result.append(" / ");
                result.append(amount);
            }
            return result.toString();
        }
    }

    /** Lightweight dependency-free shimmer bar used while plans are loading. */
    private static final class ShimmerBarView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Matrix gradientMatrix = new Matrix();
        private LinearGradient gradient;
        private float shimmerProgress = -1f;
        private float radiusPx = 12f;

        ShimmerBarView(Activity context) {
            super(context);
            setWillNotDraw(false);
        }

        void setRadiusPx(float radiusPx) {
            this.radiusPx = radiusPx;
        }

        void setShimmerProgress(float progress) {
            shimmerProgress = progress;
            invalidate();
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (w <= 0) return;
            gradient = new LinearGradient(
                    0f,
                    0f,
                    Math.max(1, w),
                    0f,
                    new int[]{
                            Color.parseColor("#16171A"),
                            Color.parseColor("#292B30"),
                            Color.parseColor("#16171A")
                    },
                    new float[]{0f, 0.5f, 1f},
                    Shader.TileMode.CLAMP
            );
            paint.setShader(gradient);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (gradient == null) return;
            gradientMatrix.reset();
            gradientMatrix.setTranslate(getWidth() * shimmerProgress, 0f);
            gradient.setLocalMatrix(gradientMatrix);
            canvas.drawRoundRect(
                    0f,
                    0f,
                    getWidth(),
                    getHeight(),
                    radiusPx,
                    radiusPx,
                    paint
            );
        }
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        configureWindow();
        setContentView(R.layout.payment);
        bindViews();

        accountApi = new StreamixAccountApiClient(this);
        readIntent();

        if (savedInstanceState != null) {
            checkoutReference = clean(savedInstanceState.getString(STATE_REFERENCE));
            redirectUrl = clean(savedInstanceState.getString(STATE_REDIRECT_URL));
            paymentProvider = clean(savedInstanceState.getString(STATE_PROVIDER)).toLowerCase(Locale.US);
            authoritativeAmountText = clean(savedInstanceState.getString(STATE_AMOUNT));
            browserOpened = savedInstanceState.getBoolean(STATE_BROWSER_OPENED, false);
            browserLaunchedOnce = savedInstanceState.getBoolean(STATE_BROWSER_LAUNCHED_ONCE, false);
            browserPauseObserved = savedInstanceState.getBoolean(STATE_BROWSER_PAUSE_OBSERVED, false);
            planId = savedInstanceState.getInt(STATE_PLAN_ID, planId);
            downloadVerificationPollAttempt =
                    savedInstanceState.getInt(STATE_DOWNLOAD_VERIFY_ATTEMPT, 0);
            String savedOptions = clean(savedInstanceState.getString(STATE_OPTIONS));
            if (!savedOptions.isEmpty()) purchaseOptionsJson = savedOptions;
        }

        paymentReturnIntent = applyPaymentReturnUri(
                getIntent() != null ? getIntent().getData() : null
        );

        parsePurchaseOptions();
        restoreSelectedOption();
        bindContent();
        bindActions();

        if (!StreamixSession.isLoggedIn(this)) {
            if (paymentReturnIntent && getIntent() != null && getIntent().getData() != null) {
                StreamixDeepLinkStore.savePendingPaymentUri(
                        this,
                        getIntent().getData().toString()
                );
            }

            Toast.makeText(this, "Please sign in to continue.", Toast.LENGTH_SHORT).show();
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }

        if (paymentReturnIntent) {
            renderPurchaseOptions();
            renderSelectedOption();
            updateCheckoutUi();
            statusView.setText("Confirming payment securely with Streamix…");
            mainHandler.post(new Runnable() {
                @Override
                public void run() {
                    beginAuthoritativeReturnVerification(true);
                }
            });
            return;
        }

        if (PURPOSE_SUBSCRIPTION.equals(purpose)) {
            boolean hasCallerSnapshot = planId > 0 && !purchaseOptions.isEmpty();
            boolean hasCachedSnapshot = false;

            if (!hasCallerSnapshot) {
                hasCachedSnapshot = applyCachedSubscriptionPlans();
            }

            if (hasCallerSnapshot || hasCachedSnapshot) {
                renderPurchaseOptions();
                renderSelectedOption();
                updateCheckoutUi();
                loadSubscriptionPlans(true);
            } else {
                loadSubscriptionPlans(false);
            }
            return;
        }

        renderPurchaseOptions();
        renderSelectedOption();
        updateCheckoutUi();

        if (purchaseOptions.isEmpty()) {
            showError("No payment method is currently available for this purchase.");
            showPaymentEmptyState(
                    "Payment methods unavailable",
                    "No secure payment method is currently available for this purchase."
            );
            primaryButton.setEnabled(false);
            primaryButton.setAlpha(0.45f);
        }
    }

    private void configureWindow() {
        Window window = getWindow();
        window.setStatusBarColor(Color.BLACK);
        window.setNavigationBarColor(Color.BLACK);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    }

    private void bindViews() {
        backButton = findViewById(R.id.paymentBack);
        titleView = findViewById(R.id.paymentTitle);
        subtitleView = findViewById(R.id.paymentSubtitle);
        purposeBadge = findViewById(R.id.paymentPurposeBadge);
        amountView = findViewById(R.id.paymentAmount);
        artworkShell = findViewById(R.id.paymentArtworkShell);
        artworkView = findViewById(R.id.paymentArtwork);
        providerContainer = findViewById(R.id.linear24);
        secureMessage = findViewById(R.id.paymentSecureMessage);
        primaryButton = findViewById(R.id.paymentPrimaryButton);
        verifyButton = findViewById(R.id.paymentVerifyButton);
        statusView = findViewById(R.id.paymentStatus);
        progressBar = findViewById(R.id.paymentProgress);
        paymentEmptyState = findViewById(R.id.paymentEmptyState);
        paymentEmptyLottie = findViewById(R.id.paymentEmptyLottie);
        paymentEmptyTitle = findViewById(R.id.paymentEmptyTitle);
        paymentEmptyMessage = findViewById(R.id.paymentEmptyMessage);
        paymentEmptyAction = findViewById(R.id.paymentEmptyAction);
    }

    private void readIntent() {
        Intent intent = getIntent();
        if (intent == null) return;

        String receivedPurpose = clean(intent.getStringExtra(EXTRA_PAYMENT_PURPOSE));
        purpose = PURPOSE_DOWNLOAD.equalsIgnoreCase(receivedPurpose)
                ? PURPOSE_DOWNLOAD
                : PURPOSE_SUBSCRIPTION;

        planId = intent.getIntExtra(EXTRA_PLAN_ID, 0);
        displayTitle = clean(intent.getStringExtra(EXTRA_DISPLAY_TITLE));
        displaySubtitle = clean(intent.getStringExtra(EXTRA_DISPLAY_SUBTITLE));
        artworkUrl = clean(intent.getStringExtra(EXTRA_ARTWORK_URL));

        // Never trust EXTRA_AMOUNT_TEXT. purchase_options + checkout response are authoritative.
        purchaseOptionsJson = clean(intent.getStringExtra(EXTRA_PURCHASE_OPTIONS_JSON));

        mediaType = clean(intent.getStringExtra(EXTRA_MEDIA_TYPE));
        if (!"tv".equalsIgnoreCase(mediaType)) mediaType = "movie";

        tmdbId = intent.getIntExtra(EXTRA_TMDB_ID, 0);
        seasonNumber = intent.getIntExtra(EXTRA_SEASON_NUMBER, -1);
        episodeNumber = intent.getIntExtra(EXTRA_EPISODE_NUMBER, 0);
        episodeTmdbId = intent.getIntExtra(EXTRA_EPISODE_TMDB_ID, 0);
    }


    private boolean applyPaymentReturnUri(Uri uri) {
        if (uri == null) return false;

        String scheme = clean(uri.getScheme());
        String host = clean(uri.getHost());
        String path = clean(uri.getPath());

        if (!"https".equalsIgnoreCase(scheme)
                || !PAYMENT_RETURN_HOST.equalsIgnoreCase(host)
                || !(PAYMENT_RETURN_PATH.equals(path)
                || path.startsWith(PAYMENT_RETURN_PATH + "/"))) {
            return false;
        }

        String returnedPurpose = firstQuery(uri,
                "purpose",
                "payment_purpose",
                "paymentPurpose");
        if (PURPOSE_DOWNLOAD.equalsIgnoreCase(returnedPurpose)) {
            purpose = PURPOSE_DOWNLOAD;
        } else if (PURPOSE_SUBSCRIPTION.equalsIgnoreCase(returnedPurpose)) {
            purpose = PURPOSE_SUBSCRIPTION;
        }

        String returnedProvider = normalizeProvider(firstQuery(uri,
                "provider",
                "payment_provider",
                "paymentProvider"));
        if (isSupportedProvider(returnedProvider)) {
            paymentProvider = returnedProvider;
        }

        /*
         * Only Streamix's opaque checkout reference is consumed here. Provider
         * redirect fields such as Paystack trxref/reference or Lemon order_id
         * are navigation context and are not used as entitlement evidence.
         */
        String returnedReference = firstQuery(uri,
                "checkout_reference",
                "checkoutReference",
                "payment_reference",
                "paymentReference");
        if (!returnedReference.isEmpty()) {
            checkoutReference = returnedReference;
        }

        browserOpened = true;
        browserLaunchedOnce = true;
        browserPauseObserved = false;
        handlingBrowserReturn = true;
        return true;
    }

    private String firstQuery(Uri uri, String... keys) {
        if (uri == null || keys == null) return "";
        for (String key : keys) {
            try {
                String value = clean(uri.getQueryParameter(key));
                if (!value.isEmpty()) return value;
            } catch (Exception ignored) {
            }
        }
        return "";
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);

        if (intent == null || !applyPaymentReturnUri(intent.getData())) {
            return;
        }

        paymentReturnIntent = true;
        subscriptionStatusPollAttempt = 0;
        downloadVerificationPollAttempt = 0;

        if (!StreamixSession.isLoggedIn(this)) {
            if (intent.getData() != null) {
                StreamixDeepLinkStore.savePendingPaymentUri(
                        this,
                        intent.getData().toString()
                );
            }
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }

        bindContent();
        renderPurchaseOptions();
        renderSelectedOption();
        updateCheckoutUi();
        statusView.setText("Confirming payment securely with Streamix…");

        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                beginAuthoritativeReturnVerification(true);
            }
        });
    }

    private void parsePurchaseOptions() {
        purchaseOptions.clear();
        if (purchaseOptionsJson.isEmpty()) return;

        try {
            purchaseOptions.addAll(
                    parsePurchaseOptionArray(
                            new JSONArray(purchaseOptionsJson)
                    )
            );
        } catch (Exception ignored) {
            purchaseOptions.clear();
        }
    }

    private ArrayList<PurchaseOption> parsePurchaseOptionArray(JSONArray array) {
        ArrayList<PurchaseOption> result = new ArrayList<>();
        if (array == null) return result;

        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.optJSONObject(i);
            if (item == null) continue;

            String provider = normalizeProvider(item.optString("provider", ""));
            String currency = clean(item.optString("currency", "")).toUpperCase(Locale.US);
            Object rawAmount = item.opt("amount");
            String amount = rawAmount != null ? clean(String.valueOf(rawAmount)) : "";
            String display = clean(item.optString(
                    "display_amount",
                    item.optString("displayAmount", "")
            ));

            if (!isSupportedProvider(provider)) continue;
            if ("paystack".equals(provider) && !"NGN".equals(currency)) continue;
            if (isLemon(provider) && !"USD".equals(currency)) continue;

            PurchaseOption option = new PurchaseOption(provider, currency, amount, display);
            boolean duplicate = false;
            for (PurchaseOption existing : result) {
                if (existing.provider.equals(option.provider)) {
                    duplicate = true;
                    break;
                }
            }
            if (!duplicate) result.add(option);
        }

        return result;
    }

    private boolean containsProvider(String provider) {
        for (PurchaseOption option : purchaseOptions) {
            if (option.provider.equals(provider)) return true;
        }
        return false;
    }

    private void restoreSelectedOption() {
        selectedOption = null;

        if (!paymentProvider.isEmpty()) {
            selectedOption = findOption(paymentProvider);
        }

        // Prefer Paystack for the initial Nigerian-facing display when available.
        if (selectedOption == null) selectedOption = findOption("paystack");
        if (selectedOption == null && !purchaseOptions.isEmpty()) selectedOption = purchaseOptions.get(0);

        if (selectedOption != null && paymentProvider.isEmpty()) {
            paymentProvider = selectedOption.provider;
        }
    }

    private PurchaseOption findOption(String provider) {
        String wanted = clean(provider).toLowerCase(Locale.US);
        for (PurchaseOption option : purchaseOptions) {
            if (option.provider.equals(wanted)) return option;
        }
        return null;
    }

    private void bindContent() {
        if (PURPOSE_DOWNLOAD.equals(purpose)) {
            purposeBadge.setText("DOWNLOAD PURCHASE");
            titleView.setText(!displayTitle.isEmpty() ? displayTitle : "Unlock download");
            subtitleView.setText(!displaySubtitle.isEmpty()
                    ? displaySubtitle
                    : "Choose a payment method for this offline purchase.");
        } else {
            purposeBadge.setText("STREAMIX PREMIUM");
            titleView.setText(!displayTitle.isEmpty() ? displayTitle : "Streamix Premium");
            subtitleView.setText(!displaySubtitle.isEmpty()
                    ? displaySubtitle
                    : "Choose how you want to pay for Streamix Premium.");
        }

        artworkShell.setVisibility(View.VISIBLE);
        if (!artworkUrl.isEmpty()) {
            Glide.with(this)
                    .load(artworkUrl)
                    .placeholder(R.drawable.streamix_overlay_1)
                    .error(R.drawable.streamix_overlay_1)
                    .centerCrop()
                    .into(artworkView);
        } else {
            artworkView.setImageResource(R.drawable.streamix_overlay_1);
        }
    }

    private void bindActions() {
        backButton.setOnClickListener(v -> finish());

        primaryButton.setOnClickListener(v -> {
            if (requestRunning || (subscriptionPlansLoading && purchaseOptions.isEmpty())) return;

            if (PURPOSE_SUBSCRIPTION.equals(purpose)
                    && selectedOption == null
                    && subscriptionLoadFailed) {
                loadSubscriptionPlans(false);
                return;
            }

            if (selectedOption == null) {
                showError("Choose a payment method first.");
                return;
            }

            if (checkoutReference.isEmpty() || redirectUrl.isEmpty()) {
                initializeCheckout();
            } else {
                openCheckout();
            }
        });

        verifyButton.setOnClickListener(v -> {
            if (requestRunning) return;
            subscriptionStatusPollAttempt = 0;
            beginAuthoritativeReturnVerification(false);
        });

        if (paymentEmptyAction != null) {
            paymentEmptyAction.setOnClickListener(v -> {
                if (requestRunning) return;
                hidePaymentEmptyState();
                if (PURPOSE_SUBSCRIPTION.equals(purpose)) {
                    loadSubscriptionPlans(false);
                } else {
                    renderPurchaseOptions();
                    renderSelectedOption();
                    updateCheckoutUi();
                }
            });
        }
    }

    private void loadSubscriptionPlans(final boolean backgroundRefresh) {
        if (subscriptionPlansLoading || accountApi == null) return;

        subscriptionPlansLoading = true;
        subscriptionLoadFailed = false;

        if (!backgroundRefresh) {
            showSubscriptionLoadingSkeleton();
        }

        accountApi.getSubscriptionPlans(new StreamixAccountApiClient.Callback<JSONObject>() {
            @Override
            public void onSuccess(JSONObject root) {
                subscriptionPlansLoading = false;
                stopShimmer();

                /*
                 * If a checkout was started from a cached snapshot while this
                 * refresh was in flight, do not swap plan/provider UI under the
                 * active request. Cache the fresh response for the next visit;
                 * the checkout response itself remains authoritative now.
                 */
                if (backgroundRefresh && requestRunning) {
                    cacheSubscriptionPlans(root);
                    return;
                }

                if (!applySubscriptionPlansResponse(root)) {
                    handleSubscriptionLoadFailure(
                            "No Premium plan or payment method is currently available.",
                            backgroundRefresh
                    );
                    return;
                }

                cacheSubscriptionPlans(root);
                subscriptionLoadFailed = false;
                statusView.setText("");
                renderPurchaseOptions();
                renderSelectedOption();
                updateCheckoutUi();
            }

            @Override
            public void onError(String error) {
                subscriptionPlansLoading = false;
                stopShimmer();
                handleSubscriptionLoadFailure(
                        error != null ? error : "Unable to load Premium plans.",
                        backgroundRefresh
                );
            }
        });
    }

    private void handleSubscriptionLoadFailure(String error, boolean backgroundRefresh) {
        if (!purchaseOptions.isEmpty()) {
            /* A recent cache/caller snapshot can render instantly. Checkout still
             * goes to PHP with plan + provider only, so stale Android prices can
             * never override the server-authoritative amount. */
            statusView.setText(backgroundRefresh
                    ? "Using recently loaded payment options. Streamix will confirm the current price at checkout."
                    : cleanPaymentError(error));
            renderPurchaseOptions();
            renderSelectedOption();
            updateCheckoutUi();
            return;
        }

        subscriptionLoadFailed = true;
        providerContainer.removeAllViews();
        amountView.setVisibility(View.GONE);
        secureMessage.setText("Payment options are loaded securely from Streamix. No price is stored in the app.");
        statusView.setText("");
        primaryButton.setText("Retry loading payment options");
        primaryButton.setEnabled(true);
        primaryButton.setAlpha(1f);
        verifyButton.setVisibility(View.GONE);
        showPaymentEmptyState(
                "Checkout unavailable",
                cleanPaymentError(error)
        );
    }

    private boolean applyCachedSubscriptionPlans() {
        try {
            SharedPreferences prefs = getSharedPreferences(PAYMENT_CACHE_PREFS, MODE_PRIVATE);
            long savedAt = prefs.getLong(CACHE_SUBSCRIPTION_PLANS_AT, 0L);
            String json = clean(prefs.getString(CACHE_SUBSCRIPTION_PLANS, ""));
            long age = savedAt > 0L ? System.currentTimeMillis() - savedAt : Long.MAX_VALUE;

            if (json.isEmpty() || age < 0L || age > SUBSCRIPTION_PLAN_CACHE_MAX_AGE_MS) {
                return false;
            }

            return applySubscriptionPlansResponse(new JSONObject(json));
        } catch (Exception ignored) {
            return false;
        }
    }

    private void cacheSubscriptionPlans(JSONObject root) {
        if (root == null) return;
        try {
            getSharedPreferences(PAYMENT_CACHE_PREFS, MODE_PRIVATE)
                    .edit()
                    .putString(CACHE_SUBSCRIPTION_PLANS, root.toString())
                    .putLong(CACHE_SUBSCRIPTION_PLANS_AT, System.currentTimeMillis())
                    .apply();
        } catch (Exception ignored) {
        }
    }

    private boolean applySubscriptionPlansResponse(JSONObject root) {
        JSONArray plansArray = extractSubscriptionPlansArray(root);
        if (plansArray == null) return false;

        ArrayList<SubscriptionPlan> parsedPlans = new ArrayList<>();
        for (int i = 0; i < plansArray.length(); i++) {
            JSONObject item = plansArray.optJSONObject(i);
            if (item == null) continue;

            int id = item.optInt("id", 0);
            if (id <= 0) continue;

            JSONArray optionsArray = item.optJSONArray("purchase_options");
            if (optionsArray == null) optionsArray = item.optJSONArray("purchaseOptions");
            ArrayList<PurchaseOption> options = parsePurchaseOptionArray(optionsArray);
            if (options.isEmpty()) continue;

            String interval = clean(item.optString(
                    "billingInterval",
                    item.optString("billing_interval", "")
            ));
            int intervalCount = item.optInt(
                    "billingIntervalCount",
                    item.optInt("billing_interval_count", 1)
            );
            String billingLabel = buildBillingLabel(interval, intervalCount);

            parsedPlans.add(new SubscriptionPlan(
                    id,
                    item.optString("name", "Streamix Premium"),
                    item.optString("description", ""),
                    billingLabel,
                    options
            ));
        }

        if (parsedPlans.isEmpty()) return false;

        int wantedPlanId = planId;
        String wantedProvider = selectedOption != null
                ? selectedOption.provider
                : paymentProvider;

        subscriptionPlans.clear();
        subscriptionPlans.addAll(parsedPlans);

        SubscriptionPlan target = null;
        if (wantedPlanId > 0) {
            for (SubscriptionPlan plan : subscriptionPlans) {
                if (plan.id == wantedPlanId) {
                    target = plan;
                    break;
                }
            }
        }
        if (target == null) target = subscriptionPlans.get(0);

        applySelectedSubscriptionPlan(target, wantedProvider, false);
        return true;
    }

    private JSONArray extractSubscriptionPlansArray(JSONObject root) {
        if (root == null) return null;

        JSONArray plans = root.optJSONArray("plans");
        if (plans != null) return plans;

        Object data = root.opt("data");
        if (data instanceof JSONArray) return (JSONArray) data;
        if (data instanceof JSONObject) {
            plans = ((JSONObject) data).optJSONArray("plans");
            if (plans != null) return plans;
            plans = ((JSONObject) data).optJSONArray("results");
            if (plans != null) return plans;
        }

        return root.optJSONArray("results");
    }

    private String buildBillingLabel(String interval, int intervalCount) {
        String normalized = clean(interval).toLowerCase(Locale.US);
        int count = Math.max(1, intervalCount);
        if (normalized.isEmpty()) return "";
        if (count == 1) return "per " + normalized;
        return "every " + count + " " + normalized + (count == 1 ? "" : "s");
    }

    private void applySelectedSubscriptionPlan(
            SubscriptionPlan plan,
            String preferredProvider,
            boolean userInitiated
    ) {
        if (plan == null) return;

        boolean planChanged = selectedPlan == null || selectedPlan.id != plan.id;
        selectedPlan = plan;
        planId = plan.id;

        purchaseOptions.clear();
        purchaseOptions.addAll(plan.options);
        purchaseOptionsJson = buildPurchaseOptionsJson(purchaseOptions);

        selectedOption = findOption(preferredProvider);
        if (selectedOption == null) selectedOption = findOption("paystack");
        if (selectedOption == null && !purchaseOptions.isEmpty()) selectedOption = purchaseOptions.get(0);

        paymentProvider = selectedOption != null ? selectedOption.provider : "";
        authoritativeAmountText = selectedOption != null ? selectedOption.safeDisplayAmount() : "";

        if (planChanged || userInitiated) {
            checkoutReference = "";
            redirectUrl = "";
            browserOpened = false;
            browserLaunchedOnce = false;
            browserPauseObserved = false;
            handlingBrowserReturn = false;
        }

        if (!plan.name.isEmpty()) displayTitle = plan.name;
        if (displaySubtitle.isEmpty() && !plan.description.isEmpty()) displaySubtitle = plan.description;
        bindContent();
    }

    private String buildPurchaseOptionsJson(ArrayList<PurchaseOption> options) {
        JSONArray array = new JSONArray();
        if (options == null) return array.toString();

        for (PurchaseOption option : options) {
            if (option == null) continue;
            try {
                JSONObject item = new JSONObject();
                item.put("provider", option.provider);
                item.put("currency", option.currency);
                item.put("amount", option.amount);
                item.put("display_amount", option.safeDisplayAmount());
                array.put(item);
            } catch (Exception ignored) {
            }
        }
        return array.toString();
    }

    private void selectSubscriptionPlan(SubscriptionPlan plan) {
        if (plan == null || requestRunning || (subscriptionPlansLoading && purchaseOptions.isEmpty())) return;
        String preferredProvider = selectedOption != null ? selectedOption.provider : paymentProvider;
        applySelectedSubscriptionPlan(plan, preferredProvider, true);
        renderPurchaseOptions();
        renderSelectedOption();
        updateCheckoutUi();
    }

    private void showSubscriptionLoadingSkeleton() {
        if (providerContainer == null) return;

        subscriptionLoadFailed = false;
        hidePaymentEmptyState();
        configureProviderContainer();
        providerContainer.removeAllViews();
        shimmerBars.clear();

        providerContainer.addView(createSectionLabel("Loading secure payment options"));
        providerContainer.addView(createSkeletonRow());
        providerContainer.addView(createSkeletonRow());

        amountView.setVisibility(View.GONE);
        progressBar.setVisibility(View.GONE);
        statusView.setText("Fetching current Premium plans from Streamix…");
        secureMessage.setText("Prices and payment methods are loaded from the Streamix server. Android does not calculate or store them.");
        primaryButton.setText("Loading payment options…");
        primaryButton.setEnabled(false);
        primaryButton.setAlpha(0.55f);
        verifyButton.setVisibility(View.GONE);

        startShimmer();
    }

    private View createSkeletonRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(13), dp(16), dp(13));

        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(isTvDevice() ? 76 : 70)
        );
        rowParams.bottomMargin = dp(9);
        row.setLayoutParams(rowParams);

        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(16));
        bg.setColor(Color.parseColor("#111214"));
        bg.setStroke(dp(1), Color.parseColor("#18FFFFFF"));
        row.setBackground(bg);

        ShimmerBarView logo = new ShimmerBarView(this);
        logo.setRadiusPx(dp(21));
        shimmerBars.add(logo);
        row.addView(logo, new LinearLayout.LayoutParams(dp(42), dp(42)));

        LinearLayout textArea = new LinearLayout(this);
        textArea.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams textAreaParams = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        textAreaParams.leftMargin = dp(13);
        row.addView(textArea, textAreaParams);

        ShimmerBarView line1 = new ShimmerBarView(this);
        line1.setRadiusPx(dp(5));
        shimmerBars.add(line1);
        textArea.addView(line1, new LinearLayout.LayoutParams(dp(138), dp(14)));

        ShimmerBarView line2 = new ShimmerBarView(this);
        line2.setRadiusPx(dp(4));
        shimmerBars.add(line2);
        LinearLayout.LayoutParams line2Params = new LinearLayout.LayoutParams(dp(96), dp(9));
        line2Params.topMargin = dp(7);
        textArea.addView(line2, line2Params);

        ShimmerBarView amount = new ShimmerBarView(this);
        amount.setRadiusPx(dp(5));
        shimmerBars.add(amount);
        row.addView(amount, new LinearLayout.LayoutParams(dp(64), dp(16)));

        return row;
    }

    private void startShimmer() {
        stopShimmer();
        if (shimmerBars.isEmpty()) return;

        shimmerAnimator = ValueAnimator.ofFloat(-1f, 1f);
        shimmerAnimator.setDuration(1100L);
        shimmerAnimator.setRepeatCount(ValueAnimator.INFINITE);
        shimmerAnimator.setInterpolator(new LinearInterpolator());
        shimmerAnimator.addUpdateListener(animation -> {
            float value = (float) animation.getAnimatedValue();
            for (ShimmerBarView bar : shimmerBars) {
                if (bar != null) bar.setShimmerProgress(value);
            }
        });
        shimmerAnimator.start();
    }

    private void stopShimmer() {
        if (shimmerAnimator != null) {
            shimmerAnimator.cancel();
            shimmerAnimator.removeAllUpdateListeners();
            shimmerAnimator = null;
        }
    }

    private void configureProviderContainer() {
        if (providerContainer == null) return;
        ViewGroup.LayoutParams lp = providerContainer.getLayoutParams();
        if (lp != null) {
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            providerContainer.setLayoutParams(lp);
        }
        providerContainer.setOrientation(LinearLayout.VERTICAL);
        providerContainer.setGravity(Gravity.NO_GRAVITY);
        providerContainer.setPadding(0, 0, 0, 0);
        providerContainer.setBackgroundColor(Color.TRANSPARENT);
    }

    private TextView createSectionLabel(String text) {
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextColor(Color.parseColor("#8D8F97"));
        label.setTextSize(11f);
        label.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        label.setAllCaps(true);
        label.setPadding(dp(2), dp(2), 0, dp(9));
        return label;
    }

    private View createPlanRow(final SubscriptionPlan plan) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(12), dp(16), dp(12));
        row.setClickable(true);
        row.setFocusable(true);
        row.setFocusableInTouchMode(false);

        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(isTvDevice() ? 72 : 66)
        );
        rowParams.bottomMargin = dp(9);
        row.setLayoutParams(rowParams);

        LinearLayout textArea = new LinearLayout(this);
        textArea.setOrientation(LinearLayout.VERTICAL);
        textArea.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(textArea, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView name = new TextView(this);
        name.setText(plan.name.isEmpty() ? "Streamix Premium" : plan.name);
        name.setTextColor(Color.WHITE);
        name.setTextSize(isTvDevice() ? 16f : 15f);
        name.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        textArea.addView(name);

        if (!plan.billingLabel.isEmpty()) {
            TextView billing = new TextView(this);
            billing.setText(plan.billingLabel);
            billing.setTextColor(Color.parseColor("#8D8F97"));
            billing.setTextSize(11.5f);
            billing.setPadding(0, dp(2), 0, 0);
            textArea.addView(billing);
        }

        TextView amounts = new TextView(this);
        amounts.setText(plan.displayAmounts());
        amounts.setTextColor(Color.parseColor("#D5EA32"));
        amounts.setTextSize(isTvDevice() ? 16f : 14f);
        amounts.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        amounts.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        row.addView(amounts, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));

        row.setOnClickListener(v -> selectSubscriptionPlan(plan));
        row.setOnFocusChangeListener((v, hasFocus) -> applyPlanRowBackground(row, plan, hasFocus));
        applyPlanRowBackground(row, plan, false);
        return row;
    }

    private void applyPlanRowBackground(View row, SubscriptionPlan plan, boolean focused) {
        boolean selected = selectedPlan != null && selectedPlan.id == plan.id;
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(16));
        if (focused) {
            bg.setColor(Color.parseColor("#25282A"));
            bg.setStroke(dp(2), Color.parseColor("#D5EA32"));
        } else if (selected) {
            bg.setColor(Color.parseColor("#171A12"));
            bg.setStroke(dp(1), Color.parseColor("#7AD5EA32"));
        } else {
            bg.setColor(Color.parseColor("#141416"));
            bg.setStroke(dp(1), Color.parseColor("#24FFFFFF"));
        }
        row.setBackground(bg);
    }

    private void renderPurchaseOptions() {
        if (providerContainer == null) return;

        stopShimmer();
        hidePaymentEmptyState();
        configureProviderContainer();
        providerContainer.removeAllViews();

        if (PURPOSE_SUBSCRIPTION.equals(purpose) && subscriptionPlans.size() > 1) {
            providerContainer.addView(createSectionLabel("Choose plan"));
            for (SubscriptionPlan plan : subscriptionPlans) {
                providerContainer.addView(createPlanRow(plan));
            }
            providerContainer.addView(createSectionLabel("Payment method"));
        }

        for (PurchaseOption option : purchaseOptions) {
            providerContainer.addView(createProviderRow(option));
        }
    }

    private View createProviderRow(final PurchaseOption option) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(13), dp(16), dp(13));
        row.setClickable(true);
        row.setFocusable(true);
        row.setFocusableInTouchMode(false);

        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(isTvDevice() ? 76 : 70)
        );
        rowParams.bottomMargin = dp(9);
        row.setLayoutParams(rowParams);

        ImageView logo = new ImageView(this);
        logo.setImageResource(providerLogoRes(option.provider));
        logo.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        logo.setPadding(dp(9), dp(9), dp(9), dp(9));
        logo.setBackgroundResource(R.drawable.sx_payment_logo_bg);
        logo.setContentDescription(option.providerName());
        row.addView(logo, new LinearLayout.LayoutParams(dp(44), dp(44)));

        LinearLayout textArea = new LinearLayout(this);
        textArea.setOrientation(LinearLayout.VERTICAL);
        textArea.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        textParams.leftMargin = dp(13);
        row.addView(textArea, textParams);

        TextView name = new TextView(this);
        name.setText(option.providerName());
        name.setTextColor(Color.WHITE);
        name.setTextSize(isTvDevice() ? 16f : 15f);
        name.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        textArea.addView(name);

        TextView detail = new TextView(this);
        detail.setText(option.detail());
        detail.setTextColor(Color.parseColor("#8D8F97"));
        detail.setTextSize(11.5f);
        detail.setPadding(0, dp(2), 0, 0);
        textArea.addView(detail);

        TextView amount = new TextView(this);
        amount.setText(option.safeDisplayAmount());
        amount.setTextColor(Color.parseColor("#D5EA32"));
        amount.setTextSize(isTvDevice() ? 17f : 15f);
        amount.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        amount.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        amount.setSingleLine(true);
        amount.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(amount, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));

        row.setOnClickListener(v -> selectPurchaseOption(option));
        row.setOnFocusChangeListener((v, hasFocus) -> applyProviderRowBackground(row, option, hasFocus));
        row.setTag(option.provider);
        applyProviderRowBackground(row, option, false);
        return row;
    }

    private void applyProviderRowBackground(View row, PurchaseOption option, boolean focused) {
        boolean selected = selectedOption != null && selectedOption.provider.equals(option.provider);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(16));

        if (focused) {
            bg.setColor(Color.parseColor("#25282A"));
            bg.setStroke(dp(2), Color.parseColor("#D5EA32"));
        } else if (selected) {
            bg.setColor(Color.parseColor("#171A12"));
            bg.setStroke(dp(1), Color.parseColor("#7AD5EA32"));
        } else {
            bg.setColor(Color.parseColor("#141416"));
            bg.setStroke(dp(1), Color.parseColor("#24FFFFFF"));
        }
        row.setBackground(bg);
    }

    private void selectPurchaseOption(PurchaseOption option) {
        if (option == null || requestRunning) return;

        // A checkout belongs to one provider. Changing provider discards it locally.
        if (selectedOption == null || !selectedOption.provider.equals(option.provider)) {
            checkoutReference = "";
            redirectUrl = "";
            browserOpened = false;
            browserLaunchedOnce = false;
            browserPauseObserved = false;
            handlingBrowserReturn = false;
        }

        selectedOption = option;
        paymentProvider = option.provider;
        authoritativeAmountText = option.safeDisplayAmount();
        renderPurchaseOptions();
        renderSelectedOption();
        updateCheckoutUi();
    }

    private void renderSelectedOption() {
        if (selectedOption == null) {
            amountView.setVisibility(View.GONE);
            secureMessage.setText("Choose one of the payment methods returned by Streamix.");
            return;
        }

        String amount = !authoritativeAmountText.isEmpty()
                ? authoritativeAmountText
                : selectedOption.safeDisplayAmount();

        if (amount.isEmpty()) {
            amountView.setVisibility(View.GONE);
        } else {
            amountView.setText(amount);
            amountView.setVisibility(View.VISIBLE);
        }

        if ("paystack".equals(selectedOption.provider)) {
            secureMessage.setText("Paystack charges in Naira amount. No USD/NGN conversion is performed.");
        } else if (isLemon(selectedOption.provider)) {
            secureMessage.setText("Lemon Squeezy charges in USD amount. No NGN/USD conversion is performed.");
        } else {
            secureMessage.setText("Streamix controls the provider, currency and final amount on the server.");
        }
    }

    private void initializeCheckout() {
        if (selectedOption == null || selectedOption.provider.isEmpty()) {
            showError("Choose a payment method first.");
            return;
        }

        if (PURPOSE_DOWNLOAD.equals(purpose)) {
            initializeDownloadCheckout();
        } else {
            initializeSubscriptionCheckout();
        }
    }

    private void initializeSubscriptionCheckout() {
        if (planId <= 0) {
            showError("Choose a subscription plan first.");
            return;
        }

        resetCheckoutIdentityForSelectedProvider();
        setLoading(true, "Preparing " + selectedOption.providerName() + " checkout…");

        accountApi.createSubscriptionCheckout(
                planId,
                selectedOption.provider,
                new StreamixAccountApiClient.Callback<JSONObject>() {
                    @Override
                    public void onSuccess(JSONObject result) {
                        handleCheckoutCreated(result);
                    }

                    @Override
                    public void onError(String error) {
                        setLoading(false, "");
                        showError(error);
                    }
                }
        );
    }

    private void initializeDownloadCheckout() {
        if (tmdbId <= 0) {
            showError("Download information is incomplete.");
            return;
        }
        if ("tv".equals(mediaType) && (seasonNumber < 0 || episodeNumber <= 0)) {
            showError("Episode information is incomplete.");
            return;
        }

        resetCheckoutIdentityForSelectedProvider();
        setLoading(true, "Preparing " + selectedOption.providerName() + " checkout…");

        accountApi.createDownloadPurchaseCheckout(
                selectedOption.provider,
                mediaType,
                tmdbId,
                seasonNumber,
                episodeNumber,
                episodeTmdbId,
                new StreamixAccountApiClient.Callback<JSONObject>() {
                    @Override
                    public void onSuccess(JSONObject result) {
                        handleCheckoutCreated(result);
                    }

                    @Override
                    public void onError(String error) {
                        setLoading(false, "");
                        showError(error);
                    }
                }
        );
    }

    private void resetCheckoutIdentityForSelectedProvider() {
        checkoutReference = "";
        redirectUrl = "";
        paymentProvider = selectedOption != null ? selectedOption.provider : "";
        authoritativeAmountText = selectedOption != null ? selectedOption.safeDisplayAmount() : "";
        browserOpened = false;
        browserLaunchedOnce = false;
        browserPauseObserved = false;
        handlingBrowserReturn = false;
        subscriptionStatusPollAttempt = 0;
        downloadVerificationPollAttempt = 0;
        renderSelectedOption();
    }

    private void handleCheckoutCreated(JSONObject result) {
        setLoading(false, "");

        String returnedProvider = extractProvider(result);
        String returnedCurrency = extractCurrency(result);
        String returnedAmount = extractDisplayAmount(result);
        String returnedReference = extractCheckoutReference(result);
        String returnedUrl = extractCheckoutUrl(result);

        if (selectedOption == null) {
            showError("The selected payment method is no longer available.");
            return;
        }

        if (!returnedProvider.isEmpty() && !sameProvider(selectedOption.provider, returnedProvider)) {
            showError("Streamix returned a different payment provider. Please retry.");
            return;
        }

        if (!returnedCurrency.isEmpty() && !returnedCurrency.equalsIgnoreCase(selectedOption.currency)) {
            showError("Streamix returned a different payment currency. Please retry.");
            return;
        }

        if (returnedReference.isEmpty() || returnedUrl.isEmpty()) {
            showError("The server did not return a usable checkout.");
            return;
        }

        paymentProvider = !returnedProvider.isEmpty() ? normalizeProvider(returnedProvider) : selectedOption.provider;
        checkoutReference = returnedReference;
        redirectUrl = returnedUrl;
        authoritativeAmountText = !returnedAmount.isEmpty() ? returnedAmount : selectedOption.safeDisplayAmount();

        renderSelectedOption();
        updateCheckoutUi();
        openCheckout();
    }

    private void openCheckout() {
        if (redirectUrl.isEmpty()) {
            initializeCheckout();
            return;
        }

        try {
            browserOpened = true;
            browserLaunchedOnce = true;
            browserPauseObserved = false;
            handlingBrowserReturn = false;
            statusView.setText("Complete payment in " + providerDisplayName() + ", then return to Streamix.");
            updateCheckoutUi();
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(redirectUrl)));
        } catch (Exception e) {
            showError("Unable to open the payment page.");
        }
    }

    @Override
    protected void onPause() {
        if (browserOpened && browserLaunchedOnce) {
            browserPauseObserved = true;
        }
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();

        if (!browserOpened
                || !browserLaunchedOnce
                || !browserPauseObserved
                || handlingBrowserReturn
                || requestRunning) return;

        // postDelayed prevents treating the same frame used to launch the browser as a return.
        mainHandler.postDelayed(() -> {
            if (isFinishing()
                    || !browserOpened
                    || !browserPauseObserved
                    || handlingBrowserReturn
                    || requestRunning) return;
            browserPauseObserved = false;
            handlingBrowserReturn = true;
            handleHostedCheckoutReturn();
        }, 500L);
    }

    private void handleHostedCheckoutReturn() {
        subscriptionStatusPollAttempt = 0;
        downloadVerificationPollAttempt = 0;
        beginAuthoritativeReturnVerification(true);
    }

    /**
     * Browser/App-Link navigation is never payment evidence. The first action
     * after returning is an authenticated Streamix verification request using
     * the opaque server checkout reference. Entitlement is refreshed only after
     * that server-side step.
     */
    private void beginAuthoritativeReturnVerification(final boolean automaticPoll) {
        if (requestRunning) return;

        if (checkoutReference.isEmpty()) {
            if (PURPOSE_SUBSCRIPTION.equals(purpose)) {
                checkSubscriptionStatus(automaticPoll);
            } else {
                returnToDownloadForAccessCheck();
            }
            return;
        }

        handlingBrowserReturn = true;

        if (PURPOSE_DOWNLOAD.equals(purpose)) {
            verifyDownloadReturn(automaticPoll);
        } else {
            verifySubscriptionReturn(automaticPoll);
        }
    }

    private void verifySubscriptionReturn(final boolean automaticPoll) {
        setLoading(true, "Verifying payment securely with Streamix…");

        accountApi.verifySubscriptionCheckout(
                checkoutReference,
                paymentProvider,
                PURPOSE_SUBSCRIPTION,
                new StreamixAccountApiClient.Callback<JSONObject>() {
                    @Override
                    public void onSuccess(JSONObject result) {
                        setLoading(false, "");

                        /*
                         * SUCCEEDED verification still does not cause Android to
                         * mint Premium locally. Refresh the trusted subscription
                         * state that the backend owns.
                         */
                        checkSubscriptionStatus(automaticPoll);
                    }

                    @Override
                    public void onError(String error) {
                        setLoading(false, "");

                        /*
                         * A webhook may have won the race even if a direct verify
                         * request transiently failed. Ask the authoritative
                         * subscription endpoint before showing failure.
                         */
                        statusView.setText("Payment verification is still processing…");
                        checkSubscriptionStatus(automaticPoll);
                    }
                }
        );
    }

    private void verifyDownloadReturn(final boolean automaticPoll) {
        if (requestRunning) return;

        setLoading(true, "Verifying download payment with Streamix…");

        accountApi.verifyDownloadPurchaseCheckout(
                checkoutReference,
                paymentProvider,
                PURPOSE_DOWNLOAD,
                new StreamixAccountApiClient.Callback<JSONObject>() {
                    @Override
                    public void onSuccess(JSONObject result) {
                        setLoading(false, "");

                        if (isAuthoritativeDownloadVerificationSuccess(result)) {
                            statusView.setText("Payment confirmed. Checking download access…");
                            returnToDownloadForAccessCheck();
                            return;
                        }

                        String state = extractVerificationState(result);
                        if (automaticPoll
                                && downloadVerificationPollAttempt < DOWNLOAD_VERIFY_MAX_POLLS - 1) {
                            downloadVerificationPollAttempt++;

                            statusView.setText(
                                    "Payment is still processing"
                                            + (state.isEmpty() ? "" : " • " + state)
                                            + " • retrying securely ("
                                            + (downloadVerificationPollAttempt + 1)
                                            + "/"
                                            + DOWNLOAD_VERIFY_MAX_POLLS
                                            + ")"
                            );

                            mainHandler.postDelayed(
                                    new Runnable() {
                                        @Override
                                        public void run() {
                                            if (!isFinishing() && !requestRunning) {
                                                verifyDownloadReturn(true);
                                            }
                                        }
                                    },
                                    DOWNLOAD_VERIFY_POLL_DELAY_MS
                            );
                            return;
                        }

                        /*
                         * The provider may still be waiting on a signed webhook.
                         * Return the opaque checkout identity to DownloadActivity;
                         * its Check payment status action will retry verification
                         * before checking entitlement.
                         */
                        statusView.setText(
                                state.isEmpty()
                                        ? "Payment is still being confirmed. Returning to download status…"
                                        : "Payment status: " + state + ". Returning to download status…"
                        );
                        returnToDownloadForAccessCheck();
                    }

                    @Override
                    public void onError(String error) {
                        setLoading(false, "");

                        if (automaticPoll
                                && downloadVerificationPollAttempt < DOWNLOAD_VERIFY_MAX_POLLS - 1) {
                            downloadVerificationPollAttempt++;

                            statusView.setText(
                                    "Provider confirmation is taking longer than expected • retrying ("
                                            + (downloadVerificationPollAttempt + 1)
                                            + "/"
                                            + DOWNLOAD_VERIFY_MAX_POLLS
                                            + ")"
                            );

                            mainHandler.postDelayed(
                                    new Runnable() {
                                        @Override
                                        public void run() {
                                            if (!isFinishing() && !requestRunning) {
                                                verifyDownloadReturn(true);
                                            }
                                        }
                                    },
                                    DOWNLOAD_VERIFY_POLL_DELAY_MS
                            );
                            return;
                        }

                        /*
                         * Never grant access locally. DownloadActivity receives
                         * the checkout reference/provider and can retry this exact
                         * verification when the user taps Check payment status.
                         */
                        statusView.setText(
                                cleanPaymentError(error)
                                        + " Returning to download status…"
                        );
                        returnToDownloadForAccessCheck();
                    }
                }
        );
    }

    private boolean isAuthoritativeDownloadVerificationSuccess(JSONObject root) {
        if (root == null) return false;

        JSONObject verification = root.optJSONObject("verification");
        JSONObject data = root.optJSONObject("data");
        if (verification == null && data != null) {
            verification = data.optJSONObject("verification");
        }

        if (verification != null) {
            String state = clean(verification.optString("state", "")).toUpperCase(Locale.US);
            boolean authoritative = verification.optBoolean("authoritative", false);
            if (authoritative
                    && ("SUCCEEDED".equals(state)
                    || "SUCCESS".equals(state)
                    || "PAID".equals(state))) {
                return true;
            }
        }

        JSONObject payment = root.optJSONObject("payment");
        if (payment == null && data != null) payment = data.optJSONObject("payment");

        if (payment != null) {
            String status = clean(payment.optString("status", "")).toUpperCase(Locale.US);
            if ("SUCCEEDED".equals(status)
                    || "SUCCESS".equals(status)
                    || "PAID".equals(status)) {
                return verification == null || verification.optBoolean("authoritative", true);
            }
        }

        return false;
    }

    private String extractVerificationState(JSONObject root) {
        if (root == null) return "";

        JSONObject verification = root.optJSONObject("verification");
        JSONObject data = root.optJSONObject("data");
        if (verification == null && data != null) {
            verification = data.optJSONObject("verification");
        }

        if (verification != null) {
            String state = clean(verification.optString("state", ""));
            if (!state.isEmpty()) return state.toUpperCase(Locale.US);
        }

        JSONObject payment = root.optJSONObject("payment");
        if (payment == null && data != null) payment = data.optJSONObject("payment");

        if (payment != null) {
            String status = clean(payment.optString("status", ""));
            if (!status.isEmpty()) return status.toUpperCase(Locale.US);
        }

        return "";
    }

    private void checkSubscriptionStatus(boolean automaticPoll) {
        if (requestRunning) return;

        setLoading(true, automaticPoll ? "Confirming Premium with Streamix…" : "Checking Premium status…");

        accountApi.getSubscriptionStatus(new StreamixAccountApiClient.Callback<JSONObject>() {
            @Override
            public void onSuccess(JSONObject result) {
                setLoading(false, "");

                if (isTrustedSubscriptionActive(result)) {
                    completeConfirmedSubscription();
                    return;
                }

                if (automaticPoll && subscriptionStatusPollAttempt < SUBSCRIPTION_STATUS_MAX_POLLS - 1) {
                    subscriptionStatusPollAttempt++;
                    statusView.setText("Payment is processing… confirming with Streamix (" +
                            (subscriptionStatusPollAttempt + 1) + "/" + SUBSCRIPTION_STATUS_MAX_POLLS + ")");
                    mainHandler.postDelayed(() -> checkSubscriptionStatus(true), SUBSCRIPTION_STATUS_POLL_DELAY_MS);
                    return;
                }

                handlingBrowserReturn = false;
                statusView.setText("Streamix has not confirmed Premium yet. If you completed payment, wait a moment and tap Check payment status.");
                verifyButton.setText("Check payment status");
                verifyButton.setVisibility(View.VISIBLE);
                updateCheckoutUi();
            }

            @Override
            public void onError(String error) {
                setLoading(false, "");
                handlingBrowserReturn = false;
                statusView.setText(cleanPaymentError(error));
                verifyButton.setText("Check payment status");
                verifyButton.setVisibility(View.VISIBLE);
                updateCheckoutUi();
            }
        });
    }

private boolean isTrustedSubscriptionActive(JSONObject root) {
    if (root == null) {
        return false;
    }

    /*
     * Current production /subscription/status contract:
     *
     * {
     *   "status": "ACTIVE",
     *   "is_pro": true,
     *   ...
     * }
     *
     * These are authoritative server-owned values.
     */
    if (root.optBoolean("is_pro", false)) {
        return true;
    }

    String directStatus =
            clean(
                    root.optString(
                            "status",
                            ""
                    )
            ).toUpperCase(Locale.US);

    if (
            "ACTIVE".equals(directStatus)
                    || "TRIALING".equals(directStatus)
    ) {
        return true;
    }


    /*
     * Keep compatibility with nested/newer response shapes.
     */
    JSONObject data =
            root.optJSONObject("data");

    JSONObject subscription =
            root.optJSONObject("subscription");

    if (
            subscription == null
                    && data != null
    ) {
        subscription =
                data.optJSONObject(
                        "subscription"
                );
    }


    if (subscription != null) {

        if (
                subscription.optBoolean(
                        "active",
                        false
                )
        ) {
            return true;
        }

        String status =
                clean(
                        subscription.optString(
                                "status",
                                ""
                        )
                ).toUpperCase(Locale.US);

        if (
                "ACTIVE".equals(status)
                        || "TRIALING".equals(status)
        ) {
            return true;
        }
    }


    String rootSubscriptionStatus =
            clean(
                    root.optString(
                            "subscription_status",
                            ""
                    )
            ).toUpperCase(Locale.US);

    if (
            "ACTIVE".equals(rootSubscriptionStatus)
                    || "TRIALING".equals(rootSubscriptionStatus)
    ) {
        return true;
    }


    if (data != null) {

        if (
                data.optBoolean(
                        "is_pro",
                        false
                )
        ) {
            return true;
        }

        String dataStatus =
                clean(
                        data.optString(
                                "subscription_status",
                                ""
                        )
                ).toUpperCase(Locale.US);

        if (
                "ACTIVE".equals(dataStatus)
                        || "TRIALING".equals(dataStatus)
        ) {
            return true;
        }
    }


    JSONObject user =
            root.optJSONObject("user");

    if (
            user == null
                    && data != null
    ) {
        user =
                data.optJSONObject(
                        "user"
                );
    }

    return user != null
            && user.optBoolean(
                    "is_pro",
                    false
            );
}

    private void completeConfirmedSubscription() {
        statusView.setText("Payment confirmed. Streamix Premium is active.");
        primaryButton.setEnabled(false);
        verifyButton.setEnabled(false);
        primaryButton.setAlpha(0.55f);
        verifyButton.setAlpha(0.55f);

        Intent data = new Intent();
        data.putExtra(EXTRA_PAYMENT_SUCCESS, true);
        data.putExtra(EXTRA_PAYMENT_RETURNED, true);
        data.putExtra(EXTRA_PAYMENT_PURPOSE, purpose);
        data.putExtra(EXTRA_CHECKOUT_REFERENCE, checkoutReference);
        data.putExtra(EXTRA_PAYMENT_PROVIDER, paymentProvider);
        setResult(Activity.RESULT_OK, data);

        mainHandler.postDelayed(() -> {
            if (!isFinishing()) finishPaymentFlowSafely();
        }, 550L);
    }

    private void returnToDownloadForAccessCheck() {
        Intent data = new Intent();
        data.putExtra(EXTRA_PAYMENT_SUCCESS, false);
        data.putExtra(EXTRA_PAYMENT_RETURNED, true);
        data.putExtra(EXTRA_PAYMENT_PURPOSE, purpose);
        data.putExtra(EXTRA_CHECKOUT_REFERENCE, checkoutReference);
        data.putExtra(EXTRA_PAYMENT_PROVIDER, paymentProvider);
        setResult(Activity.RESULT_OK, data);

        statusView.setText("Returning to confirm download access with Streamix…");
        mainHandler.postDelayed(() -> {
            if (!isFinishing()) finishPaymentFlowSafely();
        }, 180L);
    }

    private void finishPaymentFlowSafely() {
        /*
         * Normal in-app checkout has a Profile/Download Activity underneath and
         * should simply return its result. A cold App-Link launch has no caller;
         * in that case keep the user inside Streamix instead of dropping them
         * back onto the provider/browser after verification.
         */
        boolean coldSubscriptionReturn = paymentReturnIntent
                && PURPOSE_SUBSCRIPTION.equals(purpose)
                && planId <= 0;
        boolean coldDownloadReturn = paymentReturnIntent
                && PURPOSE_DOWNLOAD.equals(purpose)
                && tmdbId <= 0;

        if (coldSubscriptionReturn || coldDownloadReturn) {
            Intent home = new Intent(this, MainActivity.class);
            home.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(home);
        }

        finish();
    }

    private void updateCheckoutUi() {
        boolean hasOption = selectedOption != null;
        boolean checkoutReady = !checkoutReference.isEmpty() && !redirectUrl.isEmpty();

        if (!hasOption) {
            primaryButton.setText("Choose payment method");
            primaryButton.setEnabled(false);
            primaryButton.setAlpha(0.45f);
            verifyButton.setVisibility(View.GONE);
            return;
        }

        primaryButton.setEnabled(!requestRunning);
        primaryButton.setAlpha(requestRunning ? 0.6f : 1f);

        String amount = !authoritativeAmountText.isEmpty()
                ? authoritativeAmountText
                : selectedOption.safeDisplayAmount();

        if (checkoutReady) {
            primaryButton.setText("Open " + providerDisplayName() + (amount.isEmpty() ? "" : " • " + amount));
        } else {
            primaryButton.setText("Continue with " + selectedOption.providerName() + (amount.isEmpty() ? "" : " • " + amount));
        }

        if (!browserOpened) {
            verifyButton.setVisibility(View.GONE);
        } else if (PURPOSE_SUBSCRIPTION.equals(purpose)) {
            verifyButton.setText("Check payment status");
            if (!requestRunning) verifyButton.setVisibility(View.VISIBLE);
        } else {
            verifyButton.setText("Check payment status");
            if (!requestRunning) verifyButton.setVisibility(View.VISIBLE);
        }
    }

    private void setLoading(boolean loading, String message) {
        requestRunning = loading;
        progressBar.setVisibility(loading ? View.VISIBLE : View.GONE);
        primaryButton.setEnabled(!loading && selectedOption != null);
        verifyButton.setEnabled(!loading);
        primaryButton.setAlpha(loading ? 0.6f : (selectedOption != null ? 1f : 0.45f));
        verifyButton.setAlpha(loading ? 0.6f : 1f);
        if (message != null && !message.trim().isEmpty()) statusView.setText(message);
        updateCheckoutUi();
    }

    private String extractCheckoutReference(JSONObject root) {
        return findString(root, "checkout_reference", "checkoutReference", "reference");
    }

    private String extractCheckoutUrl(JSONObject root) {
        return findString(root, "checkout_url", "checkoutUrl", "redirect_url", "redirectUrl", "authorization_url");
    }

    private String extractProvider(JSONObject root) {
        return normalizeProvider(findString(root, "provider", "payment_provider"));
    }

    private String extractCurrency(JSONObject root) {
        return findString(root, "currency").toUpperCase(Locale.US);
    }

    private String extractDisplayAmount(JSONObject root) {
        String display = findString(root, "display_amount", "displayAmount", "amount_text", "amountText");
        if (!display.isEmpty()) return display;
        return formatAmountStatic(extractCurrency(root), findString(root, "amount"));
    }

    private String findString(JSONObject root, String... keys) {
        if (root == null) return "";

        for (String key : keys) {
            String value = clean(root.optString(key, ""));
            if (!value.isEmpty()) return value;
        }

        JSONObject data = root.optJSONObject("data");
        JSONObject checkout = root.optJSONObject("checkout");
        JSONObject payment = root.optJSONObject("payment");
        if (checkout == null && data != null) checkout = data.optJSONObject("checkout");
        if (payment == null && data != null) payment = data.optJSONObject("payment");

        JSONObject[] objects = {checkout, payment, data};
        for (JSONObject object : objects) {
            if (object == null) continue;
            for (String key : keys) {
                String value = clean(object.optString(key, ""));
                if (!value.isEmpty()) return value;
            }
        }
        return "";
    }

    private String providerDisplayName() {
        PurchaseOption option = selectedOption != null ? selectedOption : findOption(paymentProvider);
        if (option != null) return option.providerName();
        if ("paystack".equals(paymentProvider)) return "Paystack";
        if (isLemon(paymentProvider)) return "Lemon Squeezy";
        return "secure checkout";
    }

    private void showError(String message) {
        String safe = message != null && !message.trim().isEmpty()
                ? message.trim()
                : "Unable to start payment.";
        statusView.setText(safe);
        Toast.makeText(this, safe, Toast.LENGTH_SHORT).show();
    }

    private int providerLogoRes(String provider) {
        String normalized = normalizeProvider(provider);
        if ("paystack".equals(normalized)) {
            return R.drawable.sx_payment_paystack;
        }
        if ("lemonsqueezy".equals(normalized)) {
            return R.drawable.sx_payment_lemonsqueezy;
        }
        return R.drawable.sx_payment_generic;
    }

    private void showPaymentEmptyState(String title, String message) {
        if (paymentEmptyState == null) return;
        paymentEmptyState.setVisibility(View.VISIBLE);
        if (paymentEmptyTitle != null) {
            paymentEmptyTitle.setText(clean(title).isEmpty() ? "Checkout unavailable" : clean(title));
        }
        if (paymentEmptyMessage != null) {
            paymentEmptyMessage.setText(
                    clean(message).isEmpty()
                            ? "We couldn't retrieve secure payment methods right now."
                            : clean(message)
            );
        }
        if (paymentEmptyLottie != null) {
            paymentEmptyLottie.setAnimation(R.raw.sx_payment_unavailable);
            paymentEmptyLottie.setRepeatCount(android.animation.ValueAnimator.INFINITE);
            paymentEmptyLottie.playAnimation();
        }
        if (isTvDevice() && paymentEmptyAction != null) {
            paymentEmptyAction.requestFocus();
        }
    }

    private void hidePaymentEmptyState() {
        if (paymentEmptyState != null) paymentEmptyState.setVisibility(View.GONE);
        if (paymentEmptyLottie != null) paymentEmptyLottie.cancelAnimation();
    }

    private String cleanPaymentError(String value) {
        String result = clean(value);
        return result.isEmpty() ? "Payment status could not be confirmed yet." : result;
    }

    private boolean isTvDevice() {
        int type = getResources().getConfiguration().uiMode & Configuration.UI_MODE_TYPE_MASK;
        return type == Configuration.UI_MODE_TYPE_TELEVISION;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable createCircleBackground(int color) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.OVAL);
        drawable.setColor(color);
        drawable.setStroke(dp(1), Color.parseColor("#28FFFFFF"));
        return drawable;
    }

    private static boolean isSupportedProvider(String provider) {
        String p = normalizeProvider(provider);
        return "paystack".equals(p) || "lemonsqueezy".equals(p);
    }

    private static boolean isLemon(String provider) {
        return "lemonsqueezy".equals(normalizeProvider(provider));
    }

    private static boolean sameProvider(String a, String b) {
        return normalizeProvider(a).equals(normalizeProvider(b));
    }

    private static String normalizeProvider(String provider) {
        String value = cleanStatic(provider).toLowerCase(Locale.US);
        if ("lemon_squeezy".equals(value) || "lemon-squeezy".equals(value)) return "lemonsqueezy";
        return value;
    }

    private String clean(String value) {
        return cleanStatic(value);
    }

    private static String cleanStatic(String value) {
        if (value == null) return "";
        String cleaned = value.trim();
        if ("null".equalsIgnoreCase(cleaned) || "undefined".equalsIgnoreCase(cleaned)) return "";
        return cleaned;
    }

    private static String formatAmountStatic(String currency, String amount) {
        String code = cleanStatic(currency).toUpperCase(Locale.US);
        String raw = cleanStatic(amount);
        if (raw.isEmpty()) return "";

        if ("NGN".equals(code)) {
            if (raw.startsWith("₦")) return raw;
            if (raw.toUpperCase(Locale.US).startsWith("NGN")) raw = raw.substring(3).trim();
            return "₦" + raw;
        }

        if ("USD".equals(code)) {
            if (raw.startsWith("$")) return raw;
            if (raw.toUpperCase(Locale.US).startsWith("USD")) raw = raw.substring(3).trim();
            return "$" + raw;
        }

        return code.isEmpty() ? raw : code + " " + raw;
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_REFERENCE, checkoutReference);
        outState.putString(STATE_REDIRECT_URL, redirectUrl);
        outState.putBoolean(STATE_BROWSER_OPENED, browserOpened);
        outState.putBoolean(STATE_BROWSER_LAUNCHED_ONCE, browserLaunchedOnce);
        outState.putBoolean(STATE_BROWSER_PAUSE_OBSERVED, browserPauseObserved);
        outState.putString(STATE_PROVIDER, paymentProvider);
        outState.putString(STATE_AMOUNT, authoritativeAmountText);
        outState.putString(STATE_OPTIONS, purchaseOptionsJson);
        outState.putInt(STATE_PLAN_ID, planId);
        outState.putInt(STATE_DOWNLOAD_VERIFY_ATTEMPT, downloadVerificationPollAttempt);
    }

    @Override
    protected void onDestroy() {
        mainHandler.removeCallbacksAndMessages(null);
        stopShimmer();
        shimmerBars.clear();
        if (accountApi != null) {
            accountApi.shutdown();
            accountApi = null;
        }
        super.onDestroy();
    }
}
