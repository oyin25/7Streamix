package org.mayweb.streamix;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * One ordering for the Continue Watching rail, used by every paint.
 *
 * WHY: the rail used to be painted from three differently ordered sources
 * (the local store sorted by a local timestamp, the same list again, then the
 * merged server list). Rows saved from the server got the time of the first
 * save, so the local paint showed them in a different order than the server,
 * and the merge then reshuffled the rail: it looked like two different lists.
 *
 * RULE (identical for local paints, merged paints and the TV "Play Next" row):
 *   1. rows with unsynced local progress, newest first
 *   2. rows the local store has but the last server order does not know yet
 *      (just synced), newest first
 *   3. everything else in the order the server last returned it
 *
 * After every successful server refresh, saveOrder() remembers the order that
 * was actually shown, so the next local paint reproduces it.
 */
public final class ContinueWatchingOrder {

    private static final String PREFS = "StreamixCwOrder";
    private static final int MAX_KEYS = 40;

    private ContinueWatchingOrder() {
    }

    public static String identity(ContinueWatchingItem item) {
        if (item == null) {
            return "";
        }

        if (item.isEpisode()) {
            return "tv:" + item.mediaId
                    + ":s" + item.seasonNumber
                    + ":e" + item.episodeNumber;
        }

        return ("tv".equalsIgnoreCase(item.mediaType) ? "tv:" : "movie:")
                + item.mediaId;
    }

    private static String scopeKey(Context context) {
        return "order_u" + StreamixSession.getUserId(context)
                + "_p" + StreamixSession.getSelectedProfileId(context);
    }

    /** Remember the order that was just shown (call after a successful server refresh). */
    public static void saveOrder(Context context, List<ContinueWatchingItem> shown) {
        if (context == null || shown == null) {
            return;
        }

        try {
            JSONArray keys = new JSONArray();

            for (ContinueWatchingItem item : shown) {
                if (item == null || item.mediaId <= 0) {
                    continue;
                }
                if (keys.length() >= MAX_KEYS) {
                    break;
                }
                keys.put(identity(item));
            }

            context.getApplicationContext()
                    .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .putString(scopeKey(context), keys.toString())
                    .putLong(scopeKey(context) + "_at", System.currentTimeMillis())
                    .apply();
        } catch (Throwable ignored) {
        }
    }

    /** @return identity -> position of the last server order, or null if none saved yet. */
    private static Map<String, Integer> loadRank(Context context) {
        try {
            SharedPreferences prefs = context.getApplicationContext()
                    .getSharedPreferences(PREFS, Context.MODE_PRIVATE);

            String raw = prefs.getString(scopeKey(context), null);
            if (raw == null) {
                return null;
            }

            JSONArray keys = new JSONArray(raw);
            HashMap<String, Integer> rank = new HashMap<String, Integer>();

            for (int i = 0; i < keys.length(); i++) {
                rank.put(keys.getString(i), i);
            }
            return rank;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static final Comparator<ContinueWatchingItem> NEWEST_FIRST =
            new Comparator<ContinueWatchingItem>() {
                @Override
                public int compare(ContinueWatchingItem a, ContinueWatchingItem b) {
                    if (b.watchedAt > a.watchedAt) return 1;
                    if (b.watchedAt < a.watchedAt) return -1;
                    return identity(a).compareTo(identity(b));
                }
            };

    /** Sorts a list read from ContinueWatchingStore into the single display order. */
    public static ArrayList<ContinueWatchingItem> sortLocal(
            Context context,
            List<ContinueWatchingItem> items
    ) {
        ArrayList<ContinueWatchingItem> result = new ArrayList<ContinueWatchingItem>();

        if (items == null) {
            return result;
        }

        final Map<String, Integer> rank = loadRank(context);
        // Anything played after the order was saved goes ahead of it.
        final long savedAt = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getLong(scopeKey(context) + "_at", 0L);

        ArrayList<ContinueWatchingItem> dirty = new ArrayList<ContinueWatchingItem>();
        ArrayList<ContinueWatchingItem> unknown = new ArrayList<ContinueWatchingItem>();
        ArrayList<ContinueWatchingItem> known = new ArrayList<ContinueWatchingItem>();

        for (ContinueWatchingItem item : items) {
            if (item == null || item.mediaId <= 0) {
                continue;
            }

            if (item.localDirty) {
                dirty.add(item);
            } else if (rank != null && rank.containsKey(identity(item)) && item.watchedAt <= savedAt) {
                known.add(item);
            } else {
                unknown.add(item);
            }
        }

        Collections.sort(dirty, NEWEST_FIRST);
        Collections.sort(unknown, NEWEST_FIRST);

        if (rank != null) {
            Collections.sort(known, new Comparator<ContinueWatchingItem>() {
                @Override
                public int compare(ContinueWatchingItem a, ContinueWatchingItem b) {
                    return rank.get(identity(a)).compareTo(rank.get(identity(b)));
                }
            });
        }

        result.addAll(dirty);
        result.addAll(unknown);
        result.addAll(known);
        return result;
    }
}
