package org.mayweb.streamix.live;

import java.util.ArrayList;

/**
 * One row on the Sport page.
 *
 * The same match can be listed by several catalogs and several add-ons. Those
 * listings are merged into a single event that carries every {@link Ref}, so a
 * single tap can try the streams of all of them.
 */
public final class SportEvent {

    public enum State { LIVE, UPCOMING, UNKNOWN, REPLAY, CHANNEL, ENDED }

    /** A place a stream for this event can be requested from. */
    public static final class Ref {
        public final SportSource source;
        public final String type;
        public final String id;

        Ref(SportSource source, String type, String id) {
            this.source = source;
            this.type = type;
            this.id = id;
        }
    }

    /** Mutable accumulator used while merging catalog rows. */
    static final class Builder {
        String title = "";
        String league = "";
        String sport = "Other";
        String description = "";
        String poster = "";
        String background = "";
        long startMs = 0L;
        State state = State.UNKNOWN;
        int score = 0;
        int order = 0;
        final ArrayList<Ref> refs = new ArrayList<Ref>();

        boolean hasRef(SportSource source, String type, String id) {
            for (Ref ref : refs) {
                if (ref.source == source
                        && ref.type.equals(type)
                        && ref.id.equals(id)) {
                    return true;
                }
            }
            return false;
        }

        SportEvent build() {
            return new SportEvent(this);
        }
    }

    public final String key;
    public final String title;
    public final String league;
    public final String sport;
    public final String description;
    public final String poster;
    public final String background;
    public final long startMs;
    public final State state;
    public final int score;
    public final int order;
    public final ArrayList<Ref> refs;

    private SportEvent(Builder b) {
        this.title = b.title;
        this.league = b.league;
        this.sport = b.sport;
        this.description = b.description;
        this.poster = b.poster;
        this.background = b.background;
        this.startMs = b.startMs;
        this.state = b.state;
        this.score = b.score;
        this.order = b.order;
        this.refs = new ArrayList<Ref>(b.refs);

        Ref first = refs.isEmpty() ? null : refs.get(0);
        this.key = first == null
                ? title
                : first.source.key + "|" + first.type + "|" + first.id;
    }

    public boolean isLive() {
        return state == State.LIVE;
    }

    public String artwork() {
        if (!background.isEmpty()) return background;
        return poster;
    }

    public SportSource primarySource() {
        return refs.isEmpty() ? null : refs.get(0).source;
    }

    /** Names of every add-on that lists this event, in order, without duplicates. */
    public ArrayList<String> sourceNames() {
        ArrayList<String> names = new ArrayList<String>();
        for (Ref ref : refs) {
            if (!names.contains(ref.source.name)) {
                names.add(ref.source.name);
            }
        }
        return names;
    }
}
