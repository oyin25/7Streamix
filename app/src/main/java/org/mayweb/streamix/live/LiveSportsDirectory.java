package org.mayweb.streamix.live;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;

/**
 * Streamix built-in Live Sports directory.
 *
 * Display policy:
 *   - Upcoming fixtures are visible before kickoff even if StremVerse has not
 *     published a playable stream yet.
 *   - LIVE state comes from score metadata; playback availability is resolved
 *     separately from StremVerse and must never block Match Center rendering.
 *   - Finished fixtures are intentionally left to the Replays catalog/UI.
 *   - League filters are built from the schedule plus league-style rows in the
 *     StremVerse catalog, so the league rail does not disappear when nothing is
 *     live at this exact second.
 */
public final class LiveSportsDirectory {

    private static final int SCORE_LIMIT = 200;

    private LiveSportsDirectory() {
    }

    public interface Callback {
        void onSuccess(Directory directory);
        void onError(String message);
    }

    public static final class Directory {
        public final String sport;
        public final ArrayList<League> leagues;
        public final int totalEvents;
        public final int totalLiveEvents;
        public final int totalUpcomingEvents;

        private Directory(
                String sport,
                ArrayList<League> leagues,
                int totalEvents,
                int totalLiveEvents,
                int totalUpcomingEvents) {
            this.sport = safe(sport);
            this.leagues = leagues != null
                    ? leagues
                    : new ArrayList<League>();
            this.totalEvents = Math.max(0, totalEvents);
            this.totalLiveEvents = Math.max(0, totalLiveEvents);
            this.totalUpcomingEvents = Math.max(0, totalUpcomingEvents);
        }
    }

    public static final class League {
        public final String name;
        public final ArrayList<Event> events;
        public final int popularityScore;

        private League(
                String name,
                ArrayList<Event> events,
                int popularityScore) {
            this.name = safe(name).isEmpty() ? "Other" : safe(name);
            this.events = events != null
                    ? events
                    : new ArrayList<Event>();
            this.popularityScore = Math.max(0, popularityScore);
        }
    }

    public static final class Event {
        public final MediaFusionLiveClient.LiveItem item;
        public final SportsScoreClient.Match match;
        public final ArrayList<MediaFusionLiveClient.LiveStream> streams;
        public final MediaFusionLiveClient.LiveStream preferredStream;
        public final String league;
        public final int popularityScore;

        /** True only when the score provider confirms LIVE. */
        public final boolean verifiedLive;

        /** True only when LIVE and StremVerse currently has a real stream. */
        public final boolean streamableNow;

        /** True for a scheduled/non-finished fixture that is not confirmed LIVE. */
        public final boolean upcoming;

        private Event(
                MediaFusionLiveClient.LiveItem item,
                SportsScoreClient.Match match,
                ArrayList<MediaFusionLiveClient.LiveStream> streams,
                MediaFusionLiveClient.LiveStream preferredStream,
                String league,
                int popularityScore,
                boolean verifiedLive,
                boolean streamableNow,
                boolean upcoming) {

            this.item = item;
            this.match = match;
            this.streams = streams != null
                    ? streams
                    : new ArrayList<MediaFusionLiveClient.LiveStream>();
            this.preferredStream = preferredStream;
            this.league = safe(league).isEmpty() ? "Other" : safe(league);
            this.popularityScore = Math.max(0, popularityScore);
            this.verifiedLive = verifiedLive;
            this.streamableNow = streamableNow;
            this.upcoming = upcoming;
        }

        public String title() {
            if (match != null) return match.matchTitle();
            if (item != null && !safe(item.name).isEmpty()) return item.name;
            return "Sports event";
        }

        public String scoreText() {
            if (match != null) return match.scoreText();
            return verifiedLive ? "LIVE" : "VS";
        }

        public String stateLabel() {
            if (match != null) return match.stateLabel();
            if (verifiedLive) return "LIVE";
            return "SCHEDULED";
        }
    }

    /** Sports advertised by the built-in StremVerse provider. */
    public static ArrayList<String> supportedSports() {
        return new ArrayList<String>(
                MediaFusionLiveClient.builtInStremVerseProvider().sports
        );
    }

    public static void loadSport(
            final String sport,
            final Callback callback) {

        final String cleanSport = safe(sport);
        final MediaFusionLiveClient.Provider provider =
                MediaFusionLiveClient.builtInStremVerseProvider();

        if (cleanSport.isEmpty()) {
            postError(callback, "Choose a sport.");
            return;
        }

        if (SportsScoreClient.supportsSport(cleanSport)) {
            loadVerifiedScheduleSport(provider, cleanSport, callback);
        } else {
            loadCatalogScheduleSport(provider, cleanSport, callback);
        }
    }

