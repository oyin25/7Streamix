package org.mayweb.streamix;

public class Episode {

    public int id;
    public int episodeNumber;
    public int seasonNumber;

    public String name = "";
    public String overview = "";
    public String airDate = "";

    public int runtime;

    public double voteAverage;
    public int voteCount;

    public String stillPath = "";
    public String stillUrl = "";

    public String episodeType = "";

    public Episode() {
    }

    public String getEpisodeLabel() {
        return "Episode " + episodeNumber;
    }

    public String getRuntimeText() {
        if (runtime <= 0) {
            return "";
        }

        if (runtime < 60) {
            return runtime + "m";
        }

        int hours = runtime / 60;
        int minutes = runtime % 60;

        if (minutes == 0) {
            return hours + "h";
        }

        return hours + "h " + minutes + "m";
    }
}