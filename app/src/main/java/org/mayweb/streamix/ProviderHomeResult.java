package org.mayweb.streamix;

import java.util.ArrayList;

public class ProviderHomeResult {

    public ProviderInfo provider =
        new ProviderInfo();

    public Movie hero = null;

    public String top10Title =
        "Popular Today";

    public ArrayList<Movie> top10 =
        new ArrayList<>();

    public ArrayList<GenreRow> rows =
        new ArrayList<>();

    public ProviderAttribution attribution =
        new ProviderAttribution();

    public String region = "";
}