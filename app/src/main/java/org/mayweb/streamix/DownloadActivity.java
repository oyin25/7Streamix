package org.mayweb.streamix;

import android.app.*;
import android.content.*;
import android.content.res.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.*;
import android.os.*;
import android.view.*;
import android.widget.*;

import androidx.annotation.*;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.bumptech.glide.Glide;
import com.google.firebase.FirebaseApp;

import org.json.JSONArray;
import org.json.JSONObject;

import org.mayweb.streamix.playback.StreamixMediaRouter;
import org.mayweb.streamix.addon.StreamSource;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class DownloadActivity extends AppCompatActivity {

    private DownloadBinding binding;

    private static final int REQUEST_DOWNLOAD_PAYMENT = 7402;

    private StreamixAccountApiClient accountApi;
    private DownloadQualityAdapter qualityAdapter;

    private final ArrayList<DownloadQualityOption> qualityOptions =
            new ArrayList<>();

    private DownloadQualityOption selectedOption;

    private String deviceId = "";
    private String deviceName = "";

    private String downloadKind = "";
    private String mediaType = "movie";

    private int tmdbId = 0;
    private int seasonNumber = 0;
    private int episodeNumber = 0;
    private int episodeTmdbId = 0;

    private String title = "";
    private String showTitle = "";
    private String episodeTitle = "";

    private String releaseDate = "";
    private int releaseYear = 0;

    private String posterUrl = "";
    private String backdropUrl = "";
    private String stillUrl = "";

    /*
     * Playback/add-on identity for the client-side download data plane.
     * The backend still owns access/payment and the authoritative download ID.
     */
    private String imdbId = "";
    private String resolvedImdbId = "";
    private String resolvedVideoId = "";
    private String resolvedSourceMediaType = "";

    private JSONObject currentAccess;

    private boolean requestRunning = false;
    private boolean retryScanPending = false;

    /*
     * Hosted checkout return is not payment proof. Streamix retains the opaque
     * checkout identity returned by PaymentActivity and retries BOTH:
     *
     *   1) /downloads/purchase/verify
     *   2) /downloads/access
     *
     * This matters when the first provider verification races a webhook or a
     * temporary network failure. Repeated "Check payment status" taps therefore
     * re-run real provider verification instead of polling entitlement forever.
     */
    private static final int PAYMENT_CONFIRMATION_MAX_POLLS = 6;
    private static final long PAYMENT_CONFIRMATION_POLL_DELAY_MS = 1500L;

    private static final String STATE_PENDING_PAYMENT_REFERENCE =
            "download_pending_payment_reference";
    private static final String STATE_PENDING_PAYMENT_PROVIDER =
            "download_pending_payment_provider";
    private static final String STATE_AWAITING_PAYMENT_CONFIRMATION =
            "download_awaiting_payment_confirmation";
    private static final String STATE_PAYMENT_VERIFICATION_STATE =
            "download_payment_verification_state";

    private final Handler paymentStatusHandler = new Handler(Looper.getMainLooper());

    private boolean awaitingPaymentConfirmation = false;
    private int paymentAccessCheckAttempt = 0;

    private String pendingPaymentReference = "";
    private String pendingPaymentProvider = "";
    private String lastPaymentVerificationState = "";

    @Override
    protected void onCreate(Bundle _savedInstanceState) {
        super.onCreate(_savedInstanceState);

        binding =
                DownloadBinding.inflate(
                        getLayoutInflater()
                );

        setContentView(
                binding.getRoot()
        );

        initialize(_savedInstanceState);

        FirebaseApp.initializeApp(this);

        initializeLogic();
    }

    private void initialize(Bundle _savedInstanceState) {

        if (_savedInstanceState != null) {
            pendingPaymentReference =
                    safe(_savedInstanceState.getString(STATE_PENDING_PAYMENT_REFERENCE));

            pendingPaymentProvider =
                    normalizePaymentProvider(
                            _savedInstanceState.getString(STATE_PENDING_PAYMENT_PROVIDER)
                    );

            awaitingPaymentConfirmation =
                    _savedInstanceState.getBoolean(
                            STATE_AWAITING_PAYMENT_CONFIRMATION,
                            false
                    );

            lastPaymentVerificationState =
                    safe(_savedInstanceState.getString(STATE_PAYMENT_VERIFICATION_STATE));
        }

        binding.downloadBackButton
                .setOnClickListener(
                        new View.OnClickListener() {
                            @Override
                            public void onClick(View view) {
                                finish();
                            }
                        }
                );

        binding.downloadRetryButton
                .setOnClickListener(
                        new View.OnClickListener() {
                            @Override
                            public void onClick(View view) {
                                beginScan();
                            }
                        }
                );

        binding.downloadActionButton
                .setOnClickListener(
                        new View.OnClickListener() {
                            @Override
                            public void onClick(View view) {
                                handleDownloadAction();
                            }
                        }
                );
    }

    private void initializeLogic() {

        if (!StreamixSession.isLoggedIn(this)) {
            Toast.makeText(
                    this,
                    "Please sign in to download.",
                    Toast.LENGTH_SHORT
            ).show();

            startActivity(
                    new Intent(
                            this,
                            LoginActivity.class
                    )
            );

            finish();
            return;
        }

        readIntentData();
        setupQualityList();
        bindHero();

        deviceId =
                StreamixSession.getOrCreateDeviceId(
                        this
                );

        deviceName =
                StreamixSession.getDeviceName();

        if (
                deviceId == null
                        || deviceId.trim().isEmpty()
        ) {
            showError(
                    "Unable to identify this device.",
                    "Sign in again and retry."
            );
            return;
        }

        accountApi =
                new StreamixAccountApiClient(
                        this
                );

        beginScan();
    }

    private void readIntentData() {

        Intent intent =
                getIntent();

        if (intent == null) {
            return;
        }

        downloadKind =
                safe(
                        intent.getStringExtra(
                                "download_kind"
                        )
                );

        mediaType =
                safe(
                        intent.getStringExtra(
                                "media_type"
                        )
                );

        if (mediaType.isEmpty()) {
            mediaType = "movie";
        }

        tmdbId =
                intent.getIntExtra(
                        "tmdb_id",
                        0
                );

        imdbId =
                safe(
                        intent.getStringExtra(
                                "imdb_id"
                        )
                );

        title =
                safe(
                        intent.getStringExtra(
                                "title"
                        )
                );

        showTitle =
                safe(
                        intent.getStringExtra(
                                "show_title"
                        )
                );

        episodeTitle =
                safe(
                        intent.getStringExtra(
                                "episode_title"
                        )
                );

        seasonNumber =
                intent.getIntExtra(
                        "season_number",
                        0
                );

        episodeNumber =
                intent.getIntExtra(
                        "episode_number",
                        0
                );

        episodeTmdbId =
                intent.getIntExtra(
                        "episode_tmdb_id",
                        0
                );

        releaseDate =
                safe(
                        intent.getStringExtra(
                                "release_date"
                        )
                );

        Object releaseYearExtra =
                intent.getExtras() != null
                        ? intent.getExtras().get("release_year")
                        : null;

        releaseYear =
                parseYear(
                        releaseYearExtra != null
                                ? String.valueOf(releaseYearExtra)
                                : ""
                );

        if (releaseYear <= 0) {
            releaseYear =
                    yearFromDate(
                            releaseDate
                    );
        }

        posterUrl =
                safe(
                        intent.getStringExtra(
                                "poster_url"
                        )
                );

        backdropUrl =
                safe(
                        intent.getStringExtra(
                                "backdrop_url"
                        )
                );

        stillUrl =
                safe(
                        intent.getStringExtra(
                                "still_url"
                        )
                );

        if (stillUrl.isEmpty()) {
            stillUrl =
                    safe(
                            intent.getStringExtra(
                                    "episode_still_url"
                            )
                    );
        }

        if (
                showTitle.isEmpty()
                        && "tv".equalsIgnoreCase(
                        mediaType
                )
        ) {
            showTitle = title;
        }
    }

    private void setupQualityList() {

        qualityAdapter =
                new DownloadQualityAdapter(
                        isTvDevice(),
                        new DownloadQualityAdapter.OnQualitySelectedListener() {
                            @Override
                            public void onQualitySelected(
                                    DownloadQualityOption option
                            ) {
                                selectedOption =
                                        option;

                                updateSelectedQualityUi();
                            }
                        }
                );

        binding.downloadOptionsRecyclerView
                .setLayoutManager(
                        new LinearLayoutManager(
                                this,
                                LinearLayoutManager.VERTICAL,
                                false
                        )
                );

        binding.downloadOptionsRecyclerView
                .setItemAnimator(
                        null
                );

        binding.downloadOptionsRecyclerView
                .setAdapter(
                        qualityAdapter
                );
    }

    private void bindHero() {

        String mainTitle =
                title;

        if (
                "tv".equalsIgnoreCase(
                        mediaType
                )
                        && !episodeTitle.isEmpty()
        ) {
            mainTitle =
                    episodeTitle;
        }

        if (mainTitle.isEmpty()) {
            mainTitle =
                    "Download";
        }

        binding.downloadTitle
                .setText(
                        mainTitle
                );

        if (
                "tv".equalsIgnoreCase(
                        mediaType
                )
        ) {
            StringBuilder subtitle =
                    new StringBuilder();

            if (!showTitle.isEmpty()) {
                subtitle.append(
                        showTitle
                );
            }

            if (
                    seasonNumber >= 0
                            && episodeNumber > 0
            ) {
                if (subtitle.length() > 0) {
                    subtitle.append(" • ");
                }

                subtitle.append("S")
                        .append(
                                seasonNumber
                        )
                        .append(" E")
                        .append(
                                episodeNumber
                        );
            }

            binding.downloadSubtitle
                    .setText(
                            subtitle.toString()
                    );

            binding.downloadEyebrow
                    .setText(
                            "EPISODE DOWNLOAD"
                    );

        } else {
            binding.downloadSubtitle
                    .setText(
                            releaseYear > 0
                                    ? String.valueOf(
                                    releaseYear
                            )
                                    : "Movie"
                    );

            binding.downloadEyebrow
                    .setText(
                            "MOVIE DOWNLOAD"
                    );
        }

        binding.downloadMeta
                .setText(
                        "Choose a quality before downloading"
                );

        String hero =
                !stillUrl.isEmpty()
                        ? stillUrl
                        : !backdropUrl.isEmpty()
                        ? backdropUrl
                        : posterUrl;

        if (hero.isEmpty()) {
            binding.downloadBackdropImage
                    .setImageResource(
                            R.drawable.streamix_overlay_1
                    );
        } else {
            Glide.with(this)
                    .load(hero)
                    .placeholder(
                            R.drawable.streamix_overlay_1
                    )
                    .error(
                            R.drawable.streamix_overlay_1
                    )
                    .centerCrop()
                    .dontAnimate()
                    .into(
                            binding.downloadBackdropImage
                    );
        }

        updateStorageText();
        setActionEnabled(false);
    }

    private void beginScan() {

        if (requestRunning) {
            return;
        }

        if (tmdbId <= 0) {
            showError(
                    "Invalid media",
                    "This title is missing its TMDB identity."
            );
            return;
        }

        paymentStatusHandler.removeCallbacksAndMessages(null);

        if (!hasPendingPaymentIdentity()) {
            awaitingPaymentConfirmation = false;
            lastPaymentVerificationState = "";
        }

        paymentAccessCheckAttempt = 0;

        requestRunning = false;
        currentAccess = null;
        selectedOption = null;

        qualityOptions.clear();

        if (qualityAdapter != null) {
            qualityAdapter.submitItems(
                    qualityOptions
            );
        }

        showScanning();

        /*
         * IMPORTANT:
         * Download source discovery is now entirely local.
         *
         * 1) Resolve TMDB -> IMDb/Stremio identity.
         * 2) Ask installed Stremio add-ons for ranked sources.
         * 3) Build the visible quality cards from those local sources.
         * 4) Ask Streamix backend only for entitlement/payment state.
         */
        beginLocalIdentityResolve();
    }

    private void handleLocalSourceDiscovery(
            List<StreamSource> sources
    ) {

        qualityOptions.clear();

        if (sources != null) {
            /*
             * StreamResolver already returns sources in ranked order.
             * Keep only the first/best source for each visible quality so the
             * existing Download UI stays compact instead of showing dozens of
             * near-duplicate torrent releases.
             *
             * The exact chosen StreamSource recipe is preserved inside the
             * DownloadQualityOption and later copied into StreamixDownloadSpec.
             */
            Map<String, DownloadQualityOption> bestByQuality =
                    new LinkedHashMap<String, DownloadQualityOption>();

            for (StreamSource source : sources) {
                if (!StreamixDownloadSourceResolver.isDownloadableSource(source)) {
                    continue;
                }

                DownloadQualityOption option =
                        new DownloadQualityOption(
                                source
                        );

                if (
                        option.sourceTransportJson.isEmpty()
                                || option.sourceStableKey.isEmpty()
                ) {
                    continue;
                }

                String bucket =
                        option.getQualityBucket();

                if (!bestByQuality.containsKey(bucket)) {
                    bestByQuality.put(
                            bucket,
                            option
                    );
                }
            }

            qualityOptions.addAll(
                    bestByQuality.values()
            );
        }

        Collections.sort(
                qualityOptions,
                new Comparator<DownloadQualityOption>() {
                    @Override
                    public int compare(
                            DownloadQualityOption left,
                            DownloadQualityOption right
                    ) {
                        int l =
                                left != null
                                        ? left.getQualityHeight()
                                        : 0;

                        int r =
                                right != null
                                        ? right.getQualityHeight()
                                        : 0;

                        if (l == r) {
                            return 0;
                        }

                        if (l <= 0) {
                            return 1;
                        }

                        if (r <= 0) {
                            return -1;
                        }

                        return r - l;
                    }
                }
        );

        if (qualityOptions.isEmpty()) {
            showError(
                    "No downloadable source",
                    "Your installed Streamix add-ons did not return a downloadable source for this title."
            );
            return;
        }

        qualityAdapter.submitItems(
                qualityOptions
        );

        showOptions();

        binding.downloadStatusText
                .setText(
                        "Checking download access"
                );

        binding.downloadStatusSubtext
                .setText(
                        "Sources were found locally. Streamix is checking only your subscription or purchase entitlement."
                );

        binding.downloadActionText
                .setText(
                        "Checking…"
                );

        setActionEnabled(false);

        loadCurrentAccess();
    }


    private void loadCurrentAccess() {

        if (requestRunning) {
            return;
        }

        requestRunning = true;

        accountApi.checkLocalDownloadAccess(
                mediaType,
                tmdbId,
                seasonNumber,
                episodeNumber,
                episodeTmdbId,
                deviceId,
                new StreamixAccountApiClient.Callback<JSONObject>() {
                    @Override
                    public void onSuccess(
                            JSONObject result
                    ) {
                        requestRunning = false;

                        JSONObject access =
                                extractAccess(
                                        result
                                );

                        if (access != null) {
                            currentAccess =
                                    access;
                        }

                        renderCurrentAccessState();

                        if (
                                awaitingPaymentConfirmation
                                        && hasPendingPaymentIdentity()
                                        && currentAccess != null
                                        && !currentAccess.optBoolean(
                                        "can_download",
                                        false
                                )
                        ) {
                            paymentStatusHandler.post(
                                    new Runnable() {
                                        @Override
                                        public void run() {
                                            startPaymentConfirmation(true);
                                        }
                                    }
                            );
                        }
                    }

                    @Override
                    public void onError(
                            String error
                    ) {
                        requestRunning = false;

                        currentAccess = null;

                        binding.downloadStatusText
                                .setText(
                                        "Unable to verify download access"
                                );

                        binding.downloadStatusSubtext
                                .setText(
                                        error != null
                                                && !error.trim().isEmpty()
                                                ? error
                                                : "The local sources are ready, but Streamix could not verify your account entitlement."
                                );

                        binding.downloadActionText
                                .setText(
                                        "Try access again"
                                );

                        setActionEnabled(true);
                    }
                }
        );
    }


    private void renderCurrentAccessState() {

        if (currentAccess == null) {
            binding.downloadStatusText
                    .setText(
                            "Checking download access"
                    );

            binding.downloadStatusSubtext
                    .setText(
                            "Streamix is verifying your subscription or purchase entitlement."
                    );

            binding.downloadActionText
                    .setText(
                            "Checking…"
                    );

            setActionEnabled(false);
            return;
        }

        String accessType =
                currentAccess.optString(
                        "access_type",
                        ""
                );

        boolean canDownload =
                currentAccess.optBoolean(
                        "can_download",
                        false
                );

        if (!canDownload) {
            renderAccessBlocked(
                    currentAccess
            );
            return;
        }

        binding.downloadStatusText
                .setText(
                        "Choose your quality"
                );

        if ("testing".equalsIgnoreCase(accessType)) {
            binding.downloadStatusSubtext
                    .setText(
                            "Testing access is enabled. Select a quality to continue."
                    );
        } else if ("subscriber".equalsIgnoreCase(accessType)) {
            binding.downloadStatusSubtext
                    .setText(
                            "Included with your active subscription."
                    );
        } else if ("purchased".equalsIgnoreCase(accessType)) {
            binding.downloadStatusSubtext
                    .setText(
                            "You already own download access to this title."
                    );
        } else if ("reward".equalsIgnoreCase(accessType)) {
            binding.downloadStatusSubtext
                    .setText(
                            "Free download from your daily rewards."
                    );
        } else {
            binding.downloadStatusSubtext
                    .setText(
                            "Select an available quality below."
                    );
        }

        if (selectedOption != null) {
            updateSelectedQualityUi();
        } else {
            binding.downloadActionText
                    .setText(
                            "Choose quality"
                    );

            setActionEnabled(false);
        }
    }

    private void updateSelectedQualityUi() {

        if (selectedOption == null) {
            setActionEnabled(false);
            return;
        }

        binding.downloadSelectedSize
                .setText(
                        selectedOption.getSizeLabel()
                );

        boolean hasStorage =
                hasEnoughStorage(
                        selectedOption
                );

        if (!hasStorage) {
            binding.downloadStorageLabel
                    .setText(
                            "Not enough free storage"
                    );

            binding.downloadActionText
                    .setText(
                            "Insufficient storage"
                    );

            setActionEnabled(false);
            return;
        }

        updateStorageText();

        if (currentAccess == null) {
            binding.downloadStatusText
                    .setText(
                            "Checking download access"
                    );

            binding.downloadStatusSubtext
                    .setText(
                            "The source is selected. Streamix is verifying only your account entitlement."
                    );

            binding.downloadActionText
                    .setText(
                            "Checking…"
                    );

            setActionEnabled(false);
            return;
        }

        boolean canDownload =
                currentAccess.optBoolean(
                        "can_download",
                        false
                );

        if (!canDownload) {
            renderAccessBlocked(
                    currentAccess
            );
            return;
        }

        binding.downloadActionText
                .setText(
                        "Download "
                                + selectedOption.label
                );

        setActionEnabled(true);
    }

    private void beginAccessCheck() {

        if (
                requestRunning
                        || selectedOption == null
        ) {
            return;
        }

        if (!hasEnoughStorage(selectedOption)) {
            updateSelectedQualityUi();
            return;
        }

        requestRunning = true;

        binding.downloadActionText
                .setText(
                        "Checking access…"
                );

        setActionEnabled(false);

        /*
         * Revalidate the commercial gate immediately before prepare.
         * No source, URL, magnet, infoHash or add-on identity is sent.
         */
        accountApi.checkLocalDownloadAccess(
                mediaType,
                tmdbId,
                seasonNumber,
                episodeNumber,
                episodeTmdbId,
                deviceId,
                new StreamixAccountApiClient.Callback<JSONObject>() {
                    @Override
                    public void onSuccess(
                            JSONObject result
                    ) {
                        requestRunning = false;

                        JSONObject access =
                                extractAccess(
                                        result
                                );

                        if (access != null) {
                            currentAccess =
                                    access;
                        }

                        boolean allowed =
                                currentAccess != null
                                        && currentAccess.optBoolean(
                                        "can_download",
                                        false
                                );

                        if (!allowed) {
                            renderAccessBlocked(
                                    currentAccess
                            );
                            return;
                        }

                        beginPrepare();
                    }

                    @Override
                    public void onError(
                            String error
                    ) {
                        requestRunning = false;

                        Toast.makeText(
                                DownloadActivity.this,
                                error != null
                                        ? error
                                        : "Unable to verify download access.",
                                Toast.LENGTH_LONG
                        ).show();

                        updateSelectedQualityUi();
                    }
                }
        );
    }

    /**
     * Resolve only the TMDB -> IMDb/Stremio identity here.
     *
     * No media URL is requested from Streamix. The background download engine
     * will query the installed add-ons and resolve through Direct / Local
     * TorrServer / Private TorrServer / configured engine after the backend has
     * granted access and created the authoritative download record.
     */
    /**
     * Resolve TMDB -> IMDb/Stremio identity, then discover the actual source
     * catalogue from the add-ons installed on this Android device.
     *
     * This method never asks Streamix backend to search for a movie source.
     */
    private void beginLocalIdentityResolve() {

        if (requestRunning) {
            return;
        }

        if (!resolvedVideoId.isEmpty()) {
            beginLocalSourceDiscovery();
            return;
        }

        requestRunning = true;

        binding.downloadActionText
                .setText(
                        "Finding installed add-on sources…"
                );

        setActionEnabled(false);

        StreamixMediaRouter.Request request =
                new StreamixMediaRouter.Request();

        request.tmdbId =
                tmdbId;

        request.mediaType =
                mediaType;

        request.title =
                title;

        request.showTitle =
                showTitle;

        request.posterUrl =
                posterUrl;

        request.backdropUrl =
                backdropUrl;

        request.releaseDate =
                releaseDate;

        request.releaseYear =
                releaseYear > 0
                        ? String.valueOf(
                                releaseYear
                        )
                        : "";

        request.seasonNumber =
                seasonNumber;

        request.episodeNumber =
                episodeNumber;

        request.episodeTmdbId =
                episodeTmdbId;

        request.episodeTitle =
                episodeTitle;

        request.stillUrl =
                stillUrl;

        request.imdbId =
                imdbId;

        StreamixMediaRouter.resolveSourceIdentity(
                this,
                request,
                new StreamixMediaRouter.IdentityCallback() {
                    @Override
                    public void onReady(
                            StreamixMediaRouter.SourceIdentity identity) {

                        requestRunning = false;

                        if (
                                identity == null
                                        || safe(identity.getVideoId()).isEmpty()
                        ) {
                            showError(
                                    "Unable to identify title",
                                    "Streamix could not build the add-on identity required for local source discovery."
                            );
                            return;
                        }

                        resolvedImdbId =
                                safe(
                                        identity.getImdbId()
                                );

                        resolvedVideoId =
                                safe(
                                        identity.getVideoId()
                                );

                        resolvedSourceMediaType =
                                safe(
                                        identity.getSourceMediaType()
                                );

                        beginLocalSourceDiscovery();
                    }

                    @Override
                    public void onError(
                            String error) {

                        requestRunning = false;

                        showError(
                                "Unable to identify title",
                                error != null
                                        && !error.trim().isEmpty()
                                        ? error
                                        : "Unable to prepare local add-on discovery."
                        );
                    }
                }
        );
    }


    private void beginLocalSourceDiscovery() {

        if (requestRunning) {
            return;
        }

        if (resolvedVideoId.isEmpty()) {
            beginLocalIdentityResolve();
            return;
        }

        requestRunning = true;

        binding.downloadStatusText
                .setText(
                        "Checking installed add-ons"
                );

        binding.downloadStatusSubtext
                .setText(
                        "Streamix is finding downloadable sources on this device."
                );

        binding.downloadActionText
                .setText(
                        "Finding sources…"
                );

        setActionEnabled(false);

        StreamixDownloadSourceResolver.discoverSources(
                this,
                resolvedSourceMediaType,
                resolvedVideoId,
                new StreamixDownloadSourceResolver.DiscoveryCallback() {
                    @Override
                    public void onSuccess(
                            List<StreamSource> sources
                    ) {
                        requestRunning = false;

                        handleLocalSourceDiscovery(
                                sources
                        );
                    }

                    @Override
                    public void onConnectionError(
                            String error
                    ) {
                        requestRunning = false;

                        showError(
                                "Connection problem",
                                error != null
                                        && !error.trim().isEmpty()
                                        ? error
                                        : "Couldn't reach your add-ons. Check your connection and try again."
                        );

                        /*
                         * A failed request is not an empty catalogue: keep the
                         * action button alive as a retry instead of showing
                         * "Unavailable".
                         */
                        retryScanPending = true;
                        binding.downloadActionText.setText("Retry");
                        setActionEnabled(true);
                    }

                    @Override
                    public void onError(
                            String error
                    ) {
                        requestRunning = false;

                        showError(
                                "No downloadable source",
                                error != null
                                        && !error.trim().isEmpty()
                                        ? error
                                        : "Installed Streamix add-ons did not return a downloadable source."
                        );
                    }
                }
        );
    }


    private void beginPrepare() {

        if (
                selectedOption == null
                        || requestRunning
        ) {
            return;
        }

        requestRunning = true;

        binding.downloadActionText
                .setText(
                        "Preparing download…"
                );

        setActionEnabled(false);

        /*
         * Backend creates only the authoritative account/download record.
         * The selected StreamSource itself stays on-device and is never sent to
         * Streamix. That means no URL, magnet, infoHash or add-on credential is
         * required by the control plane.
         */
        accountApi.prepareLocalDownload(
                mediaType,
                tmdbId,
                seasonNumber,
                episodeNumber,
                episodeTmdbId,
                title,
                showTitle,
                episodeTitle,
                posterUrl,
                backdropUrl,
                stillUrl,
                releaseDate,
                releaseYear,
                selectedOption.quality,
                selectedOption.sizeBytes,
                selectedOption.mimeType,
                selectedOption.container,
                deviceId,
                deviceName,
                new StreamixAccountApiClient.Callback<JSONObject>() {
                    @Override
                    public void onSuccess(
                            JSONObject result
                    ) {
                        requestRunning = false;

                        handlePreparedDownload(
                                result
                        );
                    }

                    @Override
                    public void onError(
                            String error
                    ) {
                        requestRunning = false;

                        Toast.makeText(
                                DownloadActivity.this,
                                error != null
                                        ? error
                                        : "Unable to prepare download.",
                                Toast.LENGTH_LONG
                        ).show();

                        updateSelectedQualityUi();
                    }
                }
        );
    }

    private void handlePreparedDownload(
            JSONObject root
    ) {

        if (root == null) {
            showError(
                    "Download was not prepared",
                    "The server returned an empty response."
            );
            return;
        }

        JSONObject download =
                root.optJSONObject(
                        "download"
                );

        if (download == null) {
            JSONObject data =
                    root.optJSONObject(
                            "data"
                    );

            if (data != null) {
                download =
                        data.optJSONObject(
                                "download"
                        );
            }
        }

        if (download == null) {
            showError(
                    "Download was not prepared",
                    "The server did not return a download record."
            );
            return;
        }

        if (
                resolvedVideoId.isEmpty()
                        || selectedOption == null
                        || selectedOption.sourceTransportJson.isEmpty()
        ) {
            showError(
                    "Download was not prepared",
                    "The selected local add-on source is missing."
            );
            return;
        }

        StreamixDownloadSpec spec =
                new StreamixDownloadSpec();

        spec.downloadId =
                download.optString(
                        "id",
                        ""
                );

        spec.userId =
                StreamixSession.getUserId(
                        this
                );

        spec.profileId =
                download.optInt(
                        "profile_id",
                        StreamixSession
                                .getSelectedProfileId(
                                        this
                                )
                );

        spec.deviceId =
                deviceId;

        spec.deviceName =
                deviceName;

        /*
         * New local-add-on downloads no longer depend on backend scan_id or
         * option_id. Keep these blank so the persisted record cannot
         * accidentally fall back into the legacy VPS source path.
         */
        spec.scanId =
                "";

        spec.optionId =
                "";

        spec.imdbId =
                resolvedImdbId;

        spec.videoId =
                resolvedVideoId;

        spec.sourceMediaType =
                resolvedSourceMediaType;

        spec.sourceStrategy =
                StreamixDownloadSpec.SOURCE_STRATEGY_LOCAL_ADDON;

        /*
         * Persist the exact locally selected release. The background engine
         * will recreate a fresh playback/download URL from this recipe without
         * asking the Streamix backend for media bytes.
         */
        spec.sourceTransportJson =
                selectedOption.sourceTransportJson;

        spec.sourceStableKey =
                selectedOption.sourceStableKey;

        spec.mediaType =
                download.optString(
                        "media_type",
                        mediaType
                );

        spec.tmdbId =
                download.optInt(
                        "tmdb_id",
                        tmdbId
                );

        spec.seasonNumber =
                download.optInt(
                        "season_number",
                        seasonNumber
                );

        spec.episodeNumber =
                download.optInt(
                        "episode_number",
                        episodeNumber
                );

        spec.episodeTmdbId =
                download.optInt(
                        "episode_tmdb_id",
                        episodeTmdbId
                );

        spec.title =
                download.optString(
                        "title",
                        title
                );

        spec.showTitle =
                download.optString(
                        "show_title",
                        showTitle
                );

        spec.episodeTitle =
                download.optString(
                        "episode_title",
                        episodeTitle
                );

        spec.posterUrl =
                download.optString(
                        "poster_url",
                        posterUrl
                );

        spec.backdropUrl =
                download.optString(
                        "backdrop_url",
                        backdropUrl
                );

        spec.stillUrl =
                download.optString(
                        "still_url",
                        stillUrl
                );

        /*
         * Source metadata comes from the locally selected StreamSource.
         * Backend copies may be incomplete and are not source authority.
         */
        spec.quality =
                selectedOption.quality;

        spec.fileSize =
                selectedOption.sizeBytes;

        spec.mimeType =
                selectedOption.mimeType;

        spec.container =
                selectedOption.container;

        spec.downloadUrl =
                "";

        spec.expiresAt =
                "";

        spec.fileName =
                buildFileName(
                        spec
                );

        spec.status =
                "prepared";

        if (
                spec.downloadId == null
                        || spec.downloadId.trim().isEmpty()
        ) {
            showError(
                    "Download was not prepared",
                    "The server did not return a download ID."
            );
            return;
        }

        /*
         * Backend canonical-download prepare now reuses the same UUID for
         * active/failed retries.  Remove only stale FAILED/DELETED local rows
         * for this same media identity so old historical attempts cannot become
         * extra cards in the Android offline fallback list.  Completed and active
         * copies are never deleted here.
         */
        StreamixDownloadStore.pruneTerminalDuplicatesForMedia(
                this,
                spec.downloadId,
                spec.mediaType,
                spec.tmdbId,
                spec.seasonNumber,
                spec.episodeNumber
        );

        StreamixDownloadStore.save(
                this,
                spec
        );

        boolean scheduled =
                StreamixDownloadScheduler.enqueue(
                        this,
                        spec
                );

        if (!scheduled) {
            showError(
                    "Unable to start download",
                    "Android could not schedule the background transfer."
            );
            return;
        }

        Toast.makeText(
                this,
                "Download started",
                Toast.LENGTH_SHORT
        ).show();

        finish();
    }

    private JSONObject extractAccess(
            JSONObject root
    ) {
        if (root == null) {
            return null;
        }

        JSONObject access =
                root.optJSONObject(
                        "access"
                );

        if (access != null) {
            return access;
        }

        JSONObject data =
                root.optJSONObject(
                        "data"
                );

        if (data != null) {
            access =
                    data.optJSONObject(
                            "access"
                    );

            if (access != null) {
                return access;
            }
        }

        /*
         * Some access endpoints return the access fields at root.
         */
        if (
                root.has("can_download")
                        || root.has("access_type")
        ) {
            return root;
        }

        return null;
    }

    private void renderAccessBlocked(
            JSONObject access
    ) {

        String accessType =
                access != null
                        ? access.optString("access_type", "")
                        : "";

        String reason =
                access != null
                        ? access.optString("reason", "")
                        : "";

        JSONArray purchaseOptions = extractPurchaseOptions(access);
        JSONObject preferred = preferredPurchaseOption(purchaseOptions);
        String preferredAmount = purchaseOptionDisplayAmount(preferred);
        String purchaseSummary = buildPurchaseOptionsSummary(purchaseOptions);

        if (
                "payment_required".equalsIgnoreCase(accessType)
                        || "subscription_expired".equalsIgnoreCase(accessType)
        ) {
            binding.downloadStatusText.setText(
                    awaitingPaymentConfirmation
                            ? "Confirming payment"
                            : ("subscription_expired".equalsIgnoreCase(accessType)
                            ? "Subscription expired"
                            : "Payment required")
            );

            if (awaitingPaymentConfirmation) {
                String state = safe(lastPaymentVerificationState);
                if ("SUCCEEDED".equalsIgnoreCase(state)
                        || "SUCCESS".equalsIgnoreCase(state)
                        || "PAID".equalsIgnoreCase(state)) {
                    binding.downloadStatusSubtext.setText(
                            "Payment is verified. Streamix is still syncing the download entitlement. Tap Check payment status to retry."
                    );
                } else if (!state.isEmpty() && !"VERIFY_ERROR".equalsIgnoreCase(state)) {
                    binding.downloadStatusSubtext.setText(
                            "Provider status: " + state
                                    + ". Streamix will verify the payment again before checking download access."
                    );
                } else {
                    binding.downloadStatusSubtext.setText(
                            "Streamix has not confirmed this purchase yet. Check payment status will verify the provider again before checking access."
                    );
                }
            } else if (!purchaseSummary.isEmpty()) {
                binding.downloadStatusSubtext.setText(
                        "Download access • " + purchaseSummary
                );
            } else {
                binding.downloadStatusSubtext.setText(
                        !reason.isEmpty()
                                ? reason
                                : "No payment method is currently available for this download."
                );
            }

            if (!awaitingPaymentConfirmation) {
                showEarnFreeDownloadLink();
            }

            if (awaitingPaymentConfirmation) {
                binding.downloadActionText.setText("Check payment status");
            } else if (!preferredAmount.isEmpty()) {
                binding.downloadActionText.setText("Pay " + preferredAmount);
            } else if (purchaseOptions != null && purchaseOptions.length() > 0) {
                binding.downloadActionText.setText("Choose payment method");
            } else {
                binding.downloadActionText.setText("Payment unavailable");
            }

            setActionEnabled(
                    awaitingPaymentConfirmation
                            || (purchaseOptions != null && purchaseOptions.length() > 0)
            );
            return;
        }

        binding.downloadStatusText.setText("Download unavailable");
        binding.downloadStatusSubtext.setText(
                !reason.isEmpty()
                        ? reason
                        : "This title cannot be downloaded right now."
        );
        binding.downloadActionText.setText("Unavailable");
        setActionEnabled(false);
    }

    private void handleDownloadAction() {
        if (requestRunning) return;

        if (retryScanPending) {
            retryScanPending = false;
            beginScan();
            return;
        }

        if (currentAccess == null) {
            loadCurrentAccess();
            return;
        }

        String accessType = currentAccess.optString("access_type", "");
        boolean canDownload = currentAccess.optBoolean("can_download", false);

        if (!canDownload
                && ("payment_required".equalsIgnoreCase(accessType)
                || "subscription_expired".equalsIgnoreCase(accessType))) {

            if (awaitingPaymentConfirmation) {
                startPaymentConfirmation(false);
            } else {
                openDownloadPayment();
            }
            return;
        }

        beginAccessCheck();
    }

    /** Adds a tappable "earn a free download" line under the payment message. */
    private void showEarnFreeDownloadLink() {
        CharSequence current = binding.downloadStatusSubtext.getText();
        String base = current != null ? current.toString() : "";
        String link = "Earn a free download with daily tasks \u2192";

        android.text.SpannableStringBuilder text = new android.text.SpannableStringBuilder(base);
        text.append("\n").append(link);
        text.setSpan(
                new android.text.style.ForegroundColorSpan(android.graphics.Color.parseColor("#D5EA32")),
                text.length() - link.length(),
                text.length(),
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        );

        binding.downloadStatusSubtext.setText(text);
        binding.downloadStatusSubtext.setClickable(true);
        binding.downloadStatusSubtext.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent intent = new Intent(DownloadActivity.this, PremiumActivity.class);
                intent.putExtra(PremiumActivity.EXTRA_FOCUS_REWARDS, true);
                startActivity(intent);
            }
        });
    }

    private void openDownloadPayment() {
        if (!StreamixSession.isLoggedIn(this)) {
            Toast.makeText(this, "Please sign in to purchase this download.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (tmdbId <= 0) {
            Toast.makeText(this, "Download information is incomplete.", Toast.LENGTH_SHORT).show();
            return;
        }

        JSONArray purchaseOptions = extractPurchaseOptions(currentAccess);
        if (purchaseOptions == null || purchaseOptions.length() == 0) {
            Toast.makeText(
                    this,
                    "No payment method is currently available for this download.",
                    Toast.LENGTH_LONG
            ).show();
            return;
        }

        Intent intent = new Intent(this, PaymentActivity.class);
        intent.putExtra(PaymentActivity.EXTRA_PAYMENT_PURPOSE, PaymentActivity.PURPOSE_DOWNLOAD);
        intent.putExtra(PaymentActivity.EXTRA_MEDIA_TYPE, mediaType);
        intent.putExtra(PaymentActivity.EXTRA_TMDB_ID, tmdbId);
        intent.putExtra(PaymentActivity.EXTRA_PURCHASE_OPTIONS_JSON, purchaseOptions.toString());

        if ("tv".equalsIgnoreCase(mediaType)) {
            intent.putExtra(PaymentActivity.EXTRA_SEASON_NUMBER, seasonNumber);
            intent.putExtra(PaymentActivity.EXTRA_EPISODE_NUMBER, episodeNumber);
            intent.putExtra(PaymentActivity.EXTRA_EPISODE_TMDB_ID, episodeTmdbId);
        }

        String displayTitle = "tv".equalsIgnoreCase(mediaType)
                && episodeTitle != null && !episodeTitle.trim().isEmpty()
                ? episodeTitle.trim()
                : (title != null && !title.trim().isEmpty() ? title.trim() : "Unlock download");

        String artwork = "tv".equalsIgnoreCase(mediaType)
                && stillUrl != null && !stillUrl.trim().isEmpty()
                ? stillUrl.trim()
                : (backdropUrl != null && !backdropUrl.trim().isEmpty()
                ? backdropUrl.trim()
                : (posterUrl != null ? posterUrl.trim() : ""));

        intent.putExtra(PaymentActivity.EXTRA_DISPLAY_TITLE, displayTitle);
        intent.putExtra(
                PaymentActivity.EXTRA_DISPLAY_SUBTITLE,
                "Choose Paystack in Naira or Lemon Squeezy in USD. Streamix sets each price on the server."
        );
        if (!artwork.isEmpty()) intent.putExtra(PaymentActivity.EXTRA_ARTWORK_URL, artwork);

        // No amount/currency is sent. PaymentActivity renders only purchase_options.
        clearPendingPaymentIdentity();
        startActivityForResult(intent, REQUEST_DOWNLOAD_PAYMENT);
    }

    private void recheckDownloadAccessAfterPayment() {
        awaitingPaymentConfirmation = true;
        startPaymentConfirmation(true);
    }

    /**
     * Starts a complete confirmation cycle. A cycle verifies the stored checkout
     * with the provider through Streamix first, then asks /downloads/access.
     *
     * Manual button taps run one complete cycle. Automatic return handling runs
     * a short bounded series so normal Paystack/Lemon returns require no extra
     * user interaction.
     */
    private void startPaymentConfirmation(boolean automatic) {
        if (accountApi == null) {
            return;
        }

        paymentStatusHandler.removeCallbacksAndMessages(null);
        paymentAccessCheckAttempt = 0;
        awaitingPaymentConfirmation = true;

        runPaymentConfirmationCycle(automatic);
    }

    private void runPaymentConfirmationCycle(final boolean automatic) {
        if (requestRunning || isFinishing()) {
            return;
        }

        binding.downloadStatusText.setText("Confirming payment");
        binding.downloadActionText.setText("Checking…");
        setActionEnabled(false);

        if (!hasPendingPaymentIdentity()) {
            /*
             * Backward compatibility for an old Activity result that did not
             * carry the checkout identity. We can only ask the entitlement
             * endpoint in that case; new PaymentActivity always returns both.
             */
            checkDownloadAccessAfterVerification(automatic, null);
            return;
        }

        requestRunning = true;

        binding.downloadStatusSubtext.setText(
                "Verifying " + paymentProviderDisplayName(pendingPaymentProvider)
                        + " securely with Streamix…"
        );

        accountApi.verifyDownloadPurchaseCheckout(
                pendingPaymentReference,
                pendingPaymentProvider,
                PaymentActivity.PURPOSE_DOWNLOAD,
                new StreamixAccountApiClient.Callback<JSONObject>() {
                    @Override
                    public void onSuccess(JSONObject result) {
                        requestRunning = false;

                        lastPaymentVerificationState =
                                extractPaymentVerificationState(result);

                        checkDownloadAccessAfterVerification(
                                automatic,
                                null
                        );
                    }

                    @Override
                    public void onError(String error) {
                        requestRunning = false;
                        lastPaymentVerificationState = "VERIFY_ERROR";

                        /*
                         * A verification request can race a webhook or fail
                         * transiently. Access is still checked because the
                         * webhook may already have granted entitlement.
                         */
                        checkDownloadAccessAfterVerification(
                                automatic,
                                error
                        );
                    }
                }
        );
    }

    private void checkDownloadAccessAfterVerification(
            final boolean automatic,
            final String verificationError
    ) {
        if (requestRunning || isFinishing()) {
            return;
        }

        requestRunning = true;

        binding.downloadStatusText.setText("Confirming download access");
        binding.downloadStatusSubtext.setText(
                "Checking your Streamix download entitlement…"
        );
        binding.downloadActionText.setText("Checking…");
        setActionEnabled(false);

        accountApi.checkLocalDownloadAccess(
                mediaType,
                tmdbId,
                seasonNumber,
                episodeNumber,
                episodeTmdbId,
                deviceId,
                new StreamixAccountApiClient.Callback<JSONObject>() {
                    @Override
                    public void onSuccess(JSONObject result) {
                        requestRunning = false;

                        JSONObject access = extractAccess(result);
                        if (access != null) {
                            currentAccess = access;
                        }

                        boolean allowed =
                                currentAccess != null
                                        && currentAccess.optBoolean(
                                        "can_download",
                                        false
                                );

                        if (allowed) {
                            paymentStatusHandler.removeCallbacksAndMessages(null);
                            awaitingPaymentConfirmation = false;
                            paymentAccessCheckAttempt = 0;
                            clearPendingPaymentIdentity();

                            binding.downloadStatusText.setText(
                                    "Download access confirmed"
                            );

                            binding.downloadStatusSubtext.setText(
                                    "Streamix verified your payment and download entitlement."
                            );

                            if (
                                    selectedOption != null
                                            && hasEnoughStorage(selectedOption)
                            ) {
                                beginPrepare();
                            } else {
                                renderCurrentAccessState();
                            }

                            return;
                        }

                        if (
                                automatic
                                        && paymentAccessCheckAttempt
                                        < PAYMENT_CONFIRMATION_MAX_POLLS - 1
                        ) {
                            paymentAccessCheckAttempt++;

                            String state =
                                    safe(lastPaymentVerificationState);

                            binding.downloadStatusSubtext.setText(
                                    "Payment is processing"
                                            + (state.isEmpty()
                                            || "VERIFY_ERROR".equalsIgnoreCase(state)
                                            ? ""
                                            : " • " + state)
                                            + " • retrying verification ("
                                            + (paymentAccessCheckAttempt + 1)
                                            + "/"
                                            + PAYMENT_CONFIRMATION_MAX_POLLS
                                            + ")"
                            );

                            paymentStatusHandler.postDelayed(
                                    new Runnable() {
                                        @Override
                                        public void run() {
                                            runPaymentConfirmationCycle(true);
                                        }
                                    },
                                    PAYMENT_CONFIRMATION_POLL_DELAY_MS
                            );

                            return;
                        }

                        awaitingPaymentConfirmation = true;

                        if (
                                verificationError != null
                                        && !verificationError.trim().isEmpty()
                        ) {
                            Toast.makeText(
                                    DownloadActivity.this,
                                    verificationError,
                                    Toast.LENGTH_LONG
                            ).show();
                        }

                        renderAccessBlocked(currentAccess);
                    }

                    @Override
                    public void onError(String error) {
                        requestRunning = false;

                        if (
                                automatic
                                        && paymentAccessCheckAttempt
                                        < PAYMENT_CONFIRMATION_MAX_POLLS - 1
                        ) {
                            paymentAccessCheckAttempt++;

                            paymentStatusHandler.postDelayed(
                                    new Runnable() {
                                        @Override
                                        public void run() {
                                            runPaymentConfirmationCycle(true);
                                        }
                                    },
                                    PAYMENT_CONFIRMATION_POLL_DELAY_MS
                            );

                            return;
                        }

                        awaitingPaymentConfirmation = true;

                        String message =
                                error != null
                                        && !error.trim().isEmpty()
                                        ? error
                                        : verificationError;

                        Toast.makeText(
                                DownloadActivity.this,
                                message != null
                                        && !message.trim().isEmpty()
                                        ? message
                                        : "Unable to confirm download payment yet.",
                                Toast.LENGTH_LONG
                        ).show();

                        renderAccessBlocked(currentAccess);
                    }
                }
        );
    }

    private boolean hasPendingPaymentIdentity() {
        return pendingPaymentReference != null
                && !pendingPaymentReference.trim().isEmpty()
                && pendingPaymentProvider != null
                && !pendingPaymentProvider.trim().isEmpty();
    }

    private void clearPendingPaymentIdentity() {
        pendingPaymentReference = "";
        pendingPaymentProvider = "";
        lastPaymentVerificationState = "";
    }

    private String extractPaymentVerificationState(JSONObject root) {
        if (root == null) {
            return "";
        }

        JSONObject verification =
                root.optJSONObject(
                        "verification"
                );

        JSONObject data =
                root.optJSONObject(
                        "data"
                );

        if (
                verification == null
                        && data != null
        ) {
            verification =
                    data.optJSONObject(
                            "verification"
                    );
        }

        if (verification != null) {
            String state =
                    safe(
                            verification.optString(
                                    "state",
                                    ""
                            )
                    );

            if (!state.isEmpty()) {
                return state.toUpperCase(Locale.US);
            }
        }

        JSONObject payment =
                root.optJSONObject(
                        "payment"
                );

        if (
                payment == null
                        && data != null
        ) {
            payment =
                    data.optJSONObject(
                            "payment"
                    );
        }

        if (payment != null) {
            String state =
                    safe(
                            payment.optString(
                                    "status",
                                    ""
                            )
                    );

            if (!state.isEmpty()) {
                return state.toUpperCase(Locale.US);
            }
        }

        return "";
    }

    private String normalizePaymentProvider(String provider) {
        String value =
                safe(provider)
                        .toLowerCase(Locale.US);

        if (
                "lemon_squeezy".equals(value)
                        || "lemon-squeezy".equals(value)
        ) {
            return "lemonsqueezy";
        }

        if (
                "paystack".equals(value)
                        || "lemonsqueezy".equals(value)
        ) {
            return value;
        }

        return "";
    }

    private String paymentProviderDisplayName(String provider) {
        String normalized =
                normalizePaymentProvider(
                        provider
                );

        if ("paystack".equals(normalized)) {
            return "Paystack";
        }

        if ("lemonsqueezy".equals(normalized)) {
            return "Lemon Squeezy";
        }

        return "payment provider";
    }

    private JSONArray extractPurchaseOptions(JSONObject access) {
        if (access == null) return null;

        JSONArray options = access.optJSONArray("purchase_options");
        if (options == null) options = access.optJSONArray("purchaseOptions");

        if (options == null) {
            JSONObject data = access.optJSONObject("data");
            if (data != null) {
                options = data.optJSONArray("purchase_options");
                if (options == null) options = data.optJSONArray("purchaseOptions");
            }
        }

        return options;
    }

    private JSONObject preferredPurchaseOption(JSONArray options) {
        if (options == null || options.length() == 0) return null;

        JSONObject first = null;
        for (int i = 0; i < options.length(); i++) {
            JSONObject option = options.optJSONObject(i);
            if (option == null) continue;
            if (first == null) first = option;

            String provider = safe(option.optString("provider", ""));
            if ("paystack".equalsIgnoreCase(provider)) return option;
        }
        return first;
    }

    private String purchaseOptionDisplayAmount(JSONObject option) {
        if (option == null) return "";

        String display = safe(option.optString(
                "display_amount",
                option.optString("displayAmount", "")
        ));
        if (!display.isEmpty()) return display;

        String currency = safe(option.optString("currency", "")).toUpperCase(Locale.US);
        Object amountObject = option.opt("amount");
        String amount = amountObject != null ? safe(String.valueOf(amountObject)) : "";
        if (amount.isEmpty()) return "";

        if ("NGN".equals(currency)) return "₦" + amount;
        if ("USD".equals(currency)) return "$" + amount;
        return currency.isEmpty() ? amount : currency + " " + amount;
    }

    private String buildPurchaseOptionsSummary(JSONArray options) {
        if (options == null || options.length() == 0) return "";

        StringBuilder result = new StringBuilder();
        for (int i = 0; i < options.length(); i++) {
            JSONObject option = options.optJSONObject(i);
            if (option == null) continue;

            String provider = safe(option.optString("provider", ""));
            String providerName;
            if ("paystack".equalsIgnoreCase(provider)) {
                providerName = "Paystack";
            } else if ("lemonsqueezy".equalsIgnoreCase(provider)
                    || "lemon_squeezy".equalsIgnoreCase(provider)) {
                providerName = "Lemon Squeezy";
            } else {
                providerName = provider;
            }

            String amount = purchaseOptionDisplayAmount(option);
            if (providerName.isEmpty() && amount.isEmpty()) continue;

            if (result.length() > 0) result.append("  •  ");
            if (!providerName.isEmpty()) result.append(providerName);
            if (!providerName.isEmpty() && !amount.isEmpty()) result.append(" ");
            if (!amount.isEmpty()) result.append(amount);
        }
        return result.toString();
    }

    private void showScanning() {

        retryScanPending = false;

        binding.downloadEmptyState
                .setVisibility(
                        View.GONE
                );

        binding.downloadOptionsRecyclerView
                .setVisibility(
                        View.INVISIBLE
                );

        binding.downloadScanningCard
                .setVisibility(
                        View.VISIBLE
                );

        binding.downloadQualitySkeleton
                .setVisibility(
                        View.VISIBLE
                );

        binding.downloadStatusText
                .setText(
                        "Finding local add-on sources"
                );

        binding.downloadStatusSubtext
                .setText(
                        "Streamix is checking the playback add-ons installed on this device."
                );

        binding.downloadSelectedSize
                .setText(
                        "Choose quality"
                );

        binding.downloadActionText
                .setText(
                        "Finding sources…"
                );

        setActionEnabled(false);
    }

    private void showOptions() {

        binding.downloadScanningCard
                .setVisibility(
                        View.GONE
                );

        binding.downloadQualitySkeleton
                .setVisibility(
                        View.GONE
                );

        binding.downloadEmptyState
                .setVisibility(
                        View.GONE
                );

        binding.downloadOptionsRecyclerView
                .setVisibility(
                        View.VISIBLE
                );

        binding.downloadOptionsRecyclerView
                .setAlpha(
                        1f
                );

        binding.downloadSelectedSize
                .setText(
                        "Choose quality"
                );

        setActionEnabled(false);
    }

    private void showError(
            String title,
            String message
    ) {

        requestRunning = false;

        binding.downloadScanningCard
                .setVisibility(
                        View.GONE
                );

        binding.downloadQualitySkeleton
                .setVisibility(
                        View.GONE
                );

        binding.downloadOptionsRecyclerView
                .setVisibility(
                        View.GONE
                );

        binding.downloadEmptyState
                .setVisibility(
                        View.VISIBLE
                );

        binding.downloadEmptyTitle
                .setText(
                        title != null
                                ? title
                                : "Download unavailable"
                );

        binding.downloadEmptyMessage
                .setText(
                        message != null
                                ? message
                                : "Try again."
                );

        binding.downloadActionText
                .setText(
                        "Unavailable"
                );

        setActionEnabled(false);
    }

    private void setActionEnabled(
            boolean enabled
    ) {

        binding.downloadActionButton
                .setEnabled(
                        enabled
                );

        binding.downloadActionButton
                .setClickable(
                        enabled
                );

        binding.downloadActionButton
                .setAlpha(
                        enabled
                                ? 1f
                                : 0.45f
                );
    }

    private boolean hasEnoughStorage(
            DownloadQualityOption option
    ) {

        if (
                option == null
                        || !option.sizeKnown
                        || option.sizeBytes < 0
        ) {
            /*
             * Unknown server size should not be blocked.
             * The transfer engine will still fail safely if storage
             * actually becomes exhausted.
             */
            return true;
        }

        long available =
                getAvailableStorageBytes();

        if (available < 0) {
            return true;
        }

        return available >= option.sizeBytes;
    }

    private void updateStorageText() {

        long free =
                getAvailableStorageBytes();

        if (free < 0) {
            binding.downloadStorageLabel
                    .setText(
                            "Storage available"
                    );
            return;
        }

        binding.downloadStorageLabel
                .setText(
                        formatBytes(free)
                                + " free"
                );
    }

    private long getAvailableStorageBytes() {

        try {
            File directory =
                    getExternalFilesDir(
                            Environment.DIRECTORY_MOVIES
                    );

            if (directory == null) {
                directory =
                        getFilesDir();
            }

            StatFs statFs =
                    new StatFs(
                            directory.getAbsolutePath()
                    );

            if (
                    Build.VERSION.SDK_INT
                            >= Build.VERSION_CODES.JELLY_BEAN_MR2
            ) {
                return statFs.getAvailableBytes();
            }

            return (long) statFs.getAvailableBlocks()
                    * (long) statFs.getBlockSize();

        } catch (Exception ignored) {
            return -1L;
        }
    }

    private String buildFileName(
            StreamixDownloadSpec spec
    ) {

        StringBuilder builder =
                new StringBuilder();

        if (
                spec.showTitle != null
                        && !spec.showTitle.trim().isEmpty()
        ) {
            builder.append(
                    spec.showTitle.trim()
            );
        } else if (
                spec.title != null
                        && !spec.title.trim().isEmpty()
        ) {
            builder.append(
                    spec.title.trim()
            );
        } else {
            builder.append(
                    "Streamix"
            );
        }

        if (
                "tv".equalsIgnoreCase(
                        spec.mediaType
                )
                        && spec.episodeNumber > 0
        ) {
            builder.append(
                    String.format(
                            Locale.US,
                            " - S%02dE%02d",
                            spec.seasonNumber,
                            spec.episodeNumber
                    )
            );

            if (
                    spec.episodeTitle != null
                            && !spec.episodeTitle
                            .trim()
                            .isEmpty()
            ) {
                builder.append(" - ")
                        .append(
                                spec.episodeTitle
                                        .trim()
                        );
            }
        }

        if (
                spec.quality != null
                        && !spec.quality.trim().isEmpty()
        ) {
            String cleanQuality =
                    spec.quality.trim();

            builder.append(" - ")
                    .append(
                            cleanQuality
                    );

            /*
             * Older backend options stored "1080" while local StreamSource
             * normally stores "1080p". Add "p" only for a numeric quality,
             * never for labels such as AUTO or 4K.
             */
            if (
                    cleanQuality.matches("^\\d{3,4}$")
            ) {
                builder.append("p");
            }
        }

        String extension =
                spec.container != null
                        ? spec.container.trim()
                        .toLowerCase(
                                Locale.US
                        )
                        : "";

        if (extension.isEmpty()) {
            extension = "mp4";
        }

        return sanitizeFileName(
                builder.toString()
        )
                + "."
                + extension;
    }

    private String sanitizeFileName(
            String value
    ) {

        if (value == null) {
            return "Streamix";
        }

        String cleaned =
                value.replaceAll(
                        "[\\\\/:*?\"<>|]",
                        "_"
                )
                        .replaceAll(
                                "\\s+",
                                " "
                        )
                        .trim();

        if (cleaned.isEmpty()) {
            cleaned = "Streamix";
        }

        if (cleaned.length() > 120) {
            cleaned =
                    cleaned.substring(
                            0,
                            120
                    )
                            .trim();
        }

        return cleaned;
    }

    private boolean isTvDevice() {

        int type =
                getResources()
                        .getConfiguration()
                        .uiMode
                        & Configuration.UI_MODE_TYPE_MASK;

        return type
                == Configuration.UI_MODE_TYPE_TELEVISION;
    }

    private int parseYear(
            String value
    ) {

        if (
                value == null
                        || value.trim().isEmpty()
        ) {
            return 0;
        }

        try {
            return Integer.parseInt(
                    value.trim()
            );
        } catch (Exception ignored) {
            return 0;
        }
    }

    private int yearFromDate(
            String value
    ) {

        if (
                value == null
                        || value.length() < 4
        ) {
            return 0;
        }

        try {
            return Integer.parseInt(
                    value.substring(
                            0,
                            4
                    )
            );
        } catch (Exception ignored) {
            return 0;
        }
    }

    private String formatBytes(
            long bytes
    ) {

        if (bytes < 0) {
            return "Unknown";
        }

        double value =
                bytes;

        String[] units =
                {
                        "B",
                        "KB",
                        "MB",
                        "GB",
                        "TB"
                };

        int index = 0;

        while (
                value >= 1024d
                        && index
                        < units.length - 1
        ) {
            value /= 1024d;
            index++;
        }

        if (index == 0) {
            return ((long) value)
                    + " "
                    + units[index];
        }

        return String.format(
                Locale.US,
                "%.1f %s",
                value,
                units[index]
        );
    }

    private String safe(
            String value
    ) {
        return value != null
                ? value.trim()
                : "";
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (
                requestCode == REQUEST_DOWNLOAD_PAYMENT
                        && resultCode == Activity.RESULT_OK
                        && data != null
                        && (
                        data.getBooleanExtra(
                                PaymentActivity.EXTRA_PAYMENT_RETURNED,
                                false
                        )
                                || data.getBooleanExtra(
                                PaymentActivity.EXTRA_PAYMENT_SUCCESS,
                                false
                        )
                )
        ) {
            /*
             * Activity/browser return is not payment evidence. Persist only the
             * opaque checkout identity and use it to perform an authenticated
             * server verification before /downloads/access.
             */
            String reference =
                    safe(
                            data.getStringExtra(
                                    PaymentActivity.EXTRA_CHECKOUT_REFERENCE
                            )
                    );

            String provider =
                    normalizePaymentProvider(
                            data.getStringExtra(
                                    PaymentActivity.EXTRA_PAYMENT_PROVIDER
                            )
                    );

            if (!reference.isEmpty()) {
                pendingPaymentReference = reference;
            }

            if (!provider.isEmpty()) {
                pendingPaymentProvider = provider;
            }

            awaitingPaymentConfirmation = true;
            lastPaymentVerificationState = "";

            recheckDownloadAccessAfterPayment();
        }
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);

        outState.putString(
                STATE_PENDING_PAYMENT_REFERENCE,
                pendingPaymentReference
        );

        outState.putString(
                STATE_PENDING_PAYMENT_PROVIDER,
                pendingPaymentProvider
        );

        outState.putBoolean(
                STATE_AWAITING_PAYMENT_CONFIRMATION,
                awaitingPaymentConfirmation
        );

        outState.putString(
                STATE_PAYMENT_VERIFICATION_STATE,
                lastPaymentVerificationState
        );
    }

    @Override
    protected void onDestroy() {

        paymentStatusHandler.removeCallbacksAndMessages(null);

        if (accountApi != null) {
            accountApi.shutdown();
            accountApi = null;
        }

        binding = null;

        super.onDestroy();
    }
}