    /**
     * Football/Basketball/Cricket/Tennis path. SportScore provides fixtures,
     * competition names and state. Upcoming rows do NOT require a stream.
     */
    private static void loadVerifiedScheduleSport(
            final MediaFusionLiveClient.Provider provider,
            final String sport,
            final Callback callback) {

        final Holder<ArrayList<MediaFusionLiveClient.LiveItem>> addonHolder =
                new Holder<ArrayList<MediaFusionLiveClient.LiveItem>>();
        final Holder<ArrayList<SportsScoreClient.Match>> scoreHolder =
                new Holder<ArrayList<SportsScoreClient.Match>>();
        final Holder<String> errorHolder = new Holder<String>();
        final int[] done = {0};

        /*
         * Never leave the Live page visually empty while two independent
         * networks are still resolving. Publish the canonical league directory
         * immediately, then publish progressively richer snapshots as either
         * StremVerse or the score provider returns. The Activity intentionally
         * accepts repeated onSuccess callbacks for the same sport generation.
         */
        postSuccess(
                callback,
                buildDirectory(
                        sport,
                        new ArrayList<Event>(),
                        canonicalLeagueNames(sport)
                )
        );

        MediaFusionLiveClient.loadEvents(
                provider,
                sport,
                new MediaFusionLiveClient.ItemsCallback() {
                    @Override
                    public void onSuccess(ArrayList<MediaFusionLiveClient.LiveItem> items) {
                        addonHolder.value = items != null
                                ? items
                                : new ArrayList<MediaFusionLiveClient.LiveItem>();
                        done[0]++;
                        maybeBuildVerifiedSchedule(
                                provider,
                                sport,
                                addonHolder,
                                scoreHolder,
                                errorHolder,
                                done,
                                callback
                        );
                    }

                    @Override
                    public void onError(String message) {
                        errorHolder.value = message;
                        addonHolder.value = new ArrayList<MediaFusionLiveClient.LiveItem>();
                        done[0]++;
                        maybeBuildVerifiedSchedule(
                                provider,
                                sport,
                                addonHolder,
                                scoreHolder,
                                errorHolder,
                                done,
                                callback
                        );
                    }
                }
        );

        SportsScoreClient.loadMatches(
                sport,
                SCORE_LIMIT,
                new SportsScoreClient.Callback() {
                    @Override
                    public void onSuccess(ArrayList<SportsScoreClient.Match> matches) {
                        scoreHolder.value = matches != null
                                ? matches
                                : new ArrayList<SportsScoreClient.Match>();
                        done[0]++;
                        maybeBuildVerifiedSchedule(
                                provider,
                                sport,
                                addonHolder,
                                scoreHolder,
                                errorHolder,
                                done,
                                callback
                        );
                    }

                    @Override
                    public void onError(String message) {
                        if (safe(errorHolder.value).isEmpty()) {
                            errorHolder.value = message;
                        }
                        scoreHolder.value = new ArrayList<SportsScoreClient.Match>();
                        done[0]++;
                        maybeBuildVerifiedSchedule(
                                provider,
                                sport,
                                addonHolder,
                                scoreHolder,
                                errorHolder,
                                done,
                                callback
                        );
                    }
                }
        );
    }

    private static void maybeBuildVerifiedSchedule(
            MediaFusionLiveClient.Provider provider,
            String sport,
            Holder<ArrayList<MediaFusionLiveClient.LiveItem>> addonHolder,
            Holder<ArrayList<SportsScoreClient.Match>> scoreHolder,
            Holder<String> errorHolder,
            int[] done,
            Callback callback) {

        /*
         * Build progressively. One provider must never block the other:
         * - StremVerse can populate scheduled fixtures before score metadata.
         * - ESPN/SofaScore can populate live scores before StremVerse responds.
         * When the second source arrives this method publishes an enriched
         * replacement snapshot.
         */
        if (done[0] < 1) return;
        if (addonHolder.value == null && scoreHolder.value == null) return;

        ArrayList<MediaFusionLiveClient.LiveItem> addonItems =
                addonHolder.value != null
                        ? addonHolder.value
                        : new ArrayList<MediaFusionLiveClient.LiveItem>();

        ArrayList<SportsScoreClient.Match> matches =
                scoreHolder.value != null
                        ? scoreHolder.value
                        : new ArrayList<SportsScoreClient.Match>();

        final LinkedHashSet<String> knownLeagues = canonicalLeagueNames(sport);
        knownLeagues.addAll(collectLeagueNames(addonItems, matches, sport));

        final ArrayList<Event> accepted = new ArrayList<Event>();
        final ArrayList<Candidate> liveCandidates = new ArrayList<Candidate>();
        final HashSet<String> representedFixtureKeys = new HashSet<String>();

        /*
         * SportScore enriches fixtures with exact kickoff/status/competition
         * metadata when available, but it is no longer the inventory authority.
         * StremVerse remains the source of truth for which sports events exist.
         */
        for (SportsScoreClient.Match match : matches) {
            if (match == null || match.finished) continue;
            if (!matchBelongsToSport(match, sport)) continue;

            // Drop obviously stale rows whose normal match window has passed.
            if (!match.live && match.pastExpectedWindow()) continue;

            MatchResult matched = findBestFixtureItem(addonItems, match);
            String league = canonicalLeagueName(
                    SportsScoreClient.leagueName(match),
                    sport
            );
            int popularity = SportsScoreClient.popularityScore(match);
            representedFixtureKeys.add(fixtureKey(match.matchTitle()));

            if (match.live) {
                /*
                 * LIVE status belongs in Match Center even when StremVerse has
                 * not produced a usable stream yet.  Playback availability is a
                 * separate property.  This prevents a real 59' score from
                 * disappearing merely because the video source is late.
                 */
                accepted.add(new Event(
                        matched.score >= 70 ? matched.item : null,
                        match,
                        new ArrayList<MediaFusionLiveClient.LiveStream>(),
                        null,
                        league,
                        popularity,
                        true,
                        false,
                        false
                ));

                // Only the Available Streams/Watch action waits for a real URL.
                if (matched.item != null
                        && matched.score >= 70
                        && itemBelongsToSport(matched.item, sport)) {
                    liveCandidates.add(new Candidate(matched.item, match));
                }
                continue;
            }

            // Upcoming/starting fixtures are visible before playback exists.
            accepted.add(new Event(
                    matched.score >= 70 ? matched.item : null,
                    match,
                    new ArrayList<MediaFusionLiveClient.LiveStream>(),
                    null,
                    league,
                    popularity,
                    false,
                    false,
                    true
            ));
        }

        /*
         * Critical fallback: the SportScore list endpoint may return only a
         * limited slice of the day's fixtures. Never allow that to hide a match
         * that StremVerse itself exposes (for example a Premier League match).
         * Unmatched StremVerse fixtures become scheduled Match Center rows.
         */
        for (MediaFusionLiveClient.LiveItem item : addonItems) {
            if (item == null || item.id.isEmpty()) continue;
            if (!looksLikeFixture(item.name)) continue;
            if (!itemBelongsToSport(item, sport)) continue;

            String key = fixtureKey(item.name);
            if (!key.isEmpty() && representedFixtureKeys.contains(key)) {
                continue;
            }

            ScoreMatchResult scoreMatch = findBestScoreMatch(matches, item);
            if (scoreMatch.match != null && scoreMatch.score >= 70) {
                // Already represented above under SportScore's richer metadata.
                continue;
            }

            String league = inferLeague(item, sport);
            league = canonicalLeagueName(league, sport);
            knownLeagues.add(league);

            SportsScoreClient.Match synthetic =
                    SportsScoreClient.createCatalogFixture(
                            sport,
                            item.name,
                            league,
                            item.eventStartTimestamp
                    );

            int popularity =
                    leaguePopularityScore(league, sport)
                            + teamPopularityScore(item.name, sport);

            accepted.add(new Event(
                    item,
                    synthetic,
                    new ArrayList<MediaFusionLiveClient.LiveStream>(),
                    null,
                    league,
                    popularity,
                    false,
                    false,
                    true
            ));

            if (!key.isEmpty()) representedFixtureKeys.add(key);
        }

        Collections.sort(accepted, EVENT_COMPARATOR);
        Collections.sort(liveCandidates, new Comparator<Candidate>() {
            @Override
            public int compare(Candidate left, Candidate right) {
                int a = left != null && left.match != null
                        ? SportsScoreClient.popularityScore(left.match)
                        : 0;
                int b = right != null && right.match != null
                        ? SportsScoreClient.popularityScore(right.match)
                        : 0;
                if (a != b) return b < a ? -1 : 1;
                return 0;
            }
        });

        /*
         * Initial page rendering must never wait for N stream-endpoint probes.
         * LIVE state comes from the score provider; StremVerse playback is
         * resolved on demand when the viewer taps Watch Live. This keeps the
         * directory fast even when one or more stream endpoints are slow.
         */
        postSuccess(callback, buildDirectory(sport, accepted, knownLeagues));
    }

