package org.mayweb.streamix.live;

import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Score/fixture enrichment for Streamix Live TV.
 *
 * ESPN/SofaScore/SportScore are metadata-only sources. StremVerse remains the
 * playback provider. Football prefers ESPN's public scoreboard because it is
 * reachable from ordinary Android HTTP clients and updates live scores/status.
 */
public final class SportsScoreClient {

    public static final String ATTRIBUTION_URL = "https://www.espn.com/soccer/scoreboard";

    private static final String BASE_URL =
            "https://sportscore.com/api/widget/matches/";

    private static final String DETAIL_URL =
            "https://sportscore.com/api/widget/match/";

    /*
     * Primary football metadata source. The cross-league scoreboard returns
     * today's soccer events without needing one request per league. This avoids
     * stale SportScore rows and also avoids SofaScore's bot/WAF issue on normal
     * Android HttpURLConnection clients.
     */
    private static final String ESPN_SOCCER_SCOREBOARD =
            "https://site.api.espn.com/apis/site/v2/sports/soccer/all/scoreboard";
    private static final int ESPN_DAYS_BACK = 1;
    private static final int ESPN_DAYS_FORWARD = 2;
    private static final long ESPN_WINDOW_TIMEOUT_MS = 6500L;

    /*
     * Secondary schedule metadata source. StremVerse catalog rows often contain
     * a title/poster but no kickoff timestamp. Sofascore's day schedule gives us
     * an exact startTimestamp, competition and team metadata so a scheduled
     * StremVerse row can display "Today • 15:00" instead of only "SCHEDULED".
     * This source is metadata-only; StremVerse remains the playback authority.
     */
    private static final String SOFASCORE_API_ROOT =
            "https://api.sofascore.com/api/v1";
    private static final String SOFASCORE_SCHEDULE_ROOT =
            SOFASCORE_API_ROOT + "/sport/";
    private static final String SOFASCORE_TEAM_IMAGE_ROOT =
            "https://api.sofascore.com/api/v1/team/";

    private static final int SOFASCORE_DAYS_BACK = 1;
    private static final int SOFASCORE_DAYS_FORWARD = 5;
    private static final long SOFASCORE_WINDOW_TIMEOUT_MS = 5500L;

    /*
     * The list endpoint is intentionally cheap, but some lower-tier fixtures can
     * remain "scheduled" after kickoff. Probe the single-match endpoint for a
     * small number of time-sensitive/stale rows on each refresh.
     */
    private static final int MAX_DETAIL_PROBES = 12;
    private static final long STATUS_PROBE_EARLY_MS = 10L * 60L * 1000L;
    private static final long STATUS_PROBE_LATE_MS = 24L * 60L * 60L * 1000L;
    private static final long STATUS_STALE_AFTER_MS = 15L * 60L * 1000L;

    private static final int CONNECT_TIMEOUT_MS = 9000;
    private static final int READ_TIMEOUT_MS = 14000;
    private static final int MAX_RESPONSE_CHARS = 12 * 1024 * 1024;

    private static final ExecutorService EXECUTOR =
            Executors.newFixedThreadPool(3);

    private static final ExecutorService SOFASCORE_EXECUTOR =
            Executors.newFixedThreadPool(4);

    private static final Handler MAIN =
            new Handler(Looper.getMainLooper());

    private static final Pattern SCORE_PATTERN =
            Pattern.compile("(-?\\d+)\\D+(-?\\d+)");

    private SportsScoreClient() {
    }

    public interface Callback {
        void onSuccess(ArrayList<Match> matches);
        void onError(String message);
    }

    public interface MatchCallback {
        void onSuccess(Match match);
        void onError(String message);
    }

    public static final class Match {
        public final String id;
        public final String slug;
        public final String sport;
        public final String homeName;
        public final String awayName;
        public final String homeLogo;
        public final String awayLogo;
        public final String competition;
        public final String status;
        public final String progress;
        public final Integer homeScore;
        public final Integer awayScore;
        public final String rawTime;
        public final long kickoffMillis;
        public final boolean live;
        public final boolean finished;

        private Match(
                String id,
                String slug,
                String sport,
                String homeName,
                String awayName,
                String homeLogo,
                String awayLogo,
                String competition,
                String status,
                String progress,
                Integer homeScore,
                Integer awayScore,
                String rawTime,
                long kickoffMillis,
                boolean live,
                boolean finished) {

            this.id = safe(id);
            this.slug = safe(slug);
            this.sport = safe(sport);
            this.homeName = safe(homeName);
            this.awayName = safe(awayName);
            this.homeLogo = safe(homeLogo);
            this.awayLogo = safe(awayLogo);
            this.competition = safe(competition);
            this.status = safe(status);
            this.progress = safe(progress);
            this.homeScore = homeScore;
            this.awayScore = awayScore;
            this.rawTime = safe(rawTime);
            this.kickoffMillis = Math.max(0L, kickoffMillis);
            this.live = live;
            this.finished = finished;
        }

        public boolean hasScore() {
            return homeScore != null && awayScore != null;
        }

        public String scoreText() {
            if (!hasScore()) return "VS";
            return homeScore + "  -  " + awayScore;
        }

        public boolean kickoffPassed() {
            return kickoffMillis > 0L
                    && System.currentTimeMillis() >= kickoffMillis;
        }

        public long elapsedSinceKickoffMillis() {
            if (kickoffMillis <= 0L) return 0L;
            return Math.max(0L, System.currentTimeMillis() - kickoffMillis);
        }

        public boolean statusOverdue() {
            return !live
                    && !finished
                    && kickoffMillis > 0L
                    && System.currentTimeMillis()
                    >= kickoffMillis + STATUS_STALE_AFTER_MS;
        }

        public boolean pastExpectedWindow() {
            if (!statusOverdue()) return false;

            long elapsed = elapsedSinceKickoffMillis();
            String normalizedSport = safe(sport).toLowerCase(Locale.US);

            if ("football".equals(normalizedSport)) {
                return elapsed >= 3L * 60L * 60L * 1000L;
            }

            if ("basketball".equals(normalizedSport)) {
                return elapsed >= 4L * 60L * 60L * 1000L;
            }

            if ("tennis".equals(normalizedSport)) {
                return elapsed >= 6L * 60L * 60L * 1000L;
            }

            if ("cricket".equals(normalizedSport)) {
                return elapsed >= 8L * 60L * 60L * 1000L;
            }

            return elapsed >= 4L * 60L * 60L * 1000L;
        }

        public String stateLabel() {
            if (live) {
                if (!progress.isEmpty()) {
                    String clean = progress.trim();
                    if (clean.matches("\\d{1,3}")) {
                        return clean + "'";
                    }
                    return clean;
                }
                return "LIVE";
            }

            if (finished) return "FT";

            /*
             * Never leave an already-started fixture displaying its old kickoff
             * time forever. This does NOT invent a live/final result. It makes
             * stale provider data explicit until the detail endpoint confirms it.
             */
            if (statusOverdue()) {
                return pastExpectedWindow()
                        ? "RESULT PENDING"
                        : "STATUS CHECK";
            }

            if (kickoffPassed()) {
                return "STARTING";
            }

            if (kickoffMillis > 0L) {
                return new SimpleDateFormat("HH:mm", Locale.getDefault())
                        .format(new Date(kickoffMillis));
            }

            String clean = safe(status);
            if (clean.equalsIgnoreCase("scheduled")
                    || clean.equalsIgnoreCase("notstarted")
                    || clean.equalsIgnoreCase("not started")
                    || clean.equalsIgnoreCase("time_tba")) {
                return "TIME TBA";
            }
            return clean.isEmpty()
                    ? "UPCOMING"
                    : clean.replace('_', ' ').toUpperCase(Locale.US);
        }

        public String matchTitle() {
            if (!homeName.isEmpty() && !awayName.isEmpty()) {
                return homeName + " vs " + awayName;
            }
            if (!homeName.isEmpty()) return homeName;
            if (!awayName.isEmpty()) return awayName;
            return "Match";
        }

