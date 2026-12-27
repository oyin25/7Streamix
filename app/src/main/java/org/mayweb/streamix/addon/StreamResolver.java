package org.mayweb.streamix.addon;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import org.mayweb.streamix.PrivateApiConfig;
import org.mayweb.streamix.source.SourceRanker;
import org.mayweb.streamix.settings.StreamixSettings;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Resolves streams from all enabled Stremio add-ons.
 *
 * Important behavior:
 * - providers still run in parallel;
 * - progressive callers receive a newly ranked cumulative source list every
 *   time one provider finishes;
 * - legacy callers still receive only the final combined result.
 */
public final class StreamResolver {

    private static final int MAX_PARALLEL_PROVIDERS = 8;

    private StreamResolver() {
    }

    /**
     * Backward-compatible final-only callback.
     */
    public interface Callback {
        void onComplete(ResolveResult result);
    }

    /**
     * Progressive callback used by PlaybackPreloader.
     *
     * complete=false:
     *   at least one provider just finished and this is the best cumulative
     *   ranked snapshot available so far.
     *
     * complete=true:
     *   every eligible provider has finished.
     */
    public interface ProgressiveCallback {
        void onUpdate(
                ResolveResult result,
                boolean complete
        );
    }

    public static final class ResolveResult {

        private final List<StreamSource> sources;
        private final List<String> errors;
        private final int installedProviders;
        private final int queriedProviders;
        private final int failedProviders;

        private ResolveResult(
                List<StreamSource> sources,
                List<String> errors,
                int installedProviders,
                int queriedProviders,
                int failedProviders) {

            this.sources =
                    Collections.unmodifiableList(
                            new ArrayList<StreamSource>(sources)
                    );

            this.errors =
                    Collections.unmodifiableList(
                            new ArrayList<String>(errors)
                    );

            this.installedProviders = installedProviders;
            this.queriedProviders = queriedProviders;
            this.failedProviders = failedProviders;
        }

        public List<StreamSource> getSources() {
            return sources;
        }

        public StreamSource getBestSource() {
            if (sources.isEmpty()) {
                return null;
            }

            return sources.get(0);
        }

        public List<String> getErrors() {
            return errors;
        }

        public int getInstalledProviders() {
            return installedProviders;
        }

        /**
         * For progressive snapshots this means "providers completed so far".
         * For the final snapshot it equals the total eligible provider count.
         */
        public int getQueriedProviders() {
            return queriedProviders;
        }

        public int getFailedProviders() {
            return failedProviders;
        }

        public boolean hasSources() {
            return !sources.isEmpty();
        }

        public boolean hasInstalledProviders() {
            return installedProviders > 0;
        }

        public boolean allProvidersFailed() {
            return queriedProviders > 0
                    && failedProviders >= queriedProviders;
        }

        public boolean hasPartialFailure() {
            return failedProviders > 0
                    && failedProviders < queriedProviders;
        }
    }

    public static final class ResolveRequest {

        private volatile boolean cancelled = false;
        private ExecutorService executor;

        private ResolveRequest() {
        }

        public void cancel() {
            cancelled = true;

            ExecutorService current = executor;

            if (current != null) {
                try {
                    current.shutdownNow();
                } catch (Exception ignored) {
                }
            }
        }

        public boolean isCancelled() {
            return cancelled;
        }
    }

    /**
     * Existing final-only API retained for every caller that does not need
     * progressive delivery.
     */
    public static ResolveRequest resolve(
            Context context,
            String mediaType,
            String videoId,
            final Callback callback) {

        if (callback == null) {
            return new ResolveRequest();
        }

        return resolveProgressive(
                context,
                mediaType,
                videoId,
                new ProgressiveCallback() {
                    @Override
                    public void onUpdate(
                            ResolveResult result,
                            boolean complete) {

                        if (complete) {
                            callback.onComplete(result);
                        }
                    }
                }
        );
    }