    /**
     * Other StremVerse sports. Without SportScore state we still expose the
     * catalog immediately as scheduled content. When a timestamp says an event
     * is inside its live window, the stream endpoint is probed before LIVE is
     * shown.
     */
    private static void loadCatalogScheduleSport(
            final MediaFusionLiveClient.Provider provider,
            final String sport,
            final Callback callback) {

        MediaFusionLiveClient.loadEvents(
                provider,
                sport,
                new MediaFusionLiveClient.ItemsCallback() {
                    @Override
                    public void onSuccess(ArrayList<MediaFusionLiveClient.LiveItem> items) {
                        final ArrayList<Event> accepted = new ArrayList<Event>();
                        final ArrayList<Candidate> liveCandidates = new ArrayList<Candidate>();
                        final LinkedHashSet<String> knownLeagues =
                                collectLeagueNames(
                                        items,
                                        new ArrayList<SportsScoreClient.Match>(),
                                        sport
                                );

                        if (items != null) {
                            for (MediaFusionLiveClient.LiveItem item : items) {
                                if (item == null || item.id.isEmpty()) continue;
                                if (!looksLikeFixture(item.name)) continue;

                                String league = inferLeague(item, sport);
                                int popularity = leaguePopularityScore(league, sport);

                                if (isInsideLiveWindow(item.eventStartTimestamp, sport)) {
                                    liveCandidates.add(new Candidate(item, null));
                                } else {
                                    accepted.add(new Event(
                                            item,
                                            null,
                                            new ArrayList<MediaFusionLiveClient.LiveStream>(),
                                            null,
                                            league,
                                            popularity,
                                            false,
                                            false,
                                            true
                                    ));
                                }
                            }
                        }

                        probeLiveCandidatesSequentially(
                                provider,
                                sport,
                                liveCandidates,
                                0,
                                accepted,
                                knownLeagues,
                                callback
                        );
                    }

                    @Override
                    public void onError(String message) {
                        postError(callback, message);
                    }
                }
        );
    }

    private static void probeLiveCandidatesSequentially(
            final MediaFusionLiveClient.Provider provider,
            final String sport,
            final ArrayList<Candidate> candidates,
            final int index,
            final ArrayList<Event> accepted,
            final LinkedHashSet<String> knownLeagues,
            final Callback callback) {

        if (candidates == null || index >= candidates.size()) {
            postSuccess(callback, buildDirectory(sport, accepted, knownLeagues));
            return;
        }

        final Candidate candidate = candidates.get(index);
        if (candidate == null || candidate.item == null) {
            probeLiveCandidatesSequentially(
                    provider,
                    sport,
                    candidates,
                    index + 1,
                    accepted,
                    knownLeagues,
                    callback
            );
            return;
        }

        MediaFusionLiveClient.loadStreams(
                provider,
                candidate.item.type,
                candidate.item.id,
                new MediaFusionLiveClient.StreamsCallback() {
                    @Override
                    public void onSuccess(ArrayList<MediaFusionLiveClient.LiveStream> streams) {
                        if (MediaFusionLiveClient.containsRealPlayableStream(streams)) {
                            MediaFusionLiveClient.LiveStream preferred =
                                    choosePreferredStream(streams);

                            String league = candidate.match != null
                                    ? SportsScoreClient.leagueName(candidate.match)
                                    : inferLeague(candidate.item, sport);

                            int popularity = candidate.match != null
                                    ? SportsScoreClient.popularityScore(candidate.match)
                                    : leaguePopularityScore(league, sport) + 10000;

                            removeEquivalentLivePlaceholder(
                                    accepted,
                                    candidate.match,
                                    candidate.item
                            );

                            accepted.add(new Event(
                                    candidate.item,
                                    candidate.match,
                                    streams,
                                    preferred,
                                    league,
                                    popularity,
                                    true,
                                    true,
                                    false
                            ));
                        }

                        probeLiveCandidatesSequentially(
                                provider,
                                sport,
                                candidates,
                                index + 1,
                                accepted,
                                knownLeagues,
                                callback
                        );
                    }

                    @Override
                    public void onError(String message) {
                        probeLiveCandidatesSequentially(
                                provider,
                                sport,
                                candidates,
                                index + 1,
                                accepted,
                                knownLeagues,
                                callback
                        );
                    }
                }
        );
    }

