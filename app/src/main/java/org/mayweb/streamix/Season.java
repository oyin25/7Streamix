package org.mayweb.streamix;

public class Season {

    public int id;
    public int seasonNumber;
    public String name = "";
    public String overview = "";
    public String airDate = "";
    public int episodeCount;
    public String posterPath = "";
    public String posterUrl = "";

    public Season() {
    }

    public String getDisplayTitle() {
        if (seasonNumber == 0) {
            return "Specials";
        }

        if (name != null && !name.trim().isEmpty()) {
            return name;
        }

        return "Season " + seasonNumber;
    }

    public String getDisplayLabel() {
        String title = getDisplayTitle();

        if (episodeCount > 0) {
            return title + " (" + episodeCount + " EP)";
        }

        return title;
    }
}