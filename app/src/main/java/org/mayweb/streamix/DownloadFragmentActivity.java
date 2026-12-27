package org.mayweb.streamix;

import android.app.*;
import android.content.*;
import android.content.res.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.media.*;
import android.net.*;
import android.os.*;
import android.text.*;
import android.text.style.*;
import android.util.*;
import android.view.*;
import android.view.View.*;
import android.view.animation.*;
import android.webkit.*;
import android.widget.*;

import androidx.annotation.*;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.firebase.FirebaseApp;

import org.json.JSONArray;
import org.json.JSONObject;
import org.mayweb.streamix.remote.StreamixRemoteManager;

import java.io.*;
import java.util.*;

public class DownloadFragmentActivity extends Fragment {

    private DownloadFragmentBinding binding;

    private StreamixAccountApiClient downloadApi;
    private OfflineDownloadAdapter downloadAdapter;

    private final ArrayList<OfflineDownloadItem> downloadItems =
            new ArrayList<>();

    private String deviceId = "";

    private boolean requestRunning = false;
    private boolean hasLoadedOnce = false;
    private int loadGeneration = 0;

    private Handler localProgressHandler;
    private Runnable localProgressRunnable;

    private Dialog downloadActionDialog;

    @NonNull
    @Override
    public View onCreateView(
            @NonNull LayoutInflater _inflater,
            @Nullable ViewGroup _container,
            @Nullable Bundle _savedInstanceState
    ) {
        binding = DownloadFragmentBinding.inflate(
                _inflater,
                _container,
                false
        );

        initialize(
                _savedInstanceState,
                binding.getRoot()
        );

        FirebaseApp.initializeApp(
                requireContext()
        );

        initializeLogic();

        return binding.getRoot();
    }

    private void initialize(
            Bundle _savedInstanceState,
            View _view
    ) {
        binding.downloadLibraryRefreshButton
                .setOnClickListener(
                        new View.OnClickListener() {
                            @Override
                            public void onClick(View view) {
                                loadDownloads(true);
                            }
                        }
                );


        installStreamixShareReceiveButton();

        binding.downloadLibraryRetryButton
                .setOnClickListener(
                        new View.OnClickListener() {
                            @Override
                            public void onClick(View view) {
                                loadDownloads(true);
                            }
                        }
                );

        binding.downloadLibraryLoginButton
                .setOnClickListener(
                        new View.OnClickListener() {
                            @Override
                            public void onClick(View view) {
                                startActivity(
                                        new Intent(
                                                requireContext(),
                                                LoginActivity.class
                                        )
                                );
                            }
                        }
                );
    }

    private void installStreamixShareReceiveButton() {
        if (binding == null || binding.downloadLibraryRefreshButton == null) {
            return;
        }

        ViewParent rawParent = binding.downloadLibraryRefreshButton.getParent();
        if (!(rawParent instanceof LinearLayout)) {
            return;
        }

        LinearLayout parent = (LinearLayout) rawParent;
        final ImageView receive = new ImageView(requireContext());
        receive.setImageResource(R.drawable.ic_share_receive);
        receive.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        receive.setPadding(downloadDp(12), downloadDp(12), downloadDp(12), downloadDp(12));
        receive.setBackgroundResource(R.drawable.bg_button_info);
        receive.setContentDescription("Receive from Streamix");
        receive.setFocusable(true);

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                downloadDp(46),
                downloadDp(46)
        );
        params.rightMargin = downloadDp(8);

        int refreshIndex = parent.indexOfChild(binding.downloadLibraryRefreshButton);
        parent.addView(receive, Math.max(0, refreshIndex), params);