    /**
     * When a real stream is confirmed, replace the score-only LIVE placeholder
     * instead of duplicating the same fixture in the league bucket.
     */
    private static void removeEquivalentLivePlaceholder(
            ArrayList<Event> accepted,
            SportsScoreClient.Match match,
            MediaFusionLiveClient.LiveItem item) {

        if (accepted == null || accepted.isEmpty()) return;

        String matchKey = match != null
                ? fixtureKey(match.matchTitle())
                : "";
        String itemKey = item != null
                ? fixtureKey(item.name)
                : "";

        for (int i = accepted.size() - 1; i >= 0; i--) {
            Event existing = accepted.get(i);
            if (existing == null || !existing.verifiedLive) continue;

            String existingMatchKey = existing.match != null
                    ? fixtureKey(existing.match.matchTitle())
                    : "";
            String existingItemKey = existing.item != null
                    ? fixtureKey(existing.item.name)
                    : "";

            boolean same = !matchKey.isEmpty()
                    && (matchKey.equals(existingMatchKey)
                    || matchKey.equals(existingItemKey));

            if (!same && !itemKey.isEmpty()) {
                same = itemKey.equals(existingMatchKey)
                        || itemKey.equals(existingItemKey);
            }

            if (same) accepted.remove(i);
        }
    }

    private static Directory buildDirectory(
            String sport,
            ArrayList<Event> events,
            LinkedHashSet<String> knownLeagues) {

        if (events == null) events = new ArrayList<Event>();
        Collections.sort(events, EVENT_COMPARATOR);

        LinkedHashMap<String, ArrayList<Event>> buckets =
                new LinkedHashMap<String, ArrayList<Event>>();

        // Keep known leagues visible even if no match is live right now.
        if (knownLeagues != null) {
            for (String league : knownLeagues) {
                String clean = safe(league);
                if (!clean.isEmpty() && !buckets.containsKey(clean)) {
                    buckets.put(clean, new ArrayList<Event>());
                }
            }
        }

        int liveCount = 0;
        int upcomingCount = 0;

        for (Event event : events) {
            if (event == null) continue;
            String league = safe(event.league);
            if (league.isEmpty()) league = "Other";

            ArrayList<Event> list = buckets.get(league);
            if (list == null) {
                list = new ArrayList<Event>();
                buckets.put(league, list);
            }
            list.add(event);

            if (event.streamableNow) liveCount++;
            else if (event.upcoming) upcomingCount++;
        }

        ArrayList<League> leagues = new ArrayList<League>();
        for (Map.Entry<String, ArrayList<Event>> entry : buckets.entrySet()) {
            int score = leaguePopularityScore(entry.getKey(), sport);
            for (Event event : entry.getValue()) {
                score = Math.max(score, event.popularityScore);
            }
            Collections.sort(entry.getValue(), EVENT_COMPARATOR);
            leagues.add(new League(entry.getKey(), entry.getValue(), score));
        }

        Collections.sort(leagues, new Comparator<League>() {
            @Override
            public int compare(League left, League right) {
                int a = left != null ? left.popularityScore : 0;
                int b = right != null ? right.popularityScore : 0;
                if (a != b) return b < a ? -1 : 1;
                String la = left != null ? left.name : "";
                String lb = right != null ? right.name : "";
                return la.compareToIgnoreCase(lb);
            }
        });

        return new Directory(
                sport,
                leagues,
                events.size(),
                liveCount,
                upcomingCount
        );
    }

    private static final Comparator<Event> EVENT_COMPARATOR =
            new Comparator<Event>() {
                @Override
                public int compare(Event left, Event right) {
                    if (left == null && right == null) return 0;
                    if (left == null) return 1;
                    if (right == null) return -1;

                    // Real playable live events always lead the schedule.
                    if (left.streamableNow != right.streamableNow) {
                        return left.streamableNow ? -1 : 1;
                    }

                    int a = left.popularityScore;
                    int b = right.popularityScore;
                    if (a != b) return b < a ? -1 : 1;

                    long at = left.match != null ? left.match.kickoffMillis : 0L;
                    long bt = right.match != null ? right.match.kickoffMillis : 0L;
                    if (at > 0L && bt > 0L) return Long.compare(at, bt);
                    if (at > 0L) return -1;
                    if (bt > 0L) return 1;
                    return left.title().compareToIgnoreCase(right.title());
                }
            };

    private static LinkedHashSet<String> collectLeagueNames(
            ArrayList<MediaFusionLiveClient.LiveItem> addonItems,
            ArrayList<SportsScoreClient.Match> matches,
            String sport) {

        LinkedHashSet<String> leagues = new LinkedHashSet<String>();

        if (matches != null) {
            for (SportsScoreClient.Match match : matches) {
                if (match == null || !matchBelongsToSport(match, sport)) continue;
                String competition = canonicalLeagueName(match.competition, sport);
                if (!competition.isEmpty()) leagues.add(competition);
            }
        }

        // StremVerse also returns league-level rows such as "Premier League".
        if (addonItems != null) {
            for (MediaFusionLiveClient.LiveItem item : addonItems) {
                if (item == null || !itemBelongsToSport(item, sport)) continue;
                String name = safe(item.name);
                if (name.isEmpty()) continue;
                if (looksLikeFixture(name)) continue;
                if (name.equalsIgnoreCase(sport)) continue;
                if (looksLikeLeagueName(name, sport)) {
                    leagues.add(canonicalLeagueName(name, sport));
                }
            }
        }

        return leagues;
    }