        public String stableKey() {
            if (!id.isEmpty()) return sport + ":" + id;
            if (!slug.isEmpty()) return sport + ":" + slug;
            return sport + ":" + slugify(homeName + "-" + awayName + "-" + rawTime);
        }
    }

    public static boolean supportsSport(String displaySport) {
        return !toApiSport(displaySport).isEmpty();
    }

    /**
     * Loads only fixtures explicitly reported as LIVE by SportScore and sorts
     * them using Streamix's deterministic popularity heuristic.
     */
    public static void loadLiveMatches(
            final String displaySport,
            final int requestedLimit,
            final Callback callback) {

        loadMatches(displaySport, requestedLimit, new Callback() {
            @Override
            public void onSuccess(ArrayList<Match> matches) {
                ArrayList<Match> liveOnly = new ArrayList<Match>();

                if (matches != null) {
                    for (Match match : matches) {
                        if (match != null && match.live && !match.finished) {
                            liveOnly.add(match);
                        }
                    }
                }

                sortByPopularity(liveOnly);
                if (callback != null) callback.onSuccess(liveOnly);
            }

            @Override
            public void onError(String message) {
                if (callback != null) callback.onError(message);
            }
        });
    }

    public static void sortByPopularity(ArrayList<Match> matches) {
        if (matches == null || matches.size() < 2) return;

        Collections.sort(matches, new Comparator<Match>() {
            @Override
            public int compare(Match left, Match right) {
                int a = popularityScore(left);
                int b = popularityScore(right);

                if (a != b) {
                    return b < a ? -1 : 1;
                }

                long leftTime = left != null ? left.kickoffMillis : 0L;
                long rightTime = right != null ? right.kickoffMillis : 0L;
                return Long.compare(leftTime, rightTime);
            }
        });
    }

    /**
     * This is an editorial heuristic, not real-time audience/viewer data. It is
     * intentionally kept in one place so Streamix can replace it later with
     * actual popularity metrics without changing the UI contract.
     */
    public static int popularityScore(Match match) {
        if (match == null) return 0;

        String sport = safe(match.sport).toLowerCase(Locale.US);
        String league = normalizeForRank(match.competition);
        String teams = normalizeForRank(match.homeName + " " + match.awayName);

        int score = match.live ? 10000 : 0;

        if ("football".equals(sport)) {
            score += scoreText(league, new String[][] {
                    {"world cup", "1800"},
                    {"uefa champions league", "1700"},
                    {"champions league", "1650"},
                    {"european championship", "1550"},
                    {"uefa euro", "1550"},
                    {"copa america", "1500"},
                    {"africa cup of nations", "1450"},
                    {"afcon", "1450"},
                    {"premier league", "1400"},
                    {"laliga", "1325"},
                    {"la liga", "1325"},
                    {"serie a", "1250"},
                    {"bundesliga", "1200"},
                    {"ligue 1", "1125"},
                    {"europa league", "1050"},
                    {"conference league", "900"},
                    {"saudi pro league", "950"},
                    {"roshn saudi league", "950"},
                    {"rsl", "950"},
                    {"major league soccer", "900"},
                    {"mls", "900"},
                    {"liga portugal", "860"},
                    {"primeira liga", "860"},
                    {"eredivisie", "840"},
                    {"super lig", "820"},
                    {"süper lig", "820"},
                    {"liga mx", "800"},
                    {"championship", "700"}
            });

            score += scoreText(teams, new String[][] {
                    {"real madrid", "350"}, {"barcelona", "340"},
                    {"manchester united", "330"}, {"liverpool", "325"},
                    {"arsenal", "320"}, {"manchester city", "315"},
                    {"chelsea", "300"}, {"bayern munich", "295"},
                    {"paris saint germain", "290"}, {"psg", "290"},
                    {"juventus", "275"}, {"ac milan", "270"},
                    {"inter milan", "265"}, {"tottenham", "250"},
                    {"atletico madrid", "245"}, {"borussia dortmund", "235"},
                    {"inter miami", "300"}, {"al nassr", "300"},
                    {"al hilal", "260"}, {"al ittihad", "245"}
            });

        } else if ("basketball".equals(sport)) {
            score += scoreText(league, new String[][] {
                    {"nba", "1700"},
                    {"euroleague", "1200"},
                    {"ncaa", "900"},
                    {"wnba", "800"}
            });

        } else if ("cricket".equals(sport)) {
            score += scoreText(league, new String[][] {
                    {"world cup", "1700"},
                    {"icc", "1500"},
                    {"indian premier league", "1450"},
                    {"ipl", "1450"},
                    {"ashes", "1300"},
                    {"t20", "900"}
            });

        } else if ("tennis".equals(sport)) {
            score += scoreText(league, new String[][] {
                    {"wimbledon", "1700"},
                    {"us open", "1600"},
                    {"australian open", "1550"},
                    {"roland garros", "1550"},
                    {"french open", "1550"},
                    {"atp finals", "1200"},
                    {"wta finals", "1100"}
            });
        }

        if (match.hasScore()) score += 25;
        return score;
    }

    public static String leagueName(Match match) {
        if (match == null) return "Other";
        String value = safe(match.competition);
        return value.isEmpty() ? "Other" : value;
    }

    /**
     * Creates a lightweight scheduled fixture from a StremVerse catalog row.
     * This is used when the score list endpoint does not include a fixture yet,
     * so popular upcoming matches are still visible in Match Center.
     */
    public static Match createCatalogFixture(
            String displaySport,
            String title,
            String competition,
            long kickoffMillis) {

        String cleanTitle = safe(title);
        String home = cleanTitle;
        String away = "";

        String lower = cleanTitle.toLowerCase(Locale.US);
        String[] separators = {" vs ", " v ", " versus ", " @ "};

        for (String separator : separators) {
            int index = lower.indexOf(separator);
            if (index > 0) {
                home = cleanTitle.substring(0, index).trim();
                away = cleanTitle.substring(index + separator.length()).trim();
                break;
            }
        }

        String apiSport = toApiSport(displaySport);
        if (apiSport.isEmpty()) {
            apiSport = safe(displaySport).toLowerCase(Locale.US);
        }

        String slug = slugify(home + "-vs-" + away);
        String id = "catalog:" + slug;

        return new Match(
                id,
                slug,
                apiSport,
                home,
                away,
                "",
                "",
                safe(competition),
                "scheduled",
                "",
                null,
                null,
                "",
                normalizeEpochMillis(kickoffMillis),
                false,
                false
        );
    }

    private static long normalizeEpochMillis(long value) {
        if (value <= 0L) return 0L;
        // Stremio addons commonly expose epoch seconds; Android Date expects ms.
        return value < 100000000000L ? value * 1000L : value;
    }

    private static int scoreText(String source, String[][] rules) {
        if (source == null || source.isEmpty() || rules == null) return 0;
        int best = 0;

        for (String[] rule : rules) {
            if (rule == null || rule.length < 2) continue;
            String key = safe(rule[0]);
            if (key.isEmpty() || !source.contains(key)) continue;

            try {
                best = Math.max(best, Integer.parseInt(rule[1]));
            } catch (Exception ignored) {
            }
        }

        return best;
    }

