package org.mayweb.streamix;

import java.util.ArrayList;

public class SeasonDetails {

    public int tmdbId;
    public int seasonId;
    public int id;

    public int seasonNumber;

    public String name = "";
    public String overview = "";
    public String airDate = "";

    public String posterPath = "";
    public String posterUrl = "";

    public int episodeCount;

    public ArrayList<Episode> episodes =
        new ArrayList<>();

    public SeasonDetails() {
    }
}