    private static boolean looksLikeFixture(String name) {
        String value = " " + safe(name).toLowerCase(Locale.US) + " ";
        return value.contains(" vs ")
                || value.contains(" v ")
                || value.contains(" versus ")
                || value.contains(" @ ");
    }

    private static boolean looksLikeLeagueName(String name, String sport) {
        String value = safe(name).toLowerCase(Locale.US);
        if (value.isEmpty()) return false;
        if (value.length() > 70) return false;
        if (isObviouslyOtherSport(value, sport)) return false;

        return value.contains("league")
                || value.contains("liga")
                || value.contains("serie")
                || value.contains("bundesliga")
                || value.contains("division")
                || value.contains("championship")
                || value.contains("premiership")
                || value.contains("eredivisie")
                || value.contains("cup")
                || value.equals("mls")
                || value.contains("major league soccer")
                || value.contains("nba")
                || value.contains("wnba")
                || value.contains("euroleague")
                || value.contains("ipl")
                || value.contains("t20")
                || value.contains("open")
                || value.contains("tour")
                || value.contains("grand prix")
                || value.contains("motogp")
                || value.contains("formula");
    }

    private static MatchResult findBestFixtureItem(
            ArrayList<MediaFusionLiveClient.LiveItem> items,
            SportsScoreClient.Match match) {

        MediaFusionLiveClient.LiveItem best = null;
        int bestScore = 0;

        if (items != null && match != null) {
            for (MediaFusionLiveClient.LiveItem item : items) {
                if (item == null || item.id.isEmpty()) continue;
                int score = fixtureSimilarity(item, match);
                if (score > bestScore) {
                    bestScore = score;
                    best = item;
                }
            }
        }

        return new MatchResult(best, bestScore);
    }


    private static ScoreMatchResult findBestScoreMatch(
            ArrayList<SportsScoreClient.Match> matches,
            MediaFusionLiveClient.LiveItem item) {

        SportsScoreClient.Match best = null;
        int bestScore = 0;

        if (matches != null && item != null) {
            for (SportsScoreClient.Match match : matches) {
                if (match == null) continue;
                int score = fixtureSimilarity(item, match);
                if (score > bestScore) {
                    bestScore = score;
                    best = match;
                }
            }
        }

        return new ScoreMatchResult(best, bestScore);
    }

    private static MediaFusionLiveClient.LiveStream choosePreferredStream(
            ArrayList<MediaFusionLiveClient.LiveStream> streams) {

        if (streams == null || streams.isEmpty()) return null;

        MediaFusionLiveClient.LiveStream firstReal = null;

        for (MediaFusionLiveClient.LiveStream stream : streams) {
            if (stream == null) continue;
            String url = safe(stream.playableUrl()).toLowerCase(Locale.US);
            if (url.isEmpty()) continue;
            if (isKnownDemoUrl(url)) continue;

            if (firstReal == null) firstReal = stream;

            String title = (safe(stream.title) + " " + safe(stream.name))
                    .toLowerCase(Locale.US);

            if (url.contains(".m3u8")
                    && (title.contains("auto")
                    || title.contains("adaptive")
                    || (!title.contains("1080")
                    && !title.contains("720")
                    && !title.contains("480")
                    && !title.contains("360")))) {
                return stream;
            }
        }

        return firstReal;
    }

    private static int fixtureSimilarity(
            MediaFusionLiveClient.LiveItem item,
            SportsScoreClient.Match match) {

        if (item == null || match == null) return 0;

        String title = normalize(item.name);
        String home = normalizeTeam(match.homeName);
        String away = normalizeTeam(match.awayName);

        if (title.isEmpty() || home.isEmpty() || away.isEmpty()) return 0;

        int homeScore = tokenContainment(title, home);
        int awayScore = tokenContainment(title, away);

        if (homeScore < 45 || awayScore < 45) return 0;
        return (homeScore + awayScore) / 2;
    }

    private static int tokenContainment(String source, String team) {
        String[] tokens = team.split(" ");
        int meaningful = 0;
        int hits = 0;

        for (String token : tokens) {
            if (token.length() < 3) continue;
            if (isTeamNoise(token)) continue;
            meaningful++;
            if (source.contains(" " + token + " ")
                    || source.startsWith(token + " ")
                    || source.endsWith(" " + token)
                    || source.equals(token)) {
                hits++;
            }
        }

        if (meaningful == 0) return 0;
        return (hits * 100) / meaningful;
    }

    private static boolean isTeamNoise(String token) {
        return "club".equals(token)
                || "football".equals(token)
                || "soccer".equals(token)
                || "city".equals(token)
                || "united".equals(token)
                || "team".equals(token);
    }

    private static String normalizeTeam(String value) {
        String text = normalize(value);
        text = text.replace(" fc ", " ")
                .replace(" cf ", " ")
                .replace(" afc ", " ")
                .replace(" sc ", " ");
        return normalize(text);
    }

    private static String normalize(String value) {
        return (" " + safe(value)
                .toLowerCase(Locale.US)
                .replace('&', ' ')
                .replaceAll("[^a-z0-9]+", " ")
                .replaceAll("\\s+", " ")
                .trim() + " ").trim();
    }

    private static boolean isInsideLiveWindow(long startMillis, String sport) {
        if (startMillis <= 0L) return false;

        long now = System.currentTimeMillis();
        long early = 15L * 60L * 1000L;
        long duration = expectedDurationMillis(sport);

        return now >= startMillis - early
                && now <= startMillis + duration;
    }

