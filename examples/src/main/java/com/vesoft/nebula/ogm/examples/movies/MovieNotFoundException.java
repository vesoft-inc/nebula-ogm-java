package com.vesoft.nebula.ogm.examples.movies;

public final class MovieNotFoundException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public MovieNotFoundException(String title) {
        super("Movie not found: " + title);
    }
}