    private static String normalizeForRank(String value) {
        return safe(value)
                .toLowerCase(Locale.US)
                .replaceAll("[^a-z0-9]+", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    /** Maps MediaFusion display genres to SportScore's supported sport keys. */
    public static String toApiSport(String displaySport) {
        String value = safe(displaySport).toLowerCase(Locale.US).trim();

        if (value.equals("football")
                || value.equals("soccer")
                || value.contains("football/soccer")) {
            return "football";
        }

        if (value.contains("basketball")) return "basketball";
        if (value.contains("cricket")) return "cricket";
        if (value.equals("tennis")) return "tennis";

        return "";
    }

    public static void loadMatches(
            final String displaySport,
            final int requestedLimit,
            final Callback callback) {

        final String sport = toApiSport(displaySport);

        if (sport.isEmpty()) {
            postSuccess(callback, new ArrayList<Match>());
            return;
        }

        final int limit = Math.max(1, Math.min(250, requestedLimit));

        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                ArrayList<Match> result = new ArrayList<Match>();
                Exception lastError = null;
                boolean authoritativeFootballLoaded = false;

                /*
                 * Football: ESPN is primary. Its cross-league scoreboard is
                 * current, does not require a key, and works with normal Android
                 * HTTP. SofaScore remains an optional enrichment source if the
                 * device/network can reach it. SportScore is only a final fallback
                 * and is aggressively date-filtered so old February results can
                 * never pollute today's Match Center.
                 */
                if ("football".equals(sport)) {
                    try {
                        ArrayList<Match> espn = requestEspnFootballWindow();
                        mergeAuthoritativeMatches(result, espn);
                        authoritativeFootballLoaded = true;
                    } catch (Exception error) {
                        lastError = error;
                    }

                    /*
                     * ESPN is the primary football metadata source. SofaScore is
                     * only a fallback here because some Android/network paths can
                     * stall on its edge protection. Avoid paying that latency on
                     * every successful football refresh.
                     */
                    if (result.isEmpty()) {
                        try {
                            ArrayList<Match> schedule =
                                    requestSofaScoreScheduleWindow(sport);
                            mergeScheduleMatches(result, schedule);
                        } catch (Exception ignored) {
                        }

                        try {
                            ArrayList<Match> live =
                                    requestSofaScoreLiveEvents(sport);
                            mergeAuthoritativeLiveMatches(result, live);
                        } catch (Exception ignored) {
                        }
                    }

                    if (result.isEmpty()) {
                        try {
                            result.addAll(requestSportScoreMatches(sport, limit));
                        } catch (Exception error) {
                            lastError = error;
                        }
                    }
                } else {
                    try {
                        result.addAll(requestSportScoreMatches(sport, limit));
                    } catch (Exception error) {
                        lastError = error;
                    }

                    try {
                        ArrayList<Match> schedule =
                                requestSofaScoreScheduleWindow(sport);
                        mergeScheduleMatches(result, schedule);
                    } catch (Exception ignored) {
                    }

                    try {
                        ArrayList<Match> live =
                                requestSofaScoreLiveEvents(sport);
                        mergeAuthoritativeLiveMatches(result, live);
                    } catch (Exception ignored) {
                    }
                }

                result = filterRelevantMatches(result, sport);

                // Never send an ESPN fixture into SportScore's slug-detail API.
                if (!("football".equals(sport) && authoritativeFootballLoaded)) {
                    result = enrichDueMatches(result, sport);
                }

                sortByPopularity(result);
                if (result.size() > limit) {
                    result = new ArrayList<Match>(result.subList(0, limit));
                }

                if (!result.isEmpty() || lastError == null) {
                    postSuccess(callback, result);
                } else {
                    postError(
                            callback,
                            cleanError(lastError, "Score service is temporarily unavailable.")
                    );
                }
            }
        });
    }

    private static ArrayList<Match> requestSportScoreMatches(
            String sport,
            int limit) throws Exception {

        Uri uri = Uri.parse(BASE_URL)
                .buildUpon()
                .appendQueryParameter("sport", sport)
                .appendQueryParameter("limit", String.valueOf(limit))
                .appendQueryParameter("src", "streamix-android")
                .build();

        JSONObject root = requestJson(uri.toString());
        JSONArray rawMatches = root.optJSONArray("matches");
        if (rawMatches == null) rawMatches = root.optJSONArray("data");

        ArrayList<Match> result = new ArrayList<Match>();
        if (rawMatches == null) return result;

        for (int i = 0; i < rawMatches.length(); i++) {
            JSONObject raw = rawMatches.optJSONObject(i);
            if (raw == null) continue;
            Match match = parseMatch(raw, sport);
            if (match == null) continue;
            if (match.homeName.isEmpty() && match.awayName.isEmpty()) continue;
            result.add(match);
        }
        return result;
    }

    /**
     * Keep only fixtures relevant to the current live page. This is especially
     * important for fallback feeds that occasionally return historical rows.
     */
    private static ArrayList<Match> filterRelevantMatches(
            ArrayList<Match> matches,
            String sport) {

        ArrayList<Match> out = new ArrayList<Match>();
        if (matches == null) return out;

        long now = System.currentTimeMillis();
        long oldFinishedCutoff = now - 30L * 60L * 60L * 1000L;
        long oldScheduledCutoff = now - 10L * 60L * 60L * 1000L;
        long futureCutoff = now + 8L * 24L * 60L * 60L * 1000L;

        for (Match match : matches) {
            if (match == null) continue;
            if (match.live) {
                out.add(match);
                continue;
            }

            if (match.kickoffMillis > 0L) {
                if (match.finished && match.kickoffMillis < oldFinishedCutoff) {
                    continue;
                }
                if (!match.finished && match.kickoffMillis < oldScheduledCutoff) {
                    continue;
                }
                if (!match.finished && match.kickoffMillis > futureCutoff) {
                    continue;
                }
            } else if (match.finished) {
                // A finished result with no date is unsafe to present as recent.
                continue;
            }

            out.add(match);
        }

        // Collapse duplicates after multi-source enrichment.
        ArrayList<Match> deduped = new ArrayList<Match>();
        for (Match candidate : out) {
            int index = findEquivalentFixture(deduped, candidate);
            if (index >= 0) {
                Match existing = deduped.get(index);
                if (candidate.live || candidate.finished
                        || (!existing.live && !existing.finished)) {
                    deduped.set(index, mergeMatch(existing, candidate));
                }
            } else {
                deduped.add(candidate);
            }
        }
        return deduped;
    }

    /** Merge a general authoritative feed, including pre/live/post states. */
    private static void mergeAuthoritativeMatches(
            ArrayList<Match> base,
            ArrayList<Match> incoming) {

        if (base == null || incoming == null) return;
        for (Match match : incoming) {
            if (match == null) continue;
            int index = findEquivalentFixture(base, match);
            if (index >= 0) {
                base.set(index, mergeMatch(base.get(index), match));
            } else {
                base.add(match);
            }
        }
    }

    /**
     * ESPN cross-league football scoreboard. Today is the important live-state
     * request; adjacent dates provide enough schedule context to attach kickoff
     * times without turning the client into a huge fixture crawler.
     */
    private static ArrayList<Match> requestEspnFootballWindow() throws Exception {
        final Calendar anchor = Calendar.getInstance();
        final ArrayList<Callable<ArrayList<Match>>> tasks =
                new ArrayList<Callable<ArrayList<Match>>>();

        for (int offset = -ESPN_DAYS_BACK; offset <= ESPN_DAYS_FORWARD; offset++) {
            final Calendar day = (Calendar) anchor.clone();
            day.add(Calendar.DAY_OF_YEAR, offset);
            final String date = new SimpleDateFormat("yyyyMMdd", Locale.US)
                    .format(day.getTime());

            tasks.add(new Callable<ArrayList<Match>>() {
                @Override
                public ArrayList<Match> call() {
                    try {
                        return requestEspnFootballDay(date);
                    } catch (Exception ignored) {
                        return new ArrayList<Match>();
                    }
                }
            });
        }

        /*
         * One wall-clock timeout for the whole window. The previous per-Future
         * timeout could multiply into a long startup delay when several requests
         * were slow at the same time.
         */
        ArrayList<Future<ArrayList<Match>>> futures =
                new ArrayList<Future<ArrayList<Match>>>(
                        SOFASCORE_EXECUTOR.invokeAll(
                                tasks,
                                ESPN_WINDOW_TIMEOUT_MS,
                                TimeUnit.MILLISECONDS
                        )
                );

        ArrayList<Match> merged = new ArrayList<Match>();
        for (Future<ArrayList<Match>> future : futures) {
            if (future == null || future.isCancelled()) continue;
            try {
                ArrayList<Match> page = future.get();
                mergeAuthoritativeMatches(merged, page);
            } catch (Exception ignored) {
            }
        }

        return merged;
    }

    private static ArrayList<Match> requestEspnFootballDay(
            String date) throws Exception {

        String url = ESPN_SOCCER_SCOREBOARD
                + "?dates=" + Uri.encode(safe(date))
                + "&limit=1000";

        JSONObject root = requestEspnJson(url);
        JSONArray events = root.optJSONArray("events");
        ArrayList<Match> result = new ArrayList<Match>();
        if (events == null) return result;

        for (int i = 0; i < events.length(); i++) {
            Match parsed = parseEspnFootballMatch(events.optJSONObject(i));
            if (parsed != null
                    && (!parsed.homeName.isEmpty() || !parsed.awayName.isEmpty())) {
                result.add(parsed);
            }
        }
        return result;
    }

    private static Match parseEspnFootballMatch(JSONObject raw) {
        if (raw == null) return null;

        JSONArray competitions = raw.optJSONArray("competitions");
        JSONObject competitionObject = competitions != null
                ? competitions.optJSONObject(0)
                : null;
        JSONArray competitors = competitionObject != null
                ? competitionObject.optJSONArray("competitors")
                : null;

        JSONObject homeCompetitor = null;
        JSONObject awayCompetitor = null;

        if (competitors != null) {
            for (int i = 0; i < competitors.length(); i++) {
                JSONObject competitor = competitors.optJSONObject(i);
                if (competitor == null) continue;
                String side = safe(competitor.optString("homeAway", ""));
                if ("home".equalsIgnoreCase(side)) homeCompetitor = competitor;
                else if ("away".equalsIgnoreCase(side)) awayCompetitor = competitor;
            }
            if (homeCompetitor == null && competitors.length() > 0) {
                homeCompetitor = competitors.optJSONObject(0);
            }
            if (awayCompetitor == null && competitors.length() > 1) {
                awayCompetitor = competitors.optJSONObject(1);
            }
        }

        JSONObject homeTeam = homeCompetitor != null
                ? homeCompetitor.optJSONObject("team")
                : null;
        JSONObject awayTeam = awayCompetitor != null
                ? awayCompetitor.optJSONObject("team")
                : null;

        String home = firstString(homeTeam,
                "displayName", "shortDisplayName", "name", "abbreviation");
        String away = firstString(awayTeam,
                "displayName", "shortDisplayName", "name", "abbreviation");
        if (home.isEmpty() && away.isEmpty()) return null;

        String homeLogo = firstString(homeTeam, "logo");
        String awayLogo = firstString(awayTeam, "logo");
        Integer homeScore = espnScore(homeCompetitor);
        Integer awayScore = espnScore(awayCompetitor);

        JSONObject statusObject = raw.optJSONObject("status");
        JSONObject typeObject = statusObject != null
                ? statusObject.optJSONObject("type")
                : null;

        String state = firstString(typeObject, "state").toLowerCase(Locale.US);
        String status = firstString(
                typeObject,
                "shortDetail", "detail", "description", "name"
        );
        boolean completed = typeObject != null
                && typeObject.optBoolean("completed", false);

        boolean live = "in".equals(state)
                || state.contains("inprogress")
                || status.toLowerCase(Locale.US).contains("half");
        boolean finished = !live && (completed || "post".equals(state));

        String progress = statusObject != null
                ? firstString(statusObject, "displayClock")
                : "";
        if (progress.isEmpty() && live) progress = status;
        progress = cleanEspnProgress(progress);

        String rawDate = firstString(raw, "date");
        long kickoff = parseTimeMillis(rawDate);

        String competition = espnCompetitionName(raw, competitionObject);
        String idValue = firstString(raw, "id");
        String id = idValue.isEmpty() ? "" : "espn:" + idValue;
        String slug = firstString(raw, "shortName", "name");
        if (slug.isEmpty()) slug = home + " vs " + away;
        slug = slugify(slug);

        return new Match(
                id,
                slug,
                "football",
                home,
                away,
                homeLogo,
                awayLogo,
                competition,
                status,
                progress,
                homeScore,
                awayScore,
                rawDate,
                kickoff,
                live,
                finished
        );
    }

    private static Integer espnScore(JSONObject competitor) {
        if (competitor == null || !competitor.has("score")) return null;
        Object value = competitor.opt("score");
        if (value == null) return null;
        try {
            String text = String.valueOf(value).trim();
            if (text.isEmpty()) return null;
            if (text.contains(".")) {
                return Integer.valueOf((int) Math.round(Double.parseDouble(text)));
            }
            return Integer.valueOf(Integer.parseInt(text));
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String cleanEspnProgress(String value) {
        String clean = safe(value);
        if (clean.isEmpty()) return clean;
        java.util.regex.Matcher minute =
                Pattern.compile("(?:^|\\s)(\\d{1,3})(?:'|′)(?:$|\\s)")
                        .matcher(clean);
        if (minute.find()) return minute.group(1);
        if (clean.matches("\\d{1,3}['′]?")) {
            return clean.replace("'", "").replace("′", "");
        }
        return clean;
    }

    private static String espnCompetitionName(
            JSONObject event,
            JSONObject competitionObject) {

        if (competitionObject != null) {
            JSONObject league = competitionObject.optJSONObject("league");
            String direct = firstString(league, "name", "displayName", "shortName");
            if (!direct.isEmpty()) return direct;
        }

        JSONObject season = event != null ? event.optJSONObject("season") : null;
        String slug = firstString(season, "slug").toLowerCase(Locale.US);
        if (slug.contains("english-premier-league")) return "Premier League";
        if (slug.contains("spanish-laliga") || slug.contains("la-liga")) return "LaLiga";
        if (slug.contains("italian-serie-a")) return "Serie A";
        if (slug.contains("german-bundesliga")) return "Bundesliga";
        if (slug.contains("french-ligue-1")) return "Ligue 1";
        if (slug.contains("major-league-soccer")) return "MLS";
        if (slug.contains("saudi-pro-league")) return "Saudi Pro League";
        if (slug.contains("uefa-champions-league")) return "UEFA Champions League";
        if (slug.contains("uefa-europa-league")) return "UEFA Europa League";
        if (slug.contains("english-league-championship")
                || slug.contains("english-championship")) return "EFL Championship";
        if (slug.contains("portuguese-primeira-liga")
                || slug.contains("liga-portugal")) return "Liga Portugal";
        if (slug.contains("dutch-eredivisie")) return "Eredivisie";
        if (slug.contains("turkish-super-lig")) return "Turkish Süper Lig";
        if (slug.contains("mexican-liga-bbva-mx") || slug.contains("liga-mx")) return "Liga MX";
        if (slug.contains("brazilian-serie-a")) return "Brasileirão";

        if (!slug.isEmpty()) {
            String generic = slug.replaceFirst("^\\d{4}(?:-\\d{2,4})?-", "")
                    .replace('-', ' ')
                    .trim();
            if (!generic.isEmpty()) return titleCaseWords(generic);
        }
        return "";
    }

    private static String titleCaseWords(String value) {
        String[] parts = safe(value).split("\\s+");
        StringBuilder out = new StringBuilder();
        for (String part : parts) {
            if (part.isEmpty()) continue;
            if (out.length() > 0) out.append(' ');
            out.append(Character.toUpperCase(part.charAt(0)));
            if (part.length() > 1) out.append(part.substring(1));
        }
        return out.toString();
    }

    private static JSONObject requestEspnJson(String requestUrl)
            throws Exception {

        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(requestUrl).openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("Accept", "application/json, text/plain, */*");
            connection.setRequestProperty("Accept-Language", "en-US,en;q=0.9");
            connection.setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 "
                            + "(KHTML, like Gecko) Chrome/122.0.0.0 Mobile Safari/537.36"
            );

            int code = connection.getResponseCode();
            InputStream input = code >= 200 && code < 300
                    ? connection.getInputStream()
                    : connection.getErrorStream();
            String body = readBody(input);
            if (code < 200 || code >= 300) {
                throw new Exception("ESPN HTTP " + code);
            }
            if (body.trim().isEmpty()) {
                throw new Exception("ESPN returned an empty response");
            }
            return new JSONObject(body);
        } finally {
            if (connection != null) connection.disconnect();
        }
    }


    /**
     * Loads a short date window from Sofascore in parallel. This is deliberately
     * bounded so a slow secondary source cannot hold the Live page indefinitely.
     */
    private static ArrayList<Match> requestSofaScoreScheduleWindow(
            final String sport) throws Exception {

        final ArrayList<Callable<ArrayList<Match>>> tasks =
                new ArrayList<Callable<ArrayList<Match>>>();

        Calendar day = Calendar.getInstance();
        day.add(Calendar.DAY_OF_YEAR, -SOFASCORE_DAYS_BACK);

        final int count =
                SOFASCORE_DAYS_BACK + SOFASCORE_DAYS_FORWARD + 1;

        for (int i = 0; i < count; i++) {
            final String date = new SimpleDateFormat(
                    "yyyy-MM-dd",
                    Locale.US
            ).format(day.getTime());

            tasks.add(new Callable<ArrayList<Match>>() {
                @Override
                public ArrayList<Match> call() {
                    try {
                        return requestSofaScoreDay(sport, date);
                    } catch (Exception ignored) {
                        return new ArrayList<Match>();
                    }
                }
            });

            day.add(Calendar.DAY_OF_YEAR, 1);
        }

        ArrayList<Match> merged = new ArrayList<Match>();
        ArrayList<Future<ArrayList<Match>>> futures =
                new ArrayList<Future<ArrayList<Match>>>(
                        SOFASCORE_EXECUTOR.invokeAll(
                                tasks,
                                SOFASCORE_WINDOW_TIMEOUT_MS,
                                TimeUnit.MILLISECONDS
                        )
                );

        for (Future<ArrayList<Match>> future : futures) {
            if (future == null || future.isCancelled()) continue;
            try {
                ArrayList<Match> page = future.get();
                if (page != null) merged.addAll(page);
            } catch (Exception ignored) {
            }
        }

        return merged;
    }

    /**
     * SofaScore's global live feed is the fastest way to correct stale/TBA rows.
     * It is matched back to StremVerse by team identity in LiveSportsDirectory.
     */
    private static ArrayList<Match> requestSofaScoreLiveEvents(
            String sport) throws Exception {

        String url = SOFASCORE_API_ROOT
                + "/sport/"
                + Uri.encode(safe(sport))
                + "/events/live";

        JSONObject root = requestSofaScoreJson(url);
        JSONArray events = root.optJSONArray("events");
        ArrayList<Match> result = new ArrayList<Match>();

        if (events == null) return result;

        for (int i = 0; i < events.length(); i++) {
            Match parsed = parseSofaScoreMatch(
                    events.optJSONObject(i),
                    sport
            );
            if (parsed != null && parsed.live) {
                result.add(parsed);
            }
        }

        return result;
    }

    private static ArrayList<Match> requestSofaScoreDay(
            String sport,
            String date) throws Exception {

        String url = SOFASCORE_SCHEDULE_ROOT
                + Uri.encode(safe(sport))
                + "/scheduled-events/"
                + Uri.encode(safe(date));

        JSONObject root = requestSofaScoreJson(url);
        JSONArray events = root.optJSONArray("events");
        ArrayList<Match> result = new ArrayList<Match>();

        if (events == null) return result;

        for (int i = 0; i < events.length(); i++) {
            JSONObject raw = events.optJSONObject(i);
            Match parsed = parseSofaScoreMatch(raw, sport);
            if (parsed != null
                    && (!parsed.homeName.isEmpty() || !parsed.awayName.isEmpty())) {
                result.add(parsed);
            }
        }

        return result;
    }

    private static Match parseSofaScoreMatch(JSONObject raw, String sport) {
        if (raw == null) return null;

        JSONObject homeObject = raw.optJSONObject("homeTeam");
        JSONObject awayObject = raw.optJSONObject("awayTeam");
        JSONObject tournament = raw.optJSONObject("tournament");
        JSONObject uniqueTournament = tournament != null
                ? tournament.optJSONObject("uniqueTournament")
                : null;
        JSONObject statusObject = raw.optJSONObject("status");

        String home = homeObject != null
                ? firstString(homeObject, "name", "shortName", "nameCode")
                : "";
        String away = awayObject != null
                ? firstString(awayObject, "name", "shortName", "nameCode")
                : "";

        String competition = uniqueTournament != null
                ? firstString(uniqueTournament, "name")
                : "";
        if (competition.isEmpty() && tournament != null) {
            competition = firstString(tournament, "name", "slug");
        }

        String status = statusObject != null
                ? firstString(statusObject, "type", "description")
                : "";
        String progress = sofaLiveProgress(raw, sport, statusObject);

        long startSeconds = raw.optLong("startTimestamp", 0L);
        long kickoff = normalizeEpochMillis(startSeconds);

        JSONObject homeScoreObject = raw.optJSONObject("homeScore");
        JSONObject awayScoreObject = raw.optJSONObject("awayScore");
        Integer homeScore = sofaScoreValue(homeScoreObject);
        Integer awayScore = sofaScoreValue(awayScoreObject);

        String lower = status.toLowerCase(Locale.US);
        boolean live = lower.contains("inprogress")
                || lower.contains("in progress")
                || lower.equals("live")
                || lower.contains("halftime")
                || lower.contains("half time");
        boolean finished = !live && (
                lower.contains("finished")
                        || lower.equals("ft")
                        || lower.contains("afterextra")
                        || lower.contains("afterpenalties")
        );

        long rawId = raw.optLong("id", 0L);
        String id = rawId > 0L ? "sofa:" + rawId : "";
        String slug = firstString(raw, "slug");
        if (slug.isEmpty()) slug = slugify(home + "-vs-" + away);

        String homeLogo = sofaTeamLogo(homeObject);
        String awayLogo = sofaTeamLogo(awayObject);

        return new Match(
                id,
                slug,
                safe(sport),
                home,
                away,
                homeLogo,
                awayLogo,
                competition,
                status,
                progress,
                homeScore,
                awayScore,
                kickoff > 0L ? String.valueOf(kickoff) : "",
                kickoff,
                live,
                finished
        );
    }

    /**
     * Converts SofaScore's period clock anchor into a friendly football minute.
     * This is intentionally best-effort.  If the period cannot be inferred we
     * return the provider's status description instead of inventing a minute.
     */
    private static String sofaLiveProgress(
            JSONObject raw,
            String sport,
            JSONObject statusObject) {

        String description = statusObject != null
                ? firstString(statusObject, "description", "type")
                : "";
        String lower = description.toLowerCase(Locale.US);

        if (lower.contains("half time") || lower.contains("halftime")) {
            return "HT";
        }

        if (!"football".equalsIgnoreCase(safe(sport))) {
            return description;
        }

        JSONObject time = raw != null ? raw.optJSONObject("time") : null;
        if (time == null) return description;

        long start = time.optLong("currentPeriodStartTimestamp", 0L);
        if (start <= 0L) return description;

        long nowSeconds = System.currentTimeMillis() / 1000L;
        long elapsedSeconds = Math.max(0L, nowSeconds - start);
        int elapsedMinutes = (int) Math.max(0L, elapsedSeconds / 60L);

        int base = 0;
        if (lower.contains("2nd")
                || lower.contains("second half")
                || lower.contains("2nd half")) {
            base = 45;
        } else if (lower.contains("extra time second")
                || lower.contains("2nd extra")) {
            base = 105;
        } else if (lower.contains("extra time")
                || lower.contains("1st extra")) {
            base = 90;
        } else if (!(lower.contains("1st")
                || lower.contains("first half")
                || lower.contains("in progress")
                || lower.contains("inprogress")
                || lower.equals("live"))) {
            return description;
        }

        int minute = base + elapsedMinutes + 1;
        if (minute < 1 || minute > 130) return description;
        return String.valueOf(minute);
    }

    private static Integer sofaScoreValue(JSONObject score) {
        if (score == null) return null;
        String[] keys = {"current", "display", "normaltime", "period1", "period2"};
        for (String key : keys) {
            if (!score.has(key)) continue;
            Object value = score.opt(key);
            if (value instanceof Number) {
                return Integer.valueOf(((Number) value).intValue());
            }
            try {
                String text = String.valueOf(value).trim();
                if (!text.isEmpty()) return Integer.valueOf(Integer.parseInt(text));
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    private static String sofaTeamLogo(JSONObject team) {
        if (team == null) return "";
        long id = team.optLong("id", 0L);
        if (id <= 0L) return "";
        return SOFASCORE_TEAM_IMAGE_ROOT + id + "/image";
    }

    /** Merge schedule metadata without duplicating the same fixture. */
    private static void mergeScheduleMatches(
            ArrayList<Match> base,
            ArrayList<Match> schedule) {

        if (base == null || schedule == null || schedule.isEmpty()) return;

        for (Match extra : schedule) {
            if (extra == null) continue;

            int index = findEquivalentFixture(base, extra);
            if (index >= 0) {
                Match current = base.get(index);
                // Sofascore is used for schedule richness; retain a confirmed
                // SportScore live/final state when it is already stronger.
                Match merged = mergeMatch(current, extra);
                if (current != null && (current.live || current.finished)) {
                    merged = new Match(
                            merged.id, merged.slug, merged.sport,
                            merged.homeName, merged.awayName,
                            merged.homeLogo, merged.awayLogo,
                            merged.competition,
                            current.status, current.progress,
                            current.homeScore != null ? current.homeScore : merged.homeScore,
                            current.awayScore != null ? current.awayScore : merged.awayScore,
                            merged.rawTime, merged.kickoffMillis,
                            current.live, current.finished
                    );
                }
                base.set(index, merged);
            } else {
                base.add(extra);
            }
        }
    }

    /**
     * Live feed state is authoritative for score/status.  Team-pair matching is
     * deliberately independent of kickoffMillis so a StremVerse/SportScore row
     * stuck at TIME TBA can still become LIVE immediately.
     */
    private static void mergeAuthoritativeLiveMatches(
            ArrayList<Match> base,
            ArrayList<Match> liveMatches) {

        if (base == null || liveMatches == null || liveMatches.isEmpty()) return;

        for (Match live : liveMatches) {
            if (live == null) continue;

            int index = findEquivalentFixture(base, live);
            if (index >= 0) {
                Match current = base.get(index);
                base.set(index, mergeMatch(current, live));
            } else {
                base.add(live);
            }
        }
    }

    private static int findEquivalentFixture(ArrayList<Match> list, Match wanted) {
        if (list == null || wanted == null) return -1;

        String wantedHome = normalizeTeamIdentity(wanted.homeName);
        String wantedAway = normalizeTeamIdentity(wanted.awayName);

        for (int i = 0; i < list.size(); i++) {
            Match item = list.get(i);
            if (item == null) continue;

            String home = normalizeTeamIdentity(item.homeName);
            String away = normalizeTeamIdentity(item.awayName);

            boolean direct = sameTeamIdentity(home, wantedHome)
                    && sameTeamIdentity(away, wantedAway);
            boolean reversed = sameTeamIdentity(home, wantedAway)
                    && sameTeamIdentity(away, wantedHome);

            if (direct || reversed) {
                // Do not merge two fixtures many days apart when both times exist.
                if (item.kickoffMillis > 0L && wanted.kickoffMillis > 0L) {
                    long delta = Math.abs(item.kickoffMillis - wanted.kickoffMillis);
                    if (delta > 36L * 60L * 60L * 1000L) continue;
                }
                return i;
            }
        }

        return -1;
    }

    private static boolean sameTeamIdentity(String a, String b) {
        if (a.isEmpty() || b.isEmpty()) return false;
        if (a.equals(b)) return true;
        return a.length() >= 5 && b.length() >= 5
                && (a.contains(b) || b.contains(a));
    }

    private static String normalizeTeamIdentity(String value) {
        String clean = safe(value).toLowerCase(Locale.US)
                .replace("&", " and ")
                .replaceAll("[^a-z0-9]+", " ")
                .trim();

        clean = clean.replaceAll("\\bfootball\\s+club\\b", " ");
        clean = clean.replaceAll("\\b(fc|afc|cf|sc)\\b", " ");

        return clean.replaceAll("\\s+", " ").trim();
    }


    /**
     * Manual high-confidence refresh for one visible fixture.
     * Used when the viewer taps a row whose status has not advanced.
     */
    public static void loadMatchDetail(
            final Match reference,
            final MatchCallback callback) {

        if (reference == null || safe(reference.sport).isEmpty()) {
            postMatchError(callback, "This fixture does not include enough data to refresh.");
            return;
        }

        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                Exception lastError = null;

                if ("football".equalsIgnoreCase(reference.sport)) {
                    try {
                        Match espn = findEspnFootballFixtureForReference(reference);
                        if (espn != null) {
                            postMatchSuccess(callback, mergeMatch(reference, espn));
                            return;
                        }
                    } catch (Exception error) {
                        lastError = error;
                    }
                }

                try {
                    Match sofa = findSofaScoreFixtureForReference(reference);
                    if (sofa != null) {
                        postMatchSuccess(callback, mergeMatch(reference, sofa));
                        return;
                    }
                } catch (Exception error) {
                    if (lastError == null) lastError = error;
                }

                if (!safe(reference.slug).isEmpty()) {
                    try {
                        Match detail = requestMatchDetail(reference.sport, reference.slug);
                        if (detail != null) {
                            postMatchSuccess(callback, mergeMatch(reference, detail));
                            return;
                        }
                    } catch (Exception error) {
                        if (lastError == null) lastError = error;
                    }
                }

                postMatchError(
                        callback,
                        cleanError(lastError, "Unable to refresh this fixture.")
                );
            }
        });
    }

    private static Match findEspnFootballFixtureForReference(
            Match reference) throws Exception {

        ArrayList<Match> matches = requestEspnFootballWindow();
        int index = findEquivalentFixture(matches, reference);
        return index >= 0 ? matches.get(index) : null;
    }


    /**
     * Direct team-name fallback used by manual refresh.  No kickoff timestamp is
     * required.  Live events are checked first, then the short schedule window.
     */
    private static Match findSofaScoreFixtureForReference(
            Match reference) throws Exception {

        if (reference == null) return null;

        ArrayList<Match> live = requestSofaScoreLiveEvents(reference.sport);
        int index = findEquivalentFixture(live, reference);
        if (index >= 0) return live.get(index);

        ArrayList<Match> schedule = requestSofaScoreScheduleWindow(reference.sport);
        index = findEquivalentFixture(schedule, reference);
        return index >= 0 ? schedule.get(index) : null;
    }

    private static ArrayList<Match> enrichDueMatches(
            ArrayList<Match> matches,
            String sport) {

        if (matches == null || matches.isEmpty()) {
            return matches != null
                    ? matches
                    : new ArrayList<Match>();
        }

        final long now = System.currentTimeMillis();
        ArrayList<Integer> due = new ArrayList<Integer>();

        for (int i = 0; i < matches.size(); i++) {
            Match match = matches.get(i);
            if (match == null) continue;
            if (match.live || match.finished) continue;
            if (safe(match.slug).isEmpty()) continue;

            /*
             * Missing kickoff is not a reason to skip enrichment.  Those are the
             * exact rows that used to remain TIME TBA forever.
             */
            if (match.kickoffMillis <= 0L) {
                due.add(Integer.valueOf(i));
                continue;
            }

            long delta = now - match.kickoffMillis;

            if (delta >= -STATUS_PROBE_EARLY_MS
                    && delta <= STATUS_PROBE_LATE_MS) {
                due.add(Integer.valueOf(i));
            }
        }

        Collections.sort(
                due,
                new Comparator<Integer>() {
                    @Override
                    public int compare(Integer a, Integer b) {
                        Match left = matches.get(a.intValue());
                        Match right = matches.get(b.intValue());

                        long leftDistance = left.kickoffMillis > 0L
                                ? Math.abs(now - left.kickoffMillis)
                                : -1L;
                        long rightDistance = right.kickoffMillis > 0L
                                ? Math.abs(now - right.kickoffMillis)
                                : -1L;

                        // Unknown-time rows get probed first.
                        if (leftDistance < 0L && rightDistance >= 0L) return -1;
                        if (rightDistance < 0L && leftDistance >= 0L) return 1;

                        return Long.compare(leftDistance, rightDistance);
                    }
                }
        );

        int probes = Math.min(
                MAX_DETAIL_PROBES,
                due.size()
        );

        for (int i = 0; i < probes; i++) {
            int index = due.get(i).intValue();
            Match base = matches.get(index);

            try {
                Match detail = requestMatchDetail(
                        sport,
                        base.slug
                );

                if (detail != null) {
                    matches.set(
                            index,
                            mergeMatch(base, detail)
                    );
                }

            } catch (Exception ignored) {
                /*
                 * Keep the list row. LiveTvActivity will show STATUS CHECK /
                 * RESULT PENDING instead of falsely keeping the kickoff time.
                 */
            }
        }

        return matches;
    }


    private static Match requestMatchDetail(
            String sport,
            String slug) throws Exception {

        Uri uri = Uri.parse(DETAIL_URL)
                .buildUpon()
                .appendQueryParameter(
                        "sport",
                        safe(sport)
                )
                .appendQueryParameter(
                        "slug",
                        safe(slug)
                )
                .appendQueryParameter(
                        "src",
                        "streamix-android"
                )
                .build();

        JSONObject root =
                requestJson(uri.toString());

        JSONObject raw = firstObject(
                root,
                "match",
                "data",
                "event"
        );

        if (raw == null) {
            raw = root;
        }

        return parseMatch(
                raw,
                safe(sport)
        );
    }


    private static Match mergeMatch(
            Match base,
            Match detail) {

        if (base == null) return detail;
        if (detail == null) return base;

        String status =
                !safe(detail.status).isEmpty()
                        ? detail.status
                        : base.status;

        String progress =
                !safe(detail.progress).isEmpty()
                        ? detail.progress
                        : base.progress;

        Integer homeScore =
                detail.homeScore != null
                        ? detail.homeScore
                        : base.homeScore;

        Integer awayScore =
                detail.awayScore != null
                        ? detail.awayScore
                        : base.awayScore;

        /*
         * Prefer a detail endpoint's explicit live/final state. If it still
         * says scheduled we keep that state rather than fabricating LIVE.
         */
        boolean detailHasState =
                detail.live
                        || detail.finished
                        || isExplicitState(detail.status);

        boolean live =
                detailHasState
                        ? detail.live
                        : base.live;

        boolean finished =
                detailHasState
                        ? detail.finished
                        : base.finished;

        return new Match(
                !safe(detail.id).isEmpty()
                        ? detail.id
                        : base.id,
                !safe(detail.slug).isEmpty()
                        ? detail.slug
                        : base.slug,
                !safe(detail.sport).isEmpty()
                        ? detail.sport
                        : base.sport,
                !safe(detail.homeName).isEmpty()
                        ? detail.homeName
                        : base.homeName,
                !safe(detail.awayName).isEmpty()
                        ? detail.awayName
                        : base.awayName,
                !safe(detail.homeLogo).isEmpty()
                        ? detail.homeLogo
                        : base.homeLogo,
                !safe(detail.awayLogo).isEmpty()
                        ? detail.awayLogo
                        : base.awayLogo,
                !safe(detail.competition).isEmpty()
                        ? detail.competition
                        : base.competition,
                status,
                progress,
                homeScore,
                awayScore,
                !safe(detail.rawTime).isEmpty()
                        ? detail.rawTime
                        : base.rawTime,
                detail.kickoffMillis > 0L
                        ? detail.kickoffMillis
                        : base.kickoffMillis,
                live,
                finished
        );
    }


    private static boolean isExplicitState(String status) {
        String lower =
                safe(status)
                        .toLowerCase(Locale.US);

        if (lower.isEmpty()) return false;

        return lower.equals("live")
                || lower.equals("finished")
                || lower.equals("ft")
                || lower.equals("final")
                || lower.equals("1h")
                || lower.equals("2h")
                || lower.equals("ht")
                || lower.contains("in progress")
                || lower.contains("in_progress")
                || lower.contains("in play")
                || lower.contains("in_play")
                || lower.contains("playing")
                || lower.contains("half time")
                || lower.contains("full time")
                || lower.contains("ended")
                || lower.contains("complete");
    }


    private static Match parseMatch(JSONObject raw, String sport) {
        if (raw == null) return null;

        JSONObject homeObject = firstObject(
                raw,
                "homeTeam",
                "home_team",
                "home"
        );

        JSONObject awayObject = firstObject(
                raw,
                "awayTeam",
                "away_team",
                "away"
        );

        String home = firstString(
                raw,
                "home",
                "home_name",
                "homeName",
                "home_team_name",
                "homeTeamName"
        );

        if (home.isEmpty() && homeObject != null) {
            home = firstString(
                    homeObject,
                    "name",
                    "title",
                    "team",
                    "strTeam"
            );
        }

        String away = firstString(
                raw,
                "away",
                "away_name",
                "awayName",
                "away_team_name",
                "awayTeamName"
        );

        if (away.isEmpty() && awayObject != null) {
            away = firstString(
                    awayObject,
                    "name",
                    "title",
                    "team",
                    "strTeam"
            );
        }

        String homeLogo = firstString(
                raw,
                "home_logo",
                "homeLogo",
                "home_logo_url",
                "homeLogoUrl",
                "home_badge",
                "homeBadge",
                "home_team_logo"
        );

        if (homeLogo.isEmpty() && homeObject != null) {
            homeLogo = firstString(
                    homeObject,
                    "logo",
                    "logo_url",
                    "badge",
                    "image",
                    "strBadge"
            );
        }

        String awayLogo = firstString(
                raw,
                "away_logo",
                "awayLogo",
                "away_logo_url",
                "awayLogoUrl",
                "away_badge",
                "awayBadge",
                "away_team_logo"
        );

        if (awayLogo.isEmpty() && awayObject != null) {
            awayLogo = firstString(
                    awayObject,
                    "logo",
                    "logo_url",
                    "badge",
                    "image",
                    "strBadge"
            );
        }

        Integer homeScore = firstNullableInt(
                raw,
                "home_score",
                "homeScore",
                "score_home",
                "scoreHome",
                "intHomeScore"
        );

        Integer awayScore = firstNullableInt(
                raw,
                "away_score",
                "awayScore",
                "score_away",
                "scoreAway",
                "intAwayScore"
        );

        if (homeScore == null || awayScore == null) {
            String scoreText = firstString(raw, "score", "result", "scores");
            Matcher matcher = SCORE_PATTERN.matcher(scoreText);
            if (matcher.find()) {
                try {
                    homeScore = Integer.valueOf(Integer.parseInt(matcher.group(1)));
                    awayScore = Integer.valueOf(Integer.parseInt(matcher.group(2)));
                } catch (Exception ignored) {
                }
            }
        }

        String competition = firstString(
                raw,
                "competition",
                "league",
                "tournament",
                "competition_name",
                "competitionName",
                "league_name",
                "leagueName"
        );

        if (competition.isEmpty()) {
            JSONObject competitionObject = firstObject(
                    raw,
                    "competition",
                    "league",
                    "tournament"
            );

            if (competitionObject != null) {
                competition = firstString(
                        competitionObject,
                        "name",
                        "title",
                        "strLeague"
                );
            }
        }

        String status = firstString(
                raw,
                "status",
                "state",
                "match_status",
                "matchStatus",
                "status_name",
                "statusName",
                "state_name",
                "stateName",
                "short_status",
                "shortStatus",
                "status_type",
                "statusType",
                "strStatus"
        );

        String progress = firstString(
                raw,
                "progress",
                "minute",
                "clock",
                "period",
                "elapsed",
                "elapsed_time",
                "elapsedTime",
                "live_time",
                "liveTime",
                "timer",
                "strProgress"
        );

        String rawTime = firstString(
                raw,
                "time",
                "kickoff",
                "kickoff_at",
                "kickoffAt",
                "start_time",
                "startTime",
                "date",
                "timestamp"
        );

        long kickoff = parseTimeMillis(rawTime);

        boolean explicitLive = raw.optBoolean("live", false)
                || raw.optBoolean("is_live", false)
                || raw.optBoolean("isLive", false);

        String lowerStatus = status.toLowerCase(Locale.US);
        String lowerProgress = progress.toLowerCase(Locale.US);

        boolean live = explicitLive
                || lowerStatus.equals("live")
                || lowerStatus.contains("in progress")
                || lowerStatus.contains("in_progress")
                || lowerStatus.contains("in play")
                || lowerStatus.contains("in_play")
                || lowerStatus.contains("playing")
                || lowerStatus.equals("1h")
                || lowerStatus.equals("2h")
                || lowerStatus.equals("ht")
                || lowerStatus.contains("half time")
                || lowerProgress.matches(".*\\b\\d{1,3}('?| min)?\\b.*");

        boolean finished = !live && (
                lowerStatus.equals("finished")
                        || lowerStatus.equals("ft")
                        || lowerStatus.equals("final")
                        || lowerStatus.contains("full time")
                        || lowerStatus.contains("ended")
                        || lowerStatus.contains("complete")
        );

        String id = firstString(
                raw,
                "id",
                "match_id",
                "matchId",
                "idEvent"
        );

        String slug = firstString(
                raw,
                "slug",
                "match_slug",
                "matchSlug"
        );

        if (slug.isEmpty()) {
            slug = slugify(home + "-vs-" + away);
        }

        return new Match(
                id,
                slug,
                sport,
                home,
                away,
                homeLogo,
                awayLogo,
                competition,
                status,
                progress,
                homeScore,
                awayScore,
                rawTime,
                kickoff,
                live,
                finished
        );
    }

    private static JSONObject firstObject(JSONObject object, String... keys) {
        if (object == null || keys == null) return null;

        for (String key : keys) {
            if (key == null) continue;
            Object value = object.opt(key);
            if (value instanceof JSONObject) {
                return (JSONObject) value;
            }
        }

        return null;
    }

    private static String firstString(JSONObject object, String... keys) {
        if (object == null || keys == null) return "";

        for (String key : keys) {
            if (key == null) continue;
            Object value = object.opt(key);
            if (value == null || value == JSONObject.NULL) continue;
            if (value instanceof JSONObject || value instanceof JSONArray) continue;

            String text = String.valueOf(value).trim();
            if (!text.isEmpty() && !"null".equalsIgnoreCase(text)) {
                return text;
            }
        }

        return "";
    }

    private static Integer firstNullableInt(JSONObject object, String... keys) {
        if (object == null || keys == null) return null;

        for (String key : keys) {
            if (key == null || !object.has(key)) continue;

            Object value = object.opt(key);
            if (value == null || value == JSONObject.NULL) continue;

            if (value instanceof Number) {
                return Integer.valueOf(((Number) value).intValue());
            }

            String text = String.valueOf(value).trim();
            if (text.isEmpty() || "null".equalsIgnoreCase(text)) continue;

            try {
                return Integer.valueOf(Integer.parseInt(text));
            } catch (Exception ignored) {
            }
        }

        return null;
    }

    private static long parseTimeMillis(String value) {
        String clean = safe(value).trim();
        if (clean.isEmpty()) return 0L;

        if (clean.matches("\\d{10,13}")) {
            try {
                long number = Long.parseLong(clean);
                return clean.length() <= 10 ? number * 1000L : number;
            } catch (Exception ignored) {
            }
        }

        String[] patterns = {
                "yyyy-MM-dd'T'HH:mm:ssXXX",
                "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
                "yyyy-MM-dd'T'HH:mm:ssZ",
                "yyyy-MM-dd'T'HH:mm:ss.SSSZ",
                "yyyy-MM-dd HH:mm:ssXXX",
                "yyyy-MM-dd HH:mm:ss",
                "yyyy-MM-dd'T'HH:mmXXX",
                "yyyy-MM-dd'T'HH:mm:ss"
        };

        for (String pattern : patterns) {
            try {
                SimpleDateFormat format = new SimpleDateFormat(pattern, Locale.US);
                format.setLenient(false);

                if (!pattern.contains("XXX") && !pattern.endsWith("Z")) {
                    format.setTimeZone(TimeZone.getTimeZone("UTC"));
                }

                Date parsed = format.parse(clean);
                if (parsed != null) return parsed.getTime();

            } catch (ParseException ignored) {
            }
        }

        return 0L;
    }

    /**
     * SofaScore's api.sofascore.com endpoint is more reliable with a normal
     * browser-style user agent than the Streamix service user agent.
     */
    private static JSONObject requestSofaScoreJson(String requestUrl)
            throws Exception {

        HttpURLConnection connection = null;

        try {
            connection = (HttpURLConnection)
                    new URL(requestUrl).openConnection();

            connection.setRequestMethod("GET");
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("Accept", "application/json, text/plain, */*");
            connection.setRequestProperty("Accept-Language", "en-US,en;q=0.9");
            connection.setRequestProperty("Referer", "https://www.sofascore.com/");
            connection.setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 "
                            + "(KHTML, like Gecko) Chrome/122.0.0.0 Mobile Safari/537.36"
            );

            int code = connection.getResponseCode();
            InputStream input = code >= 200 && code < 300
                    ? connection.getInputStream()
                    : connection.getErrorStream();

            String body = readBody(input);

            if (code < 200 || code >= 300) {
                throw new Exception("SofaScore HTTP " + code);
            }
            if (body.trim().isEmpty()) {
                throw new Exception("SofaScore returned an empty response");
            }

            return new JSONObject(body);

        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static JSONObject requestJson(String requestUrl)
            throws Exception {

        HttpURLConnection connection = null;

        try {
            connection = (HttpURLConnection)
                    new URL(requestUrl).openConnection();

            connection.setRequestMethod("GET");
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty(
                    "User-Agent",
                    "Streamix-Android/LiveScores (+https://streamix-app.online)"
            );

            int code = connection.getResponseCode();
            InputStream input = code >= 200 && code < 300
                    ? connection.getInputStream()
                    : connection.getErrorStream();

            String body = readBody(input);

            if (code < 200 || code >= 300) {
                throw new Exception("HTTP " + code);
            }

            if (body.trim().isEmpty()) {
                throw new Exception("Empty response");
            }

            return new JSONObject(body);

        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static String readBody(InputStream input) throws Exception {
        if (input == null) return "";

        BufferedReader reader = new BufferedReader(
                new InputStreamReader(input, "UTF-8")
        );

        StringBuilder body = new StringBuilder();
        char[] buffer = new char[4096];
        int total = 0;
        int read;

        try {
            while ((read = reader.read(buffer)) >= 0) {
                total += read;
                if (total > MAX_RESPONSE_CHARS) {
                    throw new Exception("Response too large");
                }
                body.append(buffer, 0, read);
            }
        } finally {
            try {
                reader.close();
            } catch (Exception ignored) {
            }
        }

        return body.toString();
    }

    private static void postSuccess(
            final Callback callback,
            final ArrayList<Match> matches) {

        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (callback != null) {
                    callback.onSuccess(
                            matches != null
                                    ? matches
                                    : new ArrayList<Match>()
                    );
                }
            }
        });
    }

    private static void postError(
            final Callback callback,
            final String message) {

        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (callback != null) {
                    callback.onError(safe(message));
                }
            }
        });
    }


    private static void postMatchSuccess(
            final MatchCallback callback,
            final Match match) {

        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (callback != null) {
                    callback.onSuccess(match);
                }
            }
        });
    }


    private static void postMatchError(
            final MatchCallback callback,
            final String message) {

        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (callback != null) {
                    callback.onError(safe(message));
                }
            }
        });
    }


    private static String cleanError(Throwable error, String fallback) {
        if (error == null) return fallback;
        String message = error.getMessage();
        if (message == null || message.trim().isEmpty()) return fallback;
        return message.trim();
    }

    private static String slugify(String value) {
        String text = safe(value).toLowerCase(Locale.US);
        text = text.replaceAll("[^a-z0-9]+", "-");
        text = text.replaceAll("^-+|-+$", "");
        return text;
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }
}