    private static long expectedDurationMillis(String sport) {
        String value = safe(sport).toLowerCase(Locale.US);

        if (value.contains("baseball")) return 5L * 60L * 60L * 1000L;
        if (value.contains("american football")) return 5L * 60L * 60L * 1000L;
        if (value.contains("rugby")) return 3L * 60L * 60L * 1000L;
        if (value.contains("boxing")) return 6L * 60L * 60L * 1000L;
        if (value.contains("motor")) return 5L * 60L * 60L * 1000L;
        if (value.contains("cycling")) return 8L * 60L * 60L * 1000L;

        return 4L * 60L * 60L * 1000L;
    }

    private static String inferLeague(
            MediaFusionLiveClient.LiveItem item,
            String sport) {

        if (item == null) return "Other " + safe(sport);

        String cleanSport = safe(sport).toLowerCase(Locale.US);
        if (cleanSport.equals("football")
                || cleanSport.equals("soccer")
                || cleanSport.contains("football/soccer")) {
            String byTeams = inferFootballLeagueFromTeams(item.name);
            if (!byTeams.isEmpty()) return byTeams;
        }

        if (item.genres != null) {
            for (String genre : item.genres) {
                String clean = safe(genre);
                if (!clean.isEmpty()
                        && !clean.equalsIgnoreCase(sport)
                        && !clean.equalsIgnoreCase("live")
                        && !isObviouslyOtherSport(clean.toLowerCase(Locale.US), sport)) {
                    return canonicalLeagueName(clean, sport);
                }
            }
        }

        String name = safe(item.catalogName);
        if (!name.isEmpty()
                && !name.equalsIgnoreCase("Live Events")
                && !name.equalsIgnoreCase("StremVerse Xtra")) {
            return canonicalLeagueName(name, sport);
        }

        return "Other " + safe(sport);
    }

    /**
     * Static index keeps important league filters visible even on days with no
     * fixtures in the current StremVerse page. Dynamic provider leagues are
     * appended later, so this is not a closed list.
     */
    private static LinkedHashSet<String> canonicalLeagueNames(String sport) {
        LinkedHashSet<String> leagues = new LinkedHashSet<String>();
        String value = safe(sport).toLowerCase(Locale.US);

        if (value.equals("football")
                || value.equals("soccer")
                || value.contains("football/soccer")) {

            String[] football = {
                    "UEFA Champions League",
                    "Premier League",
                    "LaLiga",
                    "Serie A",
                    "Bundesliga",
                    "Ligue 1",
                    "UEFA Europa League",
                    "UEFA Conference League",
                    "Saudi Pro League",
                    "MLS",
                    "Liga Portugal",
                    "Eredivisie",
                    "EFL Championship",
                    "Turkish Süper Lig",
                    "Scottish Premiership",
                    "Belgian Pro League",
                    "Liga MX",
                    "Brasileirão Série A",
                    "Argentine Primera División",
                    "J1 League",
                    "K League 1",
                    "CAF Champions League",
                    "NPFL"
            };

            for (String league : football) leagues.add(league);

        } else if (value.contains("basketball")) {
            leagues.add("NBA");
            leagues.add("EuroLeague");
            leagues.add("WNBA");
            leagues.add("NCAA");

        } else if (value.contains("cricket")) {
            leagues.add("ICC");
            leagues.add("Indian Premier League");
            leagues.add("Big Bash League");
            leagues.add("The Hundred");

        } else if (value.equals("tennis")) {
            leagues.add("ATP Tour");
            leagues.add("WTA Tour");
            leagues.add("Grand Slams");
        }

        return leagues;
    }

    private static String canonicalLeagueName(String league, String sport) {
        String clean = safe(league);
        if (clean.isEmpty()) return "Other " + safe(sport);

        String value = normalize(clean);
        String cleanSport = safe(sport).toLowerCase(Locale.US);

        if (cleanSport.equals("football")
                || cleanSport.equals("soccer")
                || cleanSport.contains("football/soccer")) {

            if (value.contains("major league soccer") || value.equals("mls")) {
                return "MLS";
            }
            if (value.contains("roshn saudi league")
                    || value.contains("saudi pro league")
                    || value.equals("rsl")
                    || value.contains("saudi professional league")) {
                return "Saudi Pro League";
            }
            if (value.contains("english premier league")
                    || value.equals("premier league")) {
                return "Premier League";
            }
            if (value.contains("la liga") || value.contains("laliga")) {
                return "LaLiga";
            }
            if (value.contains("italian serie a") || value.equals("serie a")) {
                return "Serie A";
            }
            if (value.contains("german bundesliga") || value.equals("bundesliga")) {
                return "Bundesliga";
            }
            if (value.contains("ligue 1")) return "Ligue 1";
            if (value.contains("primeira liga")
                    || value.contains("liga portugal")
                    || value.contains("portuguese primeira liga")) {
                return "Liga Portugal";
            }
            if (value.contains("efl championship")
                    || value.equals("championship")) {
                return "EFL Championship";
            }
            if (value.contains("super lig") || value.contains("süper lig")) {
                return "Turkish Süper Lig";
            }
            if (value.contains("eredivisie")) return "Eredivisie";
            if (value.contains("uefa champions league")
                    || value.equals("champions league")) {
                return "UEFA Champions League";
            }
            if (value.contains("europa league")) return "UEFA Europa League";
            if (value.contains("conference league")) return "UEFA Conference League";
            if (value.contains("liga mx")) return "Liga MX";
            if (value.contains("brasileir")) return "Brasileirão Série A";
        }

        return clean;
    }