        receive.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                Intent intent = new Intent(
                        requireContext(),
                        StreamixShareActivity.class
                );
                intent.putExtra(
                        StreamixShareActivity.EXTRA_MODE,
                        StreamixShareActivity.MODE_RECEIVE
                );
                startActivity(intent);
            }
        });
    }

    private void initializeLogic() {
        setupDownloadList();
        setupLocalProgressLoop();
        renderProfileHeader();
        renderStorageSummary();

        /*
         * LOCAL FIRST:
         * A completed download belongs to this device, so opening the Downloads
         * tab must never depend on the WAN or on a still-valid bearer token.
         */
        loadLocalDownloadsFromStore();

        if (!StreamixSession.isLoggedIn(requireContext())) {
            if (!downloadItems.isEmpty()) {
                showContentState();
                renderCountSummary();
            } else {
                showLoggedOutState();
            }
            return;
        }

        deviceId =
                StreamixSession.getOrCreateDeviceId(
                        requireContext()
                );

        if (
                deviceId == null
                        || deviceId.trim().isEmpty()
        ) {
            if (!downloadItems.isEmpty()) {
                showContentState();
                renderCountSummary();
            } else {
                showErrorState(
                        "Unable to identify this device",
                        "Sign in again and retry."
                );
            }
            return;
        }

        downloadApi =
                new StreamixAccountApiClient(
                        requireContext()
                );

        loadDownloads(false);
    }

    private void loadLocalDownloadsFromStore() {
        if (
                !isAdded()
                        || downloadAdapter == null
        ) {
            return;
        }

        ArrayList<StreamixDownloadSpec> localSpecs =
                StreamixDownloadStore.getAllForCurrentProfile(
                        requireContext()
                );

        java.util.LinkedHashMap<String, OfflineDownloadItem> canonical =
                new java.util.LinkedHashMap<>();

        /*
         * getAllForCurrentProfile() is sorted newest-first. For device-local UI
         * state, the newest lifecycle record is authoritative. This is important
         * after deletion: a fresh DELETED tombstone must not be replaced by an
         * older COMPLETED record for the same movie/episode.
         */
        for (StreamixDownloadSpec spec : localSpecs) {
            OfflineDownloadItem item =
                    OfflineDownloadItem.fromLocalSpec(spec);

            if (item == null) {
                continue;
            }

            String key = canonicalDownloadKey(item);

            if (!canonical.containsKey(key)) {
                canonical.put(key, item);
            }
        }

        downloadItems.clear();
        downloadItems.addAll(canonical.values());

        downloadAdapter.submitItems(downloadItems);
        renderCountSummary();
        renderStorageSummary();
    }


    private void setupDownloadList() {
        downloadAdapter =
                new OfflineDownloadAdapter(
                        isTvLayout(),
                        new OfflineDownloadAdapter.OnDownloadClickListener() {
                            @Override
                            public void onDownloadClick(
                                    OfflineDownloadItem item
                            ) {
                                onDownloadItemSelected(
                                        item
                                );
                            }

                            @Override
                            public void onDownloadLongClick(
                                    OfflineDownloadItem item
                            ) {
                                showDownloadActions(
                                        item
                                );
                            }
                        }
                );

        binding.downloadLibraryRecyclerView
                .setLayoutManager(
                        new LinearLayoutManager(
                                requireContext(),
                                LinearLayoutManager.VERTICAL,
                                false
                        )
                );

        binding.downloadLibraryRecyclerView
                .setItemAnimator(
                        null
                );

        binding.downloadLibraryRecyclerView
                .setClipToPadding(
                        false
                );

        binding.downloadLibraryRecyclerView
                .setAdapter(
                        downloadAdapter
                );
    }

    private void renderProfileHeader() {
        if (binding == null) {
            return;
        }

        String profileName =
                StreamixSession.getSelectedProfileName(
                        requireContext()
                );

        if (
                profileName == null
                        || profileName.trim().isEmpty()
        ) {
            profileName =
                    StreamixSession.getName(
                            requireContext()
                    );
        }

        if (
                profileName == null
                        || profileName.trim().isEmpty()
        ) {
            profileName = "Primary profile";
        }

        String suffix =
                StreamixSession.isSelectedProfileKids(
                        requireContext()
                )
                        ? " • Kids"
                        : "";

        binding.downloadLibraryProfileText
                .setText(
                        profileName + suffix
                );
    }

    private void renderStorageSummary() {
        if (binding == null) {
            return;
        }

        long freeBytes =
                getAvailableStorageBytes();

        if (freeBytes < 0) {
            binding.downloadLibraryStorageValue
                    .setText(
                            "Storage unavailable"
                    );
        } else {
            binding.downloadLibraryStorageValue
                    .setText(
                            formatBytes(freeBytes)
                                    + " free"
                    );
        }
    }

    private void loadDownloads(
            boolean userInitiated
    ) {
        if (
                binding == null
                        || requestRunning
        ) {
            return;
        }

        if (!StreamixSession.isLoggedIn(requireContext())) {
            loadLocalDownloadsFromStore();

            if (!downloadItems.isEmpty()) {
                showContentState();
                renderCountSummary();
            } else {
                showLoggedOutState();
            }
            return;
        }

        if (downloadApi == null) {
            downloadApi =
                    new StreamixAccountApiClient(
                            requireContext()
                    );
        }

        if (
                deviceId == null
                        || deviceId.trim().isEmpty()
        ) {
            deviceId =
                    StreamixSession.getOrCreateDeviceId(
                            requireContext()
                    );
        }

        if (
                deviceId == null
                        || deviceId.trim().isEmpty()
        ) {
            showErrorState(
                    "Unable to identify this device",
                    "Sign in again and retry."
            );
            return;
        }

        if (StreamixSession.isSelectedProfilePinProtected(requireContext())
                && !StreamixProfileAccess.hasActiveToken(
                StreamixSession.getSelectedProfileId(requireContext()))) {
            ensureDownloadsProfileAccess(userInitiated);
            return;
        }

        requestRunning = true;

        final int generation =
                ++loadGeneration;

        if (
                !hasLoadedOnce
                        || downloadItems.isEmpty()
        ) {
            showLoadingState();
        } else {
            binding.downloadLibraryRefreshButton
                    .animate()
                    .rotationBy(180f)
                    .setDuration(220L)
                    .start();
        }

        downloadApi.getDownloads(
                deviceId,
                1,
                50,
                new StreamixAccountApiClient.Callback<JSONObject>() {
                    @Override
                    public void onSuccess(
                            JSONObject result
                    ) {
                        if (
                                binding == null
                                        || generation != loadGeneration
                        ) {
                            return;
                        }

                        requestRunning = false;
                        hasLoadedOnce = true;

                        ArrayList<OfflineDownloadItem> parsed =
                                parseDownloadItems(
                                        result
                                );

                        downloadItems.clear();
                        downloadItems.addAll(parsed);

                        downloadAdapter.submitItems(
                                downloadItems
                        );

                        hideLoadingState();
                        renderProfileHeader();
                        renderStorageSummary();
                        renderCountSummary();

                        if (downloadItems.isEmpty()) {
                            showEmptyState();
                        } else {
                            showContentState();
                        }
                    }

                    @Override
                    public void onError(
                            String error
                    ) {
                        if (
                                binding == null
                                        || generation != loadGeneration
                        ) {
                            return;
                        }

                        requestRunning = false;
                        hasLoadedOnce = true;

                        hideLoadingState();

                        if (StreamixProfileUnlockCoordinator.isProfileLockedError(error)) {
                            recoverDownloadsProfileAccess(userInitiated);
                            return;
                        }

                        if (!downloadItems.isEmpty()) {
                            Toast.makeText(
                                    requireContext(),
                                    error != null
                                            ? error
                                            : "Unable to refresh downloads.",
                                    Toast.LENGTH_LONG
                            ).show();

                            showContentState();
                            return;
                        }

                        showErrorState(
                                "Unable to load downloads",
                                StreamixProfileUnlockCoordinator.friendlyContentError(error)
                        );
                    }
                }
        );
    }

    private void ensureDownloadsProfileAccess(final boolean userInitiated) {
        if (!isAdded()) return;
        StreamixProfileUnlockCoordinator.ensureSelectedProfileAccess(requireActivity(),
                new StreamixProfileUnlockCoordinator.Callback() {
                    @Override public void onGranted() { if (isAdded() && binding != null) loadDownloads(userInitiated); }
                    @Override public void onCancelled() { if (isAdded() && binding != null) showDownloadsLockedState(); }
                    @Override public void onError(String message) {
                        if (isAdded() && binding != null) showErrorState("Unable to unlock profile",
                                message != null && !message.trim().isEmpty() ? message : "Unlock this profile to view its downloads.");
                    }
                });
    }

    private void recoverDownloadsProfileAccess(final boolean userInitiated) {
        if (!isAdded()) return;
        StreamixProfileUnlockCoordinator.recoverSelectedProfileAccess(requireActivity(),
                new StreamixProfileUnlockCoordinator.Callback() {
                    @Override public void onGranted() { if (isAdded() && binding != null) loadDownloads(userInitiated); }
                    @Override public void onCancelled() { if (isAdded() && binding != null) showDownloadsLockedState(); }
                    @Override public void onError(String message) {
                        if (isAdded() && binding != null) showErrorState("Unable to unlock profile",
                                message != null && !message.trim().isEmpty() ? message : "Unlock this profile to view its downloads.");
                    }
                });
    }

    private void showDownloadsLockedState() {
        showErrorState("Locked profile", "Unlock this profile to view its downloads.");
        if (binding != null && binding.downloadLibraryRetryButton != null) {
            binding.downloadLibraryRetryButton.setText("Unlock");
            binding.downloadLibraryRetryButton.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) { ensureDownloadsProfileAccess(true); }
            });
        }
    }

    private ArrayList<OfflineDownloadItem> parseDownloadItems(
            JSONObject root
    ) {
        /*
         * download_id is an internal/backend identifier, not the visible identity
         * of a Downloads card. Claims and old retries can legitimately change the
         * UUID, so collapse by exact movie/episode identity instead.
         */
        java.util.LinkedHashMap<String, OfflineDownloadItem> canonical =
                new java.util.LinkedHashMap<>();

        JSONArray array =
                extractDownloadArray(root);

        if (array != null) {
            for (
                    int i = 0;
                    i < array.length();
                    i++
            ) {
                JSONObject object =
                        array.optJSONObject(i);

                if (object == null) {
                    continue;
                }

                OfflineDownloadItem item =
                        new OfflineDownloadItem(object);

                /*
                 * Local device state decides whether this title is actually
                 * available offline. A Share/claim can change download UUIDs,
                 * so resolve the newest local record by media identity first.
                 * If that newest record is DELETED, it must override an older
                 * backend COMPLETED response and render REMOVED immediately.
                 */
                StreamixDownloadSpec localSpec =
                        resolveAuthoritativeLocalState(item);

                OfflineDownloadItem displayItem =
                        buildDisplayItemWithLocalState(item, localSpec);

                putCanonicalDownload(canonical, displayItem, true);
            }
        }

        /*
         * Keep offline fallback records, but never let an old UUID create a second
         * card for the same movie/episode. Equal rank keeps the server canonical
         * record that was inserted above.
         */
        ArrayList<StreamixDownloadSpec> localSpecs =
                StreamixDownloadStore.getAllForCurrentProfile(
                        requireContext()
                );

        for (StreamixDownloadSpec spec : localSpecs) {
            OfflineDownloadItem localItem =
                    OfflineDownloadItem.fromLocalSpec(spec);

            if (localItem == null) {
                continue;
            }

            /*
             * localSpecs is newest-first. Only add the first local record for
             * media that the backend did not return. Never allow an older
             * COMPLETED row to replace a newer DELETED tombstone.
             */
            String key = canonicalDownloadKey(localItem);
            if (!canonical.containsKey(key)) {
                canonical.put(key, localItem);
            }
        }

        return new ArrayList<>(canonical.values());
    }


    /**
     * Resolve the newest local lifecycle record for the logical movie/episode.
     * UUID is only a fast fallback because Share/claim can re-key a download.
     */
    private StreamixDownloadSpec resolveAuthoritativeLocalState(
            OfflineDownloadItem item
    ) {
        if (item == null || !isAdded()) {
            return null;
        }

        if (item.tmdbId > 0) {
            StreamixDownloadSpec latest =
                    StreamixDownloadStore.findLatestForMedia(
                            requireContext(),
                            item.mediaType,
                            item.tmdbId,
                            item.seasonNumber,
                            item.episodeNumber
                    );

            if (latest != null) {
                return latest;
            }
        }

        if (item.id != null && !item.id.trim().isEmpty()) {
            return StreamixDownloadStore.get(
                    requireContext(),
                    item.id
            );
        }

        return null;
    }


    /**
     * OfflineDownloadItem intentionally requires matching UUIDs in
     * applyLocalSpec(). When a claim changed the UUID, create the card from the
     * authoritative local spec instead of silently falling back to stale server
     * availability.
     */
    private OfflineDownloadItem buildDisplayItemWithLocalState(
            OfflineDownloadItem serverItem,
            StreamixDownloadSpec localSpec
    ) {
        if (serverItem == null) {
            return null;
        }

        if (localSpec == null) {
            return serverItem;
        }

        String serverId = serverItem.id != null
                ? serverItem.id.trim()
                : "";

        String localId = localSpec.downloadId != null
                ? localSpec.downloadId.trim()
                : "";

        if (!serverId.isEmpty() && serverId.equals(localId)) {
            serverItem.applyLocalSpec(localSpec);
            return serverItem;
        }

        OfflineDownloadItem localItem =
                OfflineDownloadItem.fromLocalSpec(localSpec);

        return localItem != null
                ? localItem
                : serverItem;
    }

    private void putCanonicalDownload(
            java.util.LinkedHashMap<String, OfflineDownloadItem> canonical,
            OfflineDownloadItem candidate,
            boolean replaceEqualRank
    ) {
        if (canonical == null || candidate == null) {
            return;
        }

        String key = canonicalDownloadKey(candidate);
        OfflineDownloadItem existing = canonical.get(key);

        if (existing == null) {
            canonical.put(key, candidate);
            return;
        }

        int candidateRank = canonicalDownloadRank(candidate);
        int existingRank = canonicalDownloadRank(existing);

        if (candidateRank > existingRank
                || (replaceEqualRank && candidateRank == existingRank)) {
            canonical.put(key, candidate);
        }
    }

    private String canonicalDownloadKey(
            OfflineDownloadItem item
    ) {
        if (item == null) {
            return "missing";
        }

        String type = item.mediaType == null
                ? "movie"
                : item.mediaType.trim().toLowerCase(java.util.Locale.US);

        if ("series".equals(type)
                || "show".equals(type)
                || "tvshow".equals(type)
                || "tv_show".equals(type)) {
            type = "tv";
        }

        if (item.tmdbId <= 0) {
            return "id:" + (item.id == null ? "" : item.id.trim());
        }

        if ("tv".equals(type)) {
            return "tv:"
                    + item.tmdbId
                    + ":s" + item.seasonNumber
                    + ":e" + item.episodeNumber;
        }

        return "movie:" + item.tmdbId;
    }

    private int canonicalDownloadRank(
            OfflineDownloadItem item
    ) {
        if (item == null) {
            return -1;
        }

        if (item.isReadyOffline()) {
            return 600;
        }

        String status = item.getEffectiveStatus();
        status = status == null
                ? ""
                : status.trim().toLowerCase(java.util.Locale.US);

        if ("completed".equals(status)) return 500;
        if ("started".equals(status) || "downloading".equals(status)) return 400;
        if ("paused".equals(status) || "retrying".equals(status) || "prepared".equals(status)) return 300;
        if ("failed".equals(status)) return 200;
        if ("deleted".equals(status)) return 100;
        return 0;
    }

    /*
     * The README confirms GET /downloads is paginated but does not
     * specify one exact top-level envelope name. This parser therefore
     * accepts the common envelopes already used by the Streamix API
     * without changing any item field semantics.
     */
    private JSONArray extractDownloadArray(
            JSONObject root
    ) {
        if (root == null) {
            return null;
        }

        JSONArray array =
                root.optJSONArray("results");

        if (array == null) {
            array =
                    root.optJSONArray("downloads");
        }

        if (array == null) {
            array =
                    root.optJSONArray("items");
        }

        Object data =
                root.opt("data");

        if (
                array == null
                        && data instanceof JSONArray
        ) {
            array =
                    (JSONArray) data;
        }

        if (
                array == null
                        && data instanceof JSONObject
        ) {
            JSONObject dataObject =
                    (JSONObject) data;

            array =
                    dataObject.optJSONArray(
                            "results"
                    );

            if (array == null) {
                array =
                        dataObject.optJSONArray(
                                "downloads"
                        );
            }

            if (array == null) {
                array =
                        dataObject.optJSONArray(
                                "items"
                        );
            }

            if (array == null) {
                array =
                        dataObject.optJSONArray(
                                "data"
                        );
            }
        }

        return array;
    }

    private void renderCountSummary() {
        if (binding == null) {
            return;
        }

        int ready = 0;
        int active = 0;
        int paused = 0;

        for (
                OfflineDownloadItem item
                : downloadItems
        ) {
            if (item == null) {
                continue;
            }

            if (item.isReadyOffline()) {
                ready++;
            }

            if (
                    item.isActiveTransfer()
                            || item.isRetrying()
            ) {
                active++;
            }

            if (item.isPaused()) {
                paused++;
            }
        }

        StringBuilder builder =
                new StringBuilder();

        if (ready > 0) {
            builder.append(
                    ready
            )
                    .append(
                            " ready offline"
                    );
        }

        if (active > 0) {
            if (builder.length() > 0) {
                builder.append(" • ");
            }

            builder.append(
                    active
            )
                    .append(
                            " active"
                    );
        }

        if (paused > 0) {
            if (builder.length() > 0) {
                builder.append(" • ");
            }

            builder.append(
                    paused
            )
                    .append(
                            " paused"
                    );
        }

        if (builder.length() == 0) {
            builder.append(
                    downloadItems.size()
            )
                    .append(
                            downloadItems.size() == 1
                                    ? " item"
                                    : " items"
                    );
        }

        binding.downloadLibraryCountValue
                .setText(
                        builder.toString()
                );
    }

    private void setupLocalProgressLoop() {
        localProgressHandler =
                new Handler(
                        Looper.getMainLooper()
                );

        localProgressRunnable =
                new Runnable() {
                    @Override
                    public void run() {
                        if (binding == null) {
                            return;
                        }

                        refreshLocalDownloadState();

                        if (
                                localProgressHandler != null
                                        && localProgressRunnable != null
                        ) {
                            localProgressHandler.postDelayed(
                                    localProgressRunnable,
                                    850L
                            );
                        }
                    }
                };
    }

    private void startLocalProgressLoop() {
        if (
                localProgressHandler == null
                        || localProgressRunnable == null
        ) {
            return;
        }

        localProgressHandler.removeCallbacks(
                localProgressRunnable
        );

        localProgressHandler.post(
                localProgressRunnable
        );
    }

    private void stopLocalProgressLoop() {
        if (
                localProgressHandler != null
                        && localProgressRunnable != null
        ) {
            localProgressHandler.removeCallbacks(
                    localProgressRunnable
            );
        }
    }

    private void refreshLocalDownloadState() {
        if (
                binding == null
                        || downloadAdapter == null
                        || downloadItems.isEmpty()
        ) {
            return;
        }

        boolean changed =
                false;

        for (
                int i = 0;
                i < downloadItems.size();
                i++
        ) {
            OfflineDownloadItem item =
                    downloadItems.get(i);

            if (
                    item == null
                            || item.id == null
                            || item.id.trim().isEmpty()
            ) {
                continue;
            }

            String beforeStatus =
                    item.getEffectiveStatus();

            long beforeBytes =
                    item.getDownloadedBytes();

            boolean beforeReady =
                    item.isReadyOffline();

            String beforeError =
                    item.getLocalLastError();

            StreamixDownloadSpec localSpec =
                    resolveAuthoritativeLocalState(item);

            OfflineDownloadItem refreshed =
                    buildDisplayItemWithLocalState(item, localSpec);

            boolean replacedObject =
                    refreshed != null && refreshed != item;

            if (replacedObject) {
                downloadItems.set(i, refreshed);
                item = refreshed;
            }

            boolean itemChanged =
                    refreshed != null
                            && (
                            replacedObject
                                    || !beforeStatus.equals(
                                    item.getEffectiveStatus()
                            )
                                    || beforeBytes
                                    != item.getDownloadedBytes()
                                    || beforeReady
                                    != item.isReadyOffline()
                                    || !beforeError.equals(
                                    item.getLocalLastError()
                            )
                    );

            /*
             * If buildDisplayItemWithLocalState replaced the object above, the
             * status comparison still catches DELETED/REMOVED. notifyItemChanged
             * is enough because the card remains in the same logical position.
             */
            if (itemChanged) {
                changed = true;

                downloadAdapter.notifyItemChanged(
                        i
                );
            }
        }

        if (changed) {
            renderCountSummary();
        }
    }

    private void onDownloadItemSelected(
            OfflineDownloadItem item
    ) {
        if (item == null) {
            return;
        }

        if (item.isReadyOffline()) {
            openOfflinePlayback(
                    item
            );

            return;
        }

        /*
         * For active/paused/retrying/failed records, a normal tap on
         * the card opens the same manager as long-press. The user can
         * still long-press anywhere on the card as requested.
         */
        showDownloadActions(
                item
        );
    }

    private void openOfflinePlayback(
            OfflineDownloadItem item
    ) {
        if (
                item == null
                        || !isAdded()
        ) {
            return;
        }

        StreamixDownloadSpec spec =
                buildOfflineSpec(item);

        if (
                spec == null
                        || !StreamixDownloadStore
                        .hasUsableLocalFile(spec)
        ) {
            Toast.makeText(
                    requireContext(),
                    "This downloaded file is no longer available on the device.",
                    Toast.LENGTH_LONG
            ).show();

            refreshLocalDownloadState();
            renderCountSummary();
            return;
        }

        StreamixOfflinePlayback.open(
                requireContext(),
                spec,
                0
        );
    }


    private void watchDownloadedOnTv(
            OfflineDownloadItem item
    ) {
        if (
                item == null
                        || !isAdded()
        ) {
            return;
        }

        /*
         * Cached entitlement is intentional: a downloaded movie must still be
         * castable when the WAN/Internet is down.
         */
        if (
                !StreamixSession.isLoggedIn(
                        requireContext()
                )
                        || !StreamixSession.isPro(
                        requireContext()
                )
        ) {
            Toast.makeText(
                    requireContext(),
                    "Watch on TV requires Streamix Premium.",
                    Toast.LENGTH_LONG
            ).show();
            return;
        }

        if (
                !StreamixRemoteManager
                .hasSelectedTvReadyForLocalPlayback(
                        requireContext()
                )
        ) {
            Toast.makeText(
                    requireContext(),
                    "No paired TV is connected. Open Remote TV and connect your TV first.",
                    Toast.LENGTH_LONG
            ).show();
            return;
        }

        StreamixDownloadSpec spec =
                buildOfflineSpec(item);

        if (
                spec == null
                        || !StreamixDownloadStore
                        .hasUsableLocalFile(spec)
        ) {
            Toast.makeText(
                    requireContext(),
                    "This downloaded file is no longer available on the device.",
                    Toast.LENGTH_LONG
            ).show();

            refreshLocalDownloadState();
            return;
        }

        int resumeSeconds =
                StreamixOfflinePlayback
                .resolveResumeSeconds(
                        requireContext(),
                        spec,
                        0
                );

        StreamixLocalCastService.startCast(
                requireContext(),
                spec,
                resumeSeconds
        );
    }


    private StreamixDownloadSpec buildOfflineSpec(
            OfflineDownloadItem item
    ) {
        if (item == null) {
            return null;
        }

        StreamixDownloadSpec existing =
                StreamixDownloadStore.get(
                        requireContext(),
                        item.id
                );

        if (existing != null
                && StreamixDownloadStore.hasUsableLocalFile(existing)) {
            return existing;
        }

        /*
         * The backend canonical/claim UUID can differ from the UUID under
         * which Android originally saved the physical file. Continue Watching
         * already resolves completed downloads by media identity, so use the
         * same bridge here before declaring the file missing.
         */
        StreamixDownloadSpec completedForMedia =
                StreamixDownloadStore.findCompletedForMedia(
                        requireContext(),
                        item.mediaType,
                        item.tmdbId,
                        item.seasonNumber,
                        item.episodeNumber
                );

        if (completedForMedia != null
                && StreamixDownloadStore.hasUsableLocalFile(completedForMedia)) {
            return completedForMedia;
        }

        /*
         * Recovery for a file that is physically complete but whose local
         * status was changed by an older Share claim/migration. The Share
         * action will normalize this back to completed before opening.
         */
        StreamixDownloadSpec usableForMedia =
                StreamixDownloadStore.findUsableForMedia(
                        requireContext(),
                        item.mediaType,
                        item.tmdbId,
                        item.seasonNumber,
                        item.episodeNumber
                );

        if (usableForMedia != null
                && StreamixDownloadStore.hasUsableLocalFile(usableForMedia)) {
            return usableForMedia;
        }

        /*
         * Compatibility fallback for a completed record created before the
         * current local transfer store.
         */
        StreamixDownloadSpec spec =
                new StreamixDownloadSpec();

        spec.downloadId =
                item.id == null ? "" : item.id;

        spec.mediaType =
                item.mediaType == null
                        ? "movie"
                        : item.mediaType;

        spec.tmdbId = item.tmdbId;
        spec.title = item.getPrimaryTitle();
        spec.posterUrl =
                item.posterUrl == null
                        ? ""
                        : item.posterUrl;
        spec.backdropUrl =
                item.backdropUrl == null
                        ? ""
                        : item.backdropUrl;
        spec.quality =
                item.quality == null
                        ? ""
                        : item.quality;
        spec.localPath = item.getLocalPath();
        spec.status =
                item.isReadyOffline()
                        ? "completed"
                        : item.getEffectiveStatus();

        if (item.isEpisode()) {
            spec.mediaType = "tv";
            spec.seasonNumber = item.seasonNumber;
            spec.episodeNumber = item.episodeNumber;
            spec.episodeTmdbId = item.episodeTmdbId;
            spec.showTitle = item.getPrimaryTitle();
            spec.episodeTitle =
                    item.episodeTitle == null
                            ? ""
                            : item.episodeTitle;
            spec.stillUrl =
                    item.stillUrl == null
                            ? ""
                            : item.stillUrl;
        }

        return spec;
    }


    /**
     * Open Streamix Share using the UUID that actually owns the physical local
     * file, not blindly using the backend UUID currently displayed by the card.
     *
     * This also repairs a previous Share claim that re-keyed the local record
     * and left an already-created Download item holding the old UUID.
     */
    private void openStreamixShare(
            OfflineDownloadItem item
    ) {
        if (
                item == null
                        || !isAdded()
        ) {
            return;
        }

        StreamixDownloadSpec spec =
                buildOfflineSpec(
                        item
                );

        if (
                spec == null
                        || !StreamixDownloadStore.hasUsableLocalFile(spec)
        ) {
            Toast.makeText(
                    requireContext(),
                    "This downloaded file is no longer available on the device.",
                    Toast.LENGTH_LONG
            ).show();

            refreshLocalDownloadState();
            renderCountSummary();
            return;
        }

        File localFile =
                new File(
                        spec.localPath
                );

        /*
         * The Share action is only presented for a ready-offline item. Keep the
         * Android-side transfer state completed even if an earlier backend claim
         * returned a different lifecycle/status word.
         */
        spec.status = "completed";
        spec.downloadedBytes =
                Math.max(
                        spec.downloadedBytes,
                        localFile.length()
                );

        if (spec.fileSize <= 0L) {
            spec.fileSize =
                    localFile.length();
        }

        StreamixDownloadStore.save(
                requireContext(),
                spec
        );

        Intent intent =
                new Intent(
                        requireContext(),
                        StreamixShareActivity.class
                );

        intent.putExtra(
                StreamixShareActivity.EXTRA_MODE,
                StreamixShareActivity.MODE_SEND
        );

        intent.putExtra(
                StreamixShareActivity.EXTRA_DOWNLOAD_ID,
                spec.downloadId
        );

        startActivity(
                intent
        );
    }


    private void showDownloadActions(
            final OfflineDownloadItem item
    ) {
        if (
                item == null
                        || !isAdded()
        ) {
            return;
        }

        if (
                downloadActionDialog != null
                        && downloadActionDialog.isShowing()
        ) {
            downloadActionDialog.dismiss();
        }

        final Dialog dialog =
                new Dialog(
                        requireContext()
                );

        dialog.requestWindowFeature(
                Window.FEATURE_NO_TITLE
        );

        LinearLayout panel =
                new LinearLayout(
                        requireContext()
                );

        panel.setOrientation(
                LinearLayout.VERTICAL
        );

        panel.setPadding(
                downloadDp(22),
                downloadDp(20),
                downloadDp(22),
                downloadDp(18)
        );

        GradientDrawable panelBackground =
                new GradientDrawable();

        panelBackground.setColor(
                Color.parseColor(
                        "#F51A1A1A"
                )
        );

        panelBackground.setCornerRadius(
                downloadDp(22)
        );

        panelBackground.setStroke(
                downloadDp(1),
                Color.parseColor(
                        "#28FFFFFF"
                )
        );

        panel.setBackground(
                panelBackground
        );

        TextView titleView =
                new TextView(
                        requireContext()
                );

        titleView.setText(
                item.getPrimaryTitle()
        );

        titleView.setTextColor(
                Color.WHITE
        );

        titleView.setTextSize(
                isTvLayout()
                        ? 22f
                        : 19f
        );

        titleView.setTypeface(
                Typeface.DEFAULT,
                Typeface.BOLD
        );

        titleView.setMaxLines(
                2
        );

        titleView.setEllipsize(
                TextUtils.TruncateAt.END
        );

        panel.addView(
                titleView,
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                )
        );

        String episodeLine =
                item.getEpisodeLine();

        TextView subtitle =
                new TextView(
                        requireContext()
                );

        StringBuilder subtitleText =
                new StringBuilder();

        if (!episodeLine.isEmpty()) {
            subtitleText.append(
                    episodeLine
            )
                    .append(
                            "\n"
                    );
        }

        subtitleText.append(
                item.getQualityLabel()
        )
                .append(
                        " • "
                )
                .append(
                        item.getSizeText()
                );

        if (item.shouldShowProgress()) {
            subtitleText.append(
                    "\n"
            )
                    .append(
                            item.getProgressText()
                    );
        }

        subtitle.setText(
                subtitleText.toString()
        );

        subtitle.setTextColor(
                Color.parseColor(
                        "#AFAFAF"
                )
        );

        subtitle.setTextSize(
                isTvLayout()
                        ? 14f
                        : 12.5f
        );

        LinearLayout.LayoutParams subtitleParams =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );

        subtitleParams.topMargin =
                downloadDp(6);

        subtitleParams.bottomMargin =
                downloadDp(14);

        panel.addView(
                subtitle,
                subtitleParams
        );

        String localError =
                item.getLocalLastError();

        if (
                localError != null
                        && !localError.trim().isEmpty()
                        && (
                        item.isRetrying()
                                || item.isFailed()
                )
        ) {
            TextView errorView =
                    new TextView(
                            requireContext()
                    );

            errorView.setText(
                    localError.trim()
            );

            errorView.setTextColor(
                    Color.parseColor(
                            "#E7B4B4"
                    )
            );

            errorView.setTextSize(
                    isTvLayout()
                            ? 13f
                            : 11.5f
            );

            errorView.setMaxLines(
                    3
            );

            errorView.setEllipsize(
                    TextUtils.TruncateAt.END
            );

            errorView.setPadding(
                    downloadDp(12),
                    downloadDp(10),
                    downloadDp(12),
                    downloadDp(10)
            );

            GradientDrawable errorBackground =
                    new GradientDrawable();

            errorBackground.setColor(
                    Color.parseColor(
                            "#261F0B0B"
                    )
            );

            errorBackground.setCornerRadius(
                    downloadDp(12)
            );

            errorView.setBackground(
                    errorBackground
            );

            LinearLayout.LayoutParams errorParams =
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                    );

            errorParams.bottomMargin =
                    downloadDp(12);

            panel.addView(
                    errorView,
                    errorParams
            );
        }

        if (item.isReadyOffline()) {
            addDownloadDialogAction(
                    panel,
                    dialog,
                    "Watch offline",
                    false,
                    new Runnable() {
                        @Override
                        public void run() {
                            onDownloadItemSelected(
                                    item
                            );
                        }
                    }
            );

            addDownloadDialogAction(
                    panel,
                    dialog,
                    "Share with Streamix",
                    false,
                    new Runnable() {
                        @Override
                        public void run() {
                            openStreamixShare(
                                    item
                            );
                        }
                    }
            );

            if (!isTvLayout()) {
                addDownloadDialogAction(
                        panel,
                        dialog,
                        "Watch on TV",
                        false,
                        new Runnable() {
                            @Override
                            public void run() {
                                watchDownloadedOnTv(
                                        item
                                );
                            }
                        }
                );
            }

            addDownloadDialogAction(
                    panel,
                    dialog,
                    "Delete from this device",
                    true,
                    new Runnable() {
                        @Override
                        public void run() {
                            confirmCancelDownload(
                                    item,
                                    true
                            );
                        }
                    }
            );

        } else if (item.isPaused()) {
            addDownloadDialogAction(
                    panel,
                    dialog,
                    "Resume download",
                    false,
                    new Runnable() {
                        @Override
                        public void run() {
                            resumeDownload(
                                    item
                            );
                        }
                    }
            );

            addDownloadDialogAction(
                    panel,
                    dialog,
                    "Cancel download",
                    true,
                    new Runnable() {
                        @Override
                        public void run() {
                            confirmCancelDownload(
                                    item,
                                    false
                            );
                        }
                    }
            );

        } else if (item.isRetrying()) {
            addDownloadDialogAction(
                    panel,
                    dialog,
                    "Retry now",
                    false,
                    new Runnable() {
                        @Override
                        public void run() {
                            resumeDownload(
                                    item
                            );
                        }
                    }
            );

            addDownloadDialogAction(
                    panel,
                    dialog,
                    "Pause retries",
                    false,
                    new Runnable() {
                        @Override
                        public void run() {
                            pauseDownload(
                                    item
                            );
                        }
                    }
            );

            addDownloadDialogAction(
                    panel,
                    dialog,
                    "Cancel download",
                    true,
                    new Runnable() {
                        @Override
                        public void run() {
                            confirmCancelDownload(
                                    item,
                                    false
                            );
                        }
                    }
            );

        } else if (item.isActiveTransfer()) {
            addDownloadDialogAction(
                    panel,
                    dialog,
                    "Pause download",
                    false,
                    new Runnable() {
                        @Override
                        public void run() {
                            pauseDownload(
                                    item
                            );
                        }
                    }
            );

            addDownloadDialogAction(
                    panel,
                    dialog,
                    "Cancel download",
                    true,
                    new Runnable() {
                        @Override
                        public void run() {
                            confirmCancelDownload(
                                    item,
                                    false
                            );
                        }
                    }
            );

        } else if (item.isFailed()) {
            addDownloadDialogAction(
                    panel,
                    dialog,
                    "Download again",
                    false,
                    new Runnable() {
                        @Override
                        public void run() {
                            openDownloadSetup(
                                    item
                            );
                        }
                    }
            );

            addDownloadDialogAction(
                    panel,
                    dialog,
                    "Remove failed download",
                    true,
                    new Runnable() {
                        @Override
                        public void run() {
                            confirmCancelDownload(
                                    item,
                                    false
                            );
                        }
                    }
            );

        } else if (item.isDeleted()) {
            addDownloadDialogAction(
                    panel,
                    dialog,
                    "Download again",
                    false,
                    new Runnable() {
                        @Override
                        public void run() {
                            openDownloadSetup(
                                    item
                            );
                        }
                    }
            );
        }

        addDownloadDialogAction(
                panel,
                dialog,
                "Open title details",
                false,
                new Runnable() {
                    @Override
                    public void run() {
                        openDownloadTitleDetails(
                                item
                        );
                    }
                }
        );

        addDownloadDialogAction(
                panel,
                dialog,
                "Close",
                false,
                new Runnable() {
                    @Override
                    public void run() {
                        // Dialog already dismissed by the action row.
                    }
                }
        );

        dialog.setContentView(
                panel
        );

        Window window =
                dialog.getWindow();

        if (window != null) {
            window.setBackgroundDrawable(
                    new ColorDrawable(
                            Color.TRANSPARENT
                    )
            );

            WindowManager.LayoutParams params =
                    window.getAttributes();

            params.dimAmount =
                    0.58f;

            window.setAttributes(
                    params
            );

            window.addFlags(
                    WindowManager.LayoutParams.FLAG_DIM_BEHIND
            );
        }

        dialog.setCancelable(
                true
        );

        dialog.show();

        window =
                dialog.getWindow();

        if (window != null) {
            int screenWidth =
                    getResources()
                            .getDisplayMetrics()
                            .widthPixels;

            int maxWidth =
                    downloadDp(
                            isTvLayout()
                                    ? 560
                                    : 430
                    );

            int dialogWidth =
                    Math.min(
                            maxWidth,
                            screenWidth
                                    - downloadDp(30)
                    );

            window.setLayout(
                    dialogWidth,
                    WindowManager.LayoutParams.WRAP_CONTENT
            );

            window.setGravity(
                    Gravity.CENTER
            );
        }

        downloadActionDialog =
                dialog;
    }

    private void addDownloadDialogAction(
            LinearLayout parent,
            final Dialog dialog,
            String label,
            final boolean destructive,
            final Runnable action
    ) {
        TextView row =
                new TextView(
                        requireContext()
                );

        row.setText(
                label
        );

        row.setTextSize(
                isTvLayout()
                        ? 16f
                        : 14f
        );

        row.setTextColor(
                destructive
                        ? Color.parseColor(
                        "#FF8A80"
                )
                        : Color.parseColor(
                        "#F3F3F3"
                )
        );

        row.setGravity(
                Gravity.CENTER_VERTICAL
        );

        row.setPadding(
                downloadDp(15),
                0,
                downloadDp(15),
                0
        );

        row.setClickable(
                true
        );

        row.setFocusable(
                true
        );

        row.setFocusableInTouchMode(
                false
        );

        row.setBackground(
                createDownloadDialogActionBackground(
                        destructive,
                        false
                )
        );

        LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        downloadDp(
                                isTvLayout()
                                        ? 58
                                        : 52
                        )
                );

        params.bottomMargin =
                downloadDp(7);

        parent.addView(
                row,
                params
        );

        row.setOnFocusChangeListener(
                new View.OnFocusChangeListener() {
                    @Override
                    public void onFocusChange(
                            View view,
                            boolean hasFocus
                    ) {
                        view.setBackground(
                                createDownloadDialogActionBackground(
                                        destructive,
                                        hasFocus
                                )
                        );
                    }
                }
        );

        row.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(
                            View view
                    ) {
                        if (
                                dialog != null
                                        && dialog.isShowing()
                        ) {
                            dialog.dismiss();
                        }

                        if (action != null) {
                            action.run();
                        }
                    }
                }
        );
    }

    private Drawable createDownloadDialogActionBackground(
            boolean destructive,
            boolean focused
    ) {
        GradientDrawable drawable =
                new GradientDrawable();

        drawable.setCornerRadius(
                downloadDp(13)
        );

        if (focused) {
            drawable.setColor(
                    Color.parseColor(
                            destructive
                                    ? "#382020"
                                    : "#292929"
                    )
            );

            drawable.setStroke(
                    downloadDp(1),
                    Color.parseColor(
                            destructive
                                    ? "#FF8A80"
                                    : "#D5EA32"
                    )
            );

        } else {
            drawable.setColor(
                    Color.parseColor(
                            destructive
                                    ? "#201414"
                                    : "#232323"
                    )
            );
        }

        return drawable;
    }


    /**
     * Resolve the authoritative local transfer record for a Downloads card.
     *
     * A card can keep an old backend UUID after Share/claim migration. Device
     * controls must therefore use movie/episode identity as the stable fallback
     * instead of assuming item.id is permanent.
     */
    private StreamixDownloadSpec resolveDownloadControlSpec(
            OfflineDownloadItem item
    ) {
        if (item == null || !isAdded()) {
            return null;
        }

        // Fast path: the card UUID is still current.
        if (item.id != null && !item.id.trim().isEmpty()) {
            StreamixDownloadSpec exact = StreamixDownloadStore.get(
                    requireContext(),
                    item.id
            );

            if (exact != null) {
                return exact;
            }
        }

        // Completed files should prefer the record that actually owns a readable
        // physical file, regardless of its current/claimed UUID.
        if (item.isReadyOffline()) {
            StreamixDownloadSpec usable = StreamixDownloadStore.findUsableForMedia(
                    requireContext(),
                    item.mediaType,
                    item.tmdbId,
                    item.seasonNumber,
                    item.episodeNumber
            );

            if (usable != null) {
                return usable;
            }
        }

        // Active/paused/prepared records may only have a .part file, so resolve
        // the newest transfer record by stable media identity.
        StreamixDownloadSpec latest = StreamixDownloadStore.findLatestForMedia(
                requireContext(),
                item.mediaType,
                item.tmdbId,
                item.seasonNumber,
                item.episodeNumber
        );

        if (latest != null) {
            return latest;
        }

        // Last compatibility path for old completed downloads that predate the
        // current transfer-store format. This may be a synthetic spec, but it
        // still contains the physical localPath needed for device-local delete.
        if (item.isReadyOffline()) {
            StreamixDownloadSpec fallback = buildOfflineSpec(item);
            if (fallback != null
                    && StreamixDownloadStore.hasUsableLocalFile(fallback)) {
                return fallback;
            }
        }

        return null;
    }

    private void pauseDownload(
            OfflineDownloadItem item
    ) {
        StreamixDownloadSpec spec = resolveDownloadControlSpec(item);

        if (spec == null) {
            Toast.makeText(
                    requireContext(),
                    "Unable to locate this download on the device.",
                    Toast.LENGTH_SHORT
            ).show();
            return;
        }

        boolean paused =
                StreamixDownloadScheduler.pause(
                        requireContext(),
                        spec
                );

        if (paused) {
            Toast.makeText(
                    requireContext(),
                    "Download paused",
                    Toast.LENGTH_SHORT
            ).show();

            refreshLocalDownloadState();
            renderCountSummary();

        } else {
            Toast.makeText(
                    requireContext(),
                    "Unable to pause this download.",
                    Toast.LENGTH_SHORT
            ).show();
        }
    }

    private void resumeDownload(
            OfflineDownloadItem item
    ) {
        StreamixDownloadSpec spec = resolveDownloadControlSpec(item);

        if (spec == null) {
            Toast.makeText(
                    requireContext(),
                    "Unable to locate this download on the device.",
                    Toast.LENGTH_LONG
            ).show();
            return;
        }

        boolean resumed =
                StreamixDownloadScheduler.resume(
                        requireContext(),
                        spec
                );

        if (resumed) {
            Toast.makeText(
                    requireContext(),
                    "Download resumed",
                    Toast.LENGTH_SHORT
            ).show();

            refreshLocalDownloadState();
            renderCountSummary();

        } else {
            Toast.makeText(
                    requireContext(),
                    "This download cannot be resumed. Start it again from the title.",
                    Toast.LENGTH_LONG
            ).show();
        }
    }

    private void confirmCancelDownload(
            final OfflineDownloadItem item,
            boolean completedCopy
    ) {
        if (item == null) {
            return;
        }

        String title =
                completedCopy
                        ? "Delete offline copy?"
                        : "Cancel download?";

        String message =
                completedCopy
                        ? "The downloaded video will be removed from this device. Your account entitlement is not removed."
                        : "The current transfer and partial file will be removed from this device.";

        new AlertDialog.Builder(
                requireContext()
        )
                .setTitle(
                        title
                )
                .setMessage(
                        message
                )
                .setNegativeButton(
                        "Keep",
                        null
                )
                .setPositiveButton(
                        completedCopy
                                ? "Delete"
                                : "Cancel download",
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(
                                    DialogInterface dialogInterface,
                                    int which
                            ) {
                                cancelDownload(
                                        item
                                );
                            }
                        }
                )
                .show();
    }

    private void cancelDownload(
            OfflineDownloadItem item
    ) {
        if (item == null) {
            return;
        }

        final StreamixDownloadSpec spec = resolveDownloadControlSpec(item);

        if (spec == null) {
            Toast.makeText(
                    requireContext(),
                    "Unable to locate this download on the device.",
                    Toast.LENGTH_SHORT
            ).show();
            return;
        }

        boolean removed =
                StreamixDownloadScheduler.cancelDownload(
                        requireContext(),
                        spec
                );

        if (removed) {
            Toast.makeText(
                    requireContext(),
                    "Download removed from this device",
                    Toast.LENGTH_SHORT
            ).show();

            /*
             * Keep the title visible and update it immediately to REMOVED /
             * Download again. This is better UX than making the card disappear,
             * and it matches the adapter's existing deleted-state design.
             */
            OfflineDownloadItem removedItem =
                    OfflineDownloadItem.fromLocalSpec(spec);

            String key = canonicalDownloadKey(item);

            for (int i = 0; i < downloadItems.size(); i++) {
                OfflineDownloadItem candidate = downloadItems.get(i);

                if (candidate != null
                        && key.equals(canonicalDownloadKey(candidate))) {
                    if (removedItem != null) {
                        downloadItems.set(i, removedItem);
                    }

                    if (downloadAdapter != null) {
                        downloadAdapter.notifyItemChanged(i);
                    }

                    break;
                }
            }

            renderCountSummary();
            renderStorageSummary();
            showContentState();

            /*
             * Refresh the backend record afterward, but parseDownloadItems() now
             * overlays the newest local tombstone by media identity. Therefore a
             * delayed/stale backend COMPLETED response cannot resurrect READY
             * OFFLINE after the physical file was deleted.
             */
            if (binding != null
                    && binding.downloadLibraryRecyclerView != null) {
                binding.downloadLibraryRecyclerView.postDelayed(
                        new Runnable() {
                            @Override
                            public void run() {
                                if (binding != null && !requestRunning) {
                                    loadDownloads(true);
                                }
                            }
                        },
                        900L
                );
            }

        } else {
            Toast.makeText(
                    requireContext(),
                    "Unable to remove this download.",
                    Toast.LENGTH_SHORT
            ).show();
        }
    }

    private void openDownloadSetup(
            OfflineDownloadItem item
    ) {
        if (item == null) {
            return;
        }

        if (!StreamixSession.isLoggedIn(requireContext())) {
            startActivity(
                    new Intent(
                            requireContext(),
                            LoginActivity.class
                    )
            );

            return;
        }

        Intent intent =
                new Intent(
                        requireContext(),
                        DownloadActivity.class
                );

        if (item.isEpisode()) {
            intent.putExtra(
                    "download_kind",
                    "episode"
            );

            intent.putExtra(
                    "media_type",
                    "tv"
            );

            intent.putExtra(
                    "tmdb_id",
                    item.tmdbId
            );

            intent.putExtra(
                    "title",
                    item.getPrimaryTitle()
            );

            intent.putExtra(
                    "show_title",
                    item.getPrimaryTitle()
            );

            intent.putExtra(
                    "season_number",
                    item.seasonNumber
            );

            intent.putExtra(
                    "episode_number",
                    item.episodeNumber
            );

            intent.putExtra(
                    "episode_tmdb_id",
                    item.episodeTmdbId
            );

            intent.putExtra(
                    "episode_title",
                    item.episodeTitle != null
                            ? item.episodeTitle
                            : ""
            );

            intent.putExtra(
                    "still_url",
                    item.stillUrl != null
                            ? item.stillUrl
                            : ""
            );

            intent.putExtra(
                    "episode_still_url",
                    item.stillUrl != null
                            ? item.stillUrl
                            : ""
            );

        } else {
            intent.putExtra(
                    "download_kind",
                    "movie"
            );

            intent.putExtra(
                    "media_type",
                    "movie"
            );

            intent.putExtra(
                    "tmdb_id",
                    item.tmdbId
            );

            intent.putExtra(
                    "title",
                    item.getPrimaryTitle()
            );
        }

        intent.putExtra(
                "poster_url",
                item.posterUrl != null
                        ? item.posterUrl
                        : ""
        );

        intent.putExtra(
                "backdrop_url",
                item.backdropUrl != null
                        ? item.backdropUrl
                        : ""
        );

        startActivity(
                intent
        );
    }

    private void openDownloadTitleDetails(
            OfflineDownloadItem item
    ) {
        if (
                item == null
                        || item.tmdbId <= 0
        ) {
            return;
        }

        Intent intent =
                new Intent(
                        requireContext(),
                        DetailsActivity.class
                );

        intent.putExtra(
                "media_id",
                item.tmdbId
        );

        intent.putExtra(
                "media_type",
                item.mediaType != null
                        ? item.mediaType
                        : "movie"
        );

        intent.putExtra(
                "title",
                item.getPrimaryTitle()
        );

        intent.putExtra(
                "poster_url",
                item.posterUrl != null
                        ? item.posterUrl
                        : ""
        );

        intent.putExtra(
                "backdrop_url",
                item.backdropUrl != null
                        ? item.backdropUrl
                        : ""
        );

        startActivity(
                intent
        );
    }

    private int downloadDp(
            int value
    ) {
        return Math.round(
                value
                        * getResources()
                        .getDisplayMetrics()
                        .density
        );
    }

    private void showLoadingState() {
        if (binding == null) {
            return;
        }

        binding.downloadLibraryRecyclerView
                .setVisibility(
                        View.INVISIBLE
                );

        binding.downloadLibraryEmptyState
                .setVisibility(
                        View.GONE
                );

        binding.downloadLibraryLoggedOutState
                .setVisibility(
                        View.GONE
                );

        binding.downloadLibraryErrorState
                .setVisibility(
                        View.GONE
                );

        binding.downloadLibrarySkeleton
                .setVisibility(
                        View.VISIBLE
                );

        binding.downloadLibrarySkeleton
                .setAlpha(
                        1f
                );
    }

    private void hideLoadingState() {
        if (binding == null) {
            return;
        }

        binding.downloadLibrarySkeleton
                .animate()
                .cancel();

        binding.downloadLibrarySkeleton
                .setVisibility(
                        View.GONE
                );

        binding.downloadLibrarySkeleton
                .setAlpha(
                        1f
                );
    }

    private void showContentState() {
        if (binding == null) {
            return;
        }

        binding.downloadLibraryEmptyState
                .setVisibility(
                        View.GONE
                );

        binding.downloadLibraryLoggedOutState
                .setVisibility(
                        View.GONE
                );

        binding.downloadLibraryErrorState
                .setVisibility(
                        View.GONE
                );

        binding.downloadLibraryRecyclerView
                .setVisibility(
                        View.VISIBLE
                );

        binding.downloadLibraryRecyclerView
                .setAlpha(
                        1f
                );
    }

    private void showEmptyState() {
        if (binding == null) {
            return;
        }

        binding.downloadLibraryRecyclerView
                .setVisibility(
                        View.GONE
                );

        binding.downloadLibraryErrorState
                .setVisibility(
                        View.GONE
                );

        binding.downloadLibraryLoggedOutState
                .setVisibility(
                        View.GONE
                );

        binding.downloadLibraryEmptyState
                .setVisibility(
                        View.VISIBLE
                );

        binding.downloadLibraryEmptyTitle
                .setText(
                        "Nothing downloaded yet"
                );

        binding.downloadLibraryEmptyMessage
                .setText(
                        "Movies and individual episodes you download will appear here for this profile."
                );
    }

    private void showLoggedOutState() {
        if (binding == null) {
            return;
        }

        hideLoadingState();

        binding.downloadLibraryRecyclerView
                .setVisibility(
                        View.GONE
                );

        binding.downloadLibraryEmptyState
                .setVisibility(
                        View.GONE
                );

        binding.downloadLibraryErrorState
                .setVisibility(
                        View.GONE
                );

        binding.downloadLibraryLoggedOutState
                .setVisibility(
                        View.VISIBLE
                );

        binding.downloadLibraryCountValue
                .setText(
                        "Sign in required"
                );
    }

    private void showErrorState(
            String title,
            String message
    ) {
        if (binding == null) {
            return;
        }

        hideLoadingState();

        binding.downloadLibraryRecyclerView
                .setVisibility(
                        View.GONE
                );

        binding.downloadLibraryEmptyState
                .setVisibility(
                        View.GONE
                );

        binding.downloadLibraryLoggedOutState
                .setVisibility(
                        View.GONE
                );

        binding.downloadLibraryErrorState
                .setVisibility(
                        View.VISIBLE
                );

        if (binding.downloadLibraryRetryButton != null) {
            binding.downloadLibraryRetryButton.setText("Try again");
            binding.downloadLibraryRetryButton.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) { loadDownloads(true); }
            });
        }

        binding.downloadLibraryErrorTitle
                .setText(
                        title != null
                                ? title
                                : "Unable to load downloads"
                );

        binding.downloadLibraryErrorMessage
                .setText(
                        message != null
                                ? message
                                : "Please try again."
                );
    }

    private long getAvailableStorageBytes() {
        try {
            File directory =
                    requireContext()
                            .getExternalFilesDir(
                                    Environment.DIRECTORY_MOVIES
                            );

            if (directory == null) {
                directory =
                        requireContext()
                                .getFilesDir();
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

        int unit = 0;

        while (
                value >= 1024d
                        && unit < units.length - 1
        ) {
            value /= 1024d;
            unit++;
        }

        if (unit == 0) {
            return ((long) value)
                    + " "
                    + units[unit];
        }

        return String.format(
                Locale.US,
                "%.1f %s",
                value,
                units[unit]
        );
    }

    private boolean isTvLayout() {
        int uiMode =
                getResources()
                        .getConfiguration()
                        .uiMode;

        int type =
                uiMode
                        & Configuration.UI_MODE_TYPE_MASK;

        return type
                == Configuration.UI_MODE_TYPE_TELEVISION;
    }

    @Override
    public void onResume() {
        super.onResume();

        startLocalProgressLoop();

        if (
                binding != null
                        && hasLoadedOnce
                        && StreamixSession.isLoggedIn(
                        requireContext()
                )
        ) {
            loadDownloads(
                    false
            );
        }
    }

    @Override
    public void onPause() {
        stopLocalProgressLoop();

        super.onPause();
    }

    @Override
    public void onDestroyView() {
        loadGeneration++;

        stopLocalProgressLoop();

        if (
                downloadActionDialog != null
                        && downloadActionDialog.isShowing()
        ) {
            downloadActionDialog.dismiss();
        }

        downloadActionDialog =
                null;

        if (downloadApi != null) {
            downloadApi.shutdown();
            downloadApi = null;
        }

        binding = null;

        super.onDestroyView();
    }
}