    /**
     * Progressive source discovery.
     *
     * Torrentio can therefore become visible/preparable immediately while
     * Comet, MediaFusion, Magnetio, etc. continue resolving in parallel.
     */
    public static ResolveRequest resolveProgressive(
            Context context,
            String mediaType,
            String videoId,
            ProgressiveCallback callback) {

        final ResolveRequest request =
                new ResolveRequest();

        final Context appContext =
                context != null
                        ? context.getApplicationContext()
                        : null;

        final Handler mainHandler =
                new Handler(Looper.getMainLooper());

        if (appContext == null || callback == null) {
            return request;
        }

        final String normalizedType =
                StremioAddonClient.normalizeMediaType(
                        mediaType
                );

        final String normalizedVideoId =
                videoId != null
                        ? videoId.trim()
                        : "";

        JSONArray allAddons =
                AddonStore.getAll(appContext);

        final int installedProviders =
                allAddons.length();

        if (normalizedVideoId.isEmpty()) {

            List<String> errors =
                    new ArrayList<String>();

            errors.add(
                    "Missing IMDb/video ID."
            );

            postProgress(
                    mainHandler,
                    request,
                    callback,
                    new ResolveResult(
                            new ArrayList<StreamSource>(),
                            errors,
                            installedProviders,
                            0,
                            0
                    ),
                    true
            );

            return request;
        }

        final List<ProviderEntry> providers =
                new ArrayList<ProviderEntry>();

        for (int i = 0; i < allAddons.length(); i++) {

            JSONObject item =
                    allAddons.optJSONObject(i);

            if (item == null) {
                continue;
            }

            if (!item.optBoolean("enabled", true)) {
                continue;
            }

            String manifestUrl =
                    item.optString(
                            "manifestUrl",
                            ""
                    ).trim();

            JSONObject manifest =
                    item.optJSONObject("manifest");

            if (manifestUrl.isEmpty() || manifest == null) {
                continue;
            }

            StremioAddonClient client =
                    new StremioAddonClient(
                            manifestUrl,
                            manifest
                    );

            if (
                    !client.supportsStreams()
                            ||
                    !client.supportsType(normalizedType)
            ) {
                continue;
            }

            providers.add(
                    new ProviderEntry(
                            manifestUrl,
                            manifest
                    )
            );
        }

        /*
         * Streamix private content server. Queried first and in parallel with the
         * Stremio add-ons. It only answers for IMDb ids, so everything else skips it.
         */
        if (
                PrivateApiConfig.isConfigured()
                        &&
                PrivateContentClient.accepts(normalizedVideoId)
        ) {
            providers.add(
                    0,
                    ProviderEntry.privateProvider()
            );
        }

        if (providers.isEmpty()) {

            postProgress(
                    mainHandler,
                    request,
                    callback,
                    new ResolveResult(
                            new ArrayList<StreamSource>(),
                            new ArrayList<String>(),
                            installedProviders,
                            0,
                            0
                    ),
                    true
            );

            return request;
        }

        int configuredWorkers =
                StreamixSettings.getParallelAddonRequests(
                        appContext
                );

        int workers =
                Math.min(
                        Math.min(
                                MAX_PARALLEL_PROVIDERS,
                                Math.max(
                                        1,
                                        configuredWorkers
                                )
                        ),
                        providers.size()
                );

        final ExecutorService executor =
                Executors.newFixedThreadPool(
                        Math.max(
                                1,
                                workers
                        )
                );

        request.executor =
                executor;

        final List<StreamSource> collected =
                Collections.synchronizedList(
                        new ArrayList<StreamSource>()
                );

        final List<String> errors =
                Collections.synchronizedList(
                        new ArrayList<String>()
                );

        final AtomicInteger remaining =
                new AtomicInteger(
                        providers.size()
                );

        final AtomicInteger failed =
                new AtomicInteger(0);

        /*
         * The private server counts as an "installed provider" only when it actually
         * returned something. That keeps the "install an add-on" onboarding state
         * for users who have no add-ons and no private content for this title.
         */
        final AtomicBoolean privateHadSources =
                new AtomicBoolean(false);

        /*
         * Several provider worker threads may finish at nearly the same time.
         * Serializing snapshot creation/posting guarantees the UI sees
         * monotonically newer cumulative snapshots.
         */
        final Object publishLock =
                new Object();

        for (final ProviderEntry provider : providers) {

            executor.execute(
                    new Runnable() {

                        @Override
                        public void run() {

                            try {

                                if (request.isCancelled()) {
                                    return;
                                }

                                List<StreamSource> found;

                                if (provider.isPrivate) {

                                    found =
                                            PrivateContentClient.fetchStreams(
                                                    appContext,
                                                    normalizedType,
                                                    normalizedVideoId
                                            );

                                } else {

                                    StremioAddonClient client =
                                            new StremioAddonClient(
                                                    provider.manifestUrl,
                                                    provider.manifest
                                            );

                                    found =
                                            client.fetchStreams(
                                                    normalizedType,
                                                    normalizedVideoId
                                            );
                                }

                                if (
                                        found != null
                                                &&
                                        !found.isEmpty()
                                ) {
                                    collected.addAll(
                                            found
                                    );

                                    if (provider.isPrivate) {
                                        privateHadSources.set(true);
                                    }
                                }

                            } catch (Exception error) {

                                failed.incrementAndGet();

                                String providerName =
                                        provider.manifest
                                                .optString(
                                                        "name",
                                                        "Provider"
                                                );

                                String message =
                                        error.getMessage();

                                if (
                                        message == null
                                                ||
                                        message.trim().isEmpty()
                                ) {
                                    message =
                                            "Request failed.";
                                }

                                errors.add(
                                        providerName
                                                +
                                        ": "
                                                +
                                        message.trim()
                                );

                            } finally {

                                synchronized (publishLock) {

                                    /*
                                     * Decrement while holding the publish lock.
                                     * This guarantees the final snapshot is
                                     * posted after every earlier partial
                                     * snapshot, even when provider threads
                                     * finish at almost the same instant.
                                     */
                                    int left =
                                            remaining.decrementAndGet();

                                    final boolean complete =
                                            left <= 0;

                                    if (complete) {
                                        try {
                                            executor.shutdown();
                                        } catch (Exception ignored) {
                                        }
                                    }

                                    if (request.isCancelled()) {
                                        return;
                                    }

                                    List<StreamSource> unique =
                                            deduplicate(
                                                    collected
                                            );

                                    List<StreamSource> ranked =
                                            SourceRanker.rank(
                                                    appContext,
                                                    unique
                                            );

                                    int completedProviders =
                                            Math.max(
                                                    0,
                                                    providers.size()
                                                            -
                                                    Math.max(
                                                            0,
                                                            left
                                                    )
                                            );

                                    ResolveResult result =
                                            new ResolveResult(
                                                    ranked,
                                                    snapshotStrings(
                                                            errors
                                                    ),
                                                    installedProviders
                                                            +
                                                    (
                                                            privateHadSources.get()
                                                                    ? 1
                                                                    : 0
                                                    ),
                                                    completedProviders,
                                                    failed.get()
                                            );

                                    postProgress(
                                            mainHandler,
                                            request,
                                            callback,
                                            result,
                                            complete
                                    );
                                }
                            }
                        }
                    }
            );
        }

        return request;
    }