    private static String inferFootballLeagueFromTeams(String title) {
        String clean = safe(title);
        String lower = clean.toLowerCase(Locale.US);

        /*
         * Do not assign youth/reserve/women fixtures to a senior league just
         * because one club name is famous. Example: Manchester United U18 must
         * not become a Premier League fixture. Provider metadata may still give
         * the real competition later.
         */
        String normalizedTitle = normalize(clean);
        if (normalizedTitle.matches(".*\\bu(?:17|18|19|20|21|23)\\b.*")
                || normalizedTitle.contains(" reserve")
                || normalizedTitle.contains(" reserves")
                || normalizedTitle.contains(" youth")
                || normalizedTitle.contains(" academy")
                || normalizedTitle.contains(" women")
                || normalizedTitle.contains(" womens")
                || normalizedTitle.contains(" ladies")) {
            return "";
        }

        String[] separators = {" vs ", " v ", " versus ", " @ "};

        String left = clean;
        String right = "";

        for (String separator : separators) {
            int index = lower.indexOf(separator);
            if (index > 0) {
                left = clean.substring(0, index).trim();
                right = clean.substring(index + separator.length()).trim();
                break;
            }
        }

        String leftLeague = leagueForClubName(left);
        String rightLeague = leagueForClubName(right);

        if (!leftLeague.isEmpty()
                && leftLeague.equalsIgnoreCase(rightLeague)) {
            return leftLeague;
        }

        if (!leftLeague.isEmpty() && rightLeague.isEmpty()) return leftLeague;
        if (leftLeague.isEmpty() && !rightLeague.isEmpty()) return rightLeague;

        // Cross-country European club pairings are usually UEFA competition rows.
        if (isEuropeanClubLeague(leftLeague)
                && isEuropeanClubLeague(rightLeague)
                && !leftLeague.equalsIgnoreCase(rightLeague)) {
            return "UEFA Champions League";
        }

        return "";
    }

    private static String leagueForClubName(String team) {
        String value = normalize(team);

        if (containsAny(value,
                "arsenal", "brighton", "aston villa", "tottenham", "spurs",
                "chelsea", "liverpool", "manchester united", "man united",
                "manchester city", "man city", "newcastle", "everton",
                "west ham", "fulham", "crystal palace", "bournemouth",
                "nottingham forest", "sunderland", "leeds", "wolves",
                "wolverhampton", "burnley")) {
            return "Premier League";
        }

        if (containsAny(value,
                "real madrid", "barcelona", "atletico madrid", "athletic club",
                "sevilla", "valencia", "villarreal", "real sociedad",
                "real betis", "osasuna", "getafe", "celta vigo")) {
            return "LaLiga";
        }

        if (containsAny(value,
                "inter miami", "la galaxy", "los angeles fc", "lafc",
                "new york city", "new york red bulls", "seattle sounders",
                "atlanta united", "columbus crew", "austin fc",
                "portland timbers", "orlando city")) {
            return "MLS";
        }

        if (containsAny(value,
                "al nassr", "al hilal", "al ittihad", "al ahli",
                "al ettifaq", "al shabab", "al qadsiah", "al taawoun",
                "al fateh", "al fayha", "damac")) {
            return "Saudi Pro League";
        }

        if (containsAny(value,
                "bayern munich", "bayern", "borussia dortmund",
                "rb leipzig", "bayer leverkusen", "eintracht frankfurt",
                "werder bremen", "stuttgart", "hoffenheim", "augsburg")) {
            return "Bundesliga";
        }

        if (containsAny(value,
                "juventus", "ac milan", "inter milan", "internazionale",
                "napoli", "atalanta", "roma", "lazio", "fiorentina",
                "bologna", "torino", "udinese", "cagliari", "genoa")) {
            return "Serie A";
        }

        if (containsAny(value,
                "psg", "paris saint germain", "marseille", "lyon",
                "monaco", "lille", "nice", "rennes", "strasbourg",
                "toulouse")) {
            return "Ligue 1";
        }

        if (containsAny(value,
                "benfica", "porto", "sporting cp", "sporting lisbon",
                "braga", "vitoria guimaraes")) {
            return "Liga Portugal";
        }

        if (containsAny(value,
                "ajax", "psv", "feyenoord", "az alkmaar", "twente",
                "utrecht")) {
            return "Eredivisie";
        }

        if (containsAny(value,
                "galatasaray", "fenerbahce", "besiktas", "trabzonspor")) {
            return "Turkish Süper Lig";
        }

        return "";
    }

    private static boolean isEuropeanClubLeague(String league) {
        String value = safe(league);
        return value.equals("Premier League")
                || value.equals("LaLiga")
                || value.equals("Serie A")
                || value.equals("Bundesliga")
                || value.equals("Ligue 1")
                || value.equals("Liga Portugal")
                || value.equals("Eredivisie")
                || value.equals("Turkish Süper Lig");
    }

    private static boolean itemBelongsToSport(
            MediaFusionLiveClient.LiveItem item,
            String sport) {

        if (item == null) return false;

        String requested = safe(sport).toLowerCase(Locale.US);
        String text = (
                safe(item.name) + " "
                        + safe(item.description) + " "
                        + safe(item.releaseInfo) + " "
                        + safe(item.catalogName)
        ).toLowerCase(Locale.US);

        if (item.genres != null) {
            for (String genre : item.genres) {
                String g = safe(genre).toLowerCase(Locale.US);
                if (g.equals(requested)) return true;
                text += " " + g;
            }
        }

        return !isObviouslyOtherSport(text, sport);
    }

    private static boolean matchBelongsToSport(
            SportsScoreClient.Match match,
            String sport) {

        if (match == null) return false;
        String wanted = SportsScoreClient.toApiSport(sport);
        String actual = safe(match.sport).toLowerCase(Locale.US);

        if (!wanted.isEmpty()) return wanted.equals(actual);
        return true;
    }

