package com.vesoft.nebula.ogm.examples.movies;

/** Filter POJO used with {@link MovieMapper} dynamic GQL statements. */
public class MovieFilter {
    private String titleKeyword;
    private Integer minReleased;
    private Integer maxReleased;
    private String sortBy;

    public String getTitleKeyword() {
        return titleKeyword;
    }

    public MovieFilter setTitleKeyword(String titleKeyword) {
        this.titleKeyword = titleKeyword;
        return this;
    }

    public Integer getMinReleased() {
        return minReleased;
    }

    public MovieFilter setMinReleased(Integer minReleased) {
        this.minReleased = minReleased;
        return this;
    }

    public Integer getMaxReleased() {
        return maxReleased;
    }

    public MovieFilter setMaxReleased(Integer maxReleased) {
        this.maxReleased = maxReleased;
        return this;
    }

    public String getSortBy() {
        return sortBy;
    }

    public MovieFilter setSortBy(String sortBy) {
        this.sortBy = sortBy;
        return this;
    }
}