    private static List<String> snapshotStrings(
            List<String> input) {

        if (input == null) {
            return new ArrayList<String>();
        }

        synchronized (input) {
            return new ArrayList<String>(
                    input
            );
        }
    }

    private static List<StreamSource> deduplicate(
            List<StreamSource> input) {

        Map<String, StreamSource> unique =
                new LinkedHashMap<String, StreamSource>();

        if (input == null) {
            return new ArrayList<StreamSource>();
        }

        synchronized (input) {

            for (StreamSource source : input) {

                if (
                        source == null
                                ||
                        !source.isPlayable()
                ) {
                    continue;
                }

                String key =
                        source.getStableKey();

                if (
                        key == null
                                ||
                        key.trim().isEmpty()
                ) {
                    continue;
                }

                StreamSource existing =
                        unique.get(
                                key
                        );

                if (
                        existing == null
                                ||
                        metadataValue(source)
                                >
                        metadataValue(existing)
                ) {
                    unique.put(
                            key,
                            source
                    );
                }
            }
        }

        return new ArrayList<StreamSource>(
                unique.values()
        );
    }

    private static int metadataValue(
            StreamSource source) {

        if (source == null) {
            return 0;
        }

        int value = 0;

        if (!source.getResolution().isEmpty()) {
            value += 3;
        }

        if (!source.getCodec().isEmpty()) {
            value += 2;
        }

        if (!source.getAudio().isEmpty()) {
            value += 2;
        }

        if (!source.getReleaseType().isEmpty()) {
            value += 2;
        }

        if (source.getPeers() > 0) {
            value += 2;
        }

        if (source.getSizeBytes() > 0L) {
            value += 2;
        }

        if (!source.getFilename().isEmpty()) {
            value += 3;
        }

        return value;
    }

    private static void postProgress(
            Handler handler,
            final ResolveRequest request,
            final ProgressiveCallback callback,
            final ResolveResult result,
            final boolean complete) {

        handler.post(
                new Runnable() {

                    @Override
                    public void run() {

                        if (request.isCancelled()) {
                            return;
                        }

                        callback.onUpdate(
                                result,
                                complete
                        );
                    }
                }
        );
    }

    private static final class ProviderEntry {

        final String manifestUrl;
        final JSONObject manifest;
        final boolean isPrivate;

        static ProviderEntry privateProvider() {

            JSONObject manifest =
                    new JSONObject();

            try {
                manifest.put(
                        "name",
                        PrivateContentClient.ADDON_NAME
                );
            } catch (Exception ignored) {
            }

            return new ProviderEntry(
                    "",
                    manifest,
                    true
            );
        }

        ProviderEntry(
                String manifestUrl,
                JSONObject manifest) {

            this(
                    manifestUrl,
                    manifest,
                    false
            );
        }

        ProviderEntry(
                String manifestUrl,
                JSONObject manifest,
                boolean isPrivate) {

            this.isPrivate =
                    isPrivate;

            this.manifestUrl =
                    manifestUrl;

            JSONObject snapshot;

            try {
                snapshot =
                        new JSONObject(
                                manifest.toString()
                        );
            } catch (Exception ignored) {
                snapshot =
                        manifest;
            }

            this.manifest =
                    snapshot;
        }
    }
}
