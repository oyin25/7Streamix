package org.mayweb.streamix;

import java.util.ArrayList;
import java.util.List;

public class GenreRow {
    private final String rowTitle;
    private final List<Movie> movies;

    /** Shimmer placeholder shown while a section is still loading. */
    private boolean skeleton = false;

    /** Set on the "Top in {country}" rows so their title opens that country's See All page. */
    private String countryCode = null;
    private String countryMediaType = null;

    public GenreRow(String rowTitle, List<Movie> movies) {
        this.rowTitle = rowTitle;
        this.movies = movies;
    }

    public static GenreRow skeleton(String title) {
        GenreRow row = new GenreRow(title, new ArrayList<Movie>());
        row.skeleton = true;
        return row;
    }

    public GenreRow withCountry(String code, String mediaType) {
        this.countryCode = code;
        this.countryMediaType = mediaType;
        return this;
    }

    public String getRowTitle() {
        return rowTitle;
    }

    public List<Movie> getMovies() {
        return movies;
    }

    public boolean isSkeleton() {
        return skeleton;
    }

    public String getCountryCode() {
        return countryCode;
    }

    public String getCountryMediaType() {
        return countryMediaType;
    }
}