    private static boolean isObviouslyOtherSport(String text, String sport) {
        String value = safe(text).toLowerCase(Locale.US);
        String requested = safe(sport).toLowerCase(Locale.US);

        if (requested.equals("football")
                || requested.equals("soccer")
                || requested.contains("football/soccer")) {

            return containsAny(value,
                    " cricket ", " t20 ", " odi ", " test match ", " wicket ",
                    " ipl ", " ashes ", " basketball ", " nba ", " wnba ",
                    " baseball ", " mlb ", " tennis ", " atp ", " wta ",
                    " ice hockey ", " nhl ", " volleyball ", " handball ",
                    " motogp ", " formula 1 ", " grand prix ", " boxing ",
                    " mma ", " ufc ");
        }

        if (requested.contains("cricket")) {
            return containsAny(value,
                    " premier league football ", " laliga ", " serie a ",
                    " bundesliga ", " ligue 1 ", " mls ", " nba ",
                    " basketball ", " baseball ", " tennis ");
        }

        return false;
    }

    private static String fixtureKey(String title) {
        String clean = safe(title);
        if (clean.isEmpty()) return "";

        String lower = clean.toLowerCase(Locale.US);
        String[] separators = {" vs ", " v ", " versus ", " @ "};

        for (String separator : separators) {
            int index = lower.indexOf(separator);
            if (index > 0) {
                String a = normalizeTeam(clean.substring(0, index));
                String b = normalizeTeam(
                        clean.substring(index + separator.length())
                );

                if (a.compareTo(b) <= 0) return a + "|" + b;
                return b + "|" + a;
            }
        }

        return normalize(clean);
    }

    private static int teamPopularityScore(String title, String sport) {
        String value = normalize(title);
        String cleanSport = safe(sport).toLowerCase(Locale.US);
        if (!(cleanSport.equals("football")
                || cleanSport.equals("soccer")
                || cleanSport.contains("football/soccer"))) {
            return 0;
        }

        int score = 0;
        String[][] rules = {
                {"real madrid", "350"}, {"barcelona", "340"},
                {"manchester united", "330"}, {"liverpool", "325"},
                {"arsenal", "320"}, {"manchester city", "315"},
                {"inter miami", "310"}, {"al nassr", "310"},
                {"chelsea", "300"}, {"bayern munich", "295"},
                {"paris saint germain", "290"}, {"psg", "290"},
                {"juventus", "275"}, {"ac milan", "270"},
                {"inter milan", "265"}, {"tottenham", "250"},
                {"atletico madrid", "245"}, {"borussia dortmund", "235"},
                {"al hilal", "230"}, {"al ittihad", "220"}
        };

        for (String[] rule : rules) {
            if (value.contains(rule[0])) {
                try {
                    score += Integer.parseInt(rule[1]);
                } catch (Exception ignored) {
                }
            }
        }
        return score;
    }

    private static boolean containsAny(String value, String... needles) {
        String source = " " + safe(value).toLowerCase(Locale.US) + " ";
        if (needles == null) return false;
        for (String needle : needles) {
            String n = safe(needle).toLowerCase(Locale.US);
            if (n.isEmpty()) continue;
            if (source.contains(n.startsWith(" ") ? n : " " + n + " ")
                    || source.contains(n)) {
                return true;
            }
        }
        return false;
    }

    private static int leaguePopularityScore(String league, String sport) {
        String value = normalize(league);
        String cleanSport = safe(sport).toLowerCase(Locale.US);
        int score = 100;

        if (cleanSport.contains("football") && !cleanSport.contains("american")) {
            if (value.contains("champions league")) return 1900;
            if (value.contains("premier league")) return 1800;
            if (value.contains("la liga") || value.contains("laliga")) return 1700;
            if (value.contains("serie a")) return 1600;
            if (value.contains("bundesliga")) return 1500;
            if (value.contains("ligue 1")) return 1400;
            if (value.contains("europa league")) return 1300;
            if (value.contains("conference league")) return 1200;
            if (value.contains("saudi pro league")
                    || value.contains("roshn saudi league")) return 1000;
            if (value.equals("mls") || value.contains("major league soccer")) return 950;
            if (value.contains("liga portugal")
                    || value.contains("primeira liga")) return 900;
            if (value.contains("eredivisie")) return 875;
            if (value.contains("super lig") || value.contains("süper lig")) return 850;
            if (value.contains("liga mx")) return 825;
            if (value.contains("championship")) return 800;
        } else if (cleanSport.contains("basketball")) {
            if (value.contains("nba")) return 1800;
            if (value.contains("euroleague")) return 1300;
            if (value.contains("wnba")) return 900;
        } else if (cleanSport.contains("cricket")) {
            if (value.contains("world cup")) return 1800;
            if (value.contains("ipl")) return 1500;
        }

        return score;
    }

    private static boolean isKnownDemoUrl(String url) {
        String value = safe(url).toLowerCase(Locale.US);
        return value.contains("demo.unified-streaming.com")
                || value.contains("tears-of-steel")
                || value.contains("sample-video")
                || value.contains("test-stream");
    }

    private static void postSuccess(Callback callback, Directory directory) {
        if (callback != null) callback.onSuccess(directory);
    }

    private static void postError(Callback callback, String message) {
        if (callback != null) callback.onError(safe(message));
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }

    private static final class Candidate {
        final MediaFusionLiveClient.LiveItem item;
        final SportsScoreClient.Match match;

        Candidate(
                MediaFusionLiveClient.LiveItem item,
                SportsScoreClient.Match match) {
            this.item = item;
            this.match = match;
        }
    }

    private static final class MatchResult {
        final MediaFusionLiveClient.LiveItem item;
        final int score;

        MatchResult(MediaFusionLiveClient.LiveItem item, int score) {
            this.item = item;
            this.score = score;
        }
    }

    private static final class ScoreMatchResult {
        final SportsScoreClient.Match match;
        final int score;

        ScoreMatchResult(SportsScoreClient.Match match, int score) {
            this.match = match;
            this.score = score;
        }
    }

    private static final class Holder<T> {
        T value;
    }
}
