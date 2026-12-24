package com.vesoft.nebula.ogm.examples.movies;

import com.vesoft.nebula.orm.session.Cursor;
import com.vesoft.nebula.orm.session.NebulaOgmSession;
import com.vesoft.nebula.orm.session.NebulaOgmSessionFactory;
import com.vesoft.nebula.orm.session.NodeQuery;
import com.vesoft.nebula.orm.session.NodeQuery.Comparison;
import com.vesoft.nebula.orm.session.NodeQuery.Direction;
import com.vesoft.nebula.orm.session.NodeQuery.Filter;
import com.vesoft.nebula.orm.session.Page;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public final class MovieService {
    private final NebulaOgmSessionFactory sessionFactory;

    public MovieService(NebulaOgmSessionFactory sessionFactory) {
        this.sessionFactory = Objects.requireNonNull(sessionFactory, "sessionFactory");
    }

    public Movie findMovieByTitle(String title) {
        try (NebulaOgmSession session = sessionFactory.openSession()) {
            return findMovieByTitle(session, title);
        }
    }

    public List<Movie> allMovies() {
        try (NebulaOgmSession session = sessionFactory.openSession()) {
            return session.loadAll(Movie.class);
        }
    }

    public Page<Movie> pagedMovies(int page, int size) {
        NodeQuery query = NodeQuery.builder()
                .orderBy("released", Direction.DESC)
                .orderBy("title", Direction.ASC)
                .page(page, size)
                .build();
        try (NebulaOgmSession session = sessionFactory.openSession()) {
            return session.loadPage(Movie.class, query, 1);
        }
    }

    public long countMovies() {
        try (NebulaOgmSession session = sessionFactory.openSession()) {
            return session.count(Movie.class);
        }
    }

    public List<Movie> searchMovies(MovieFilter filter) {
        try (NebulaOgmSession session = sessionFactory.openSession()) {
            return session.getMapper(MovieMapper.class).search(filter);
        }
    }

    public List<String> streamMovieTitles() {
        List<String> titles = new ArrayList<>();
        try (NebulaOgmSession session = sessionFactory.openSession();
                Cursor<String> cursor = session.getMapper(MovieMapper.class).streamTitles()) {
            for (String title : cursor) {
                titles.add(title);
            }
        }
        return titles;
    }

    public Movie updateTagline(String title, String newTagline) {
        try (NebulaOgmSession session = sessionFactory.openSession()) {
            Movie movie = findMovieByTitle(session, title);
            movie.setTagline(newTagline);
            session.save(movie, 0);
            return movie;
        }
    }

    private Movie findMovieByTitle(NebulaOgmSession session, String title) {
        Objects.requireNonNull(title, "title");
        NodeQuery query = NodeQuery.builder()
                .where(Filter.compare("title", Comparison.EQ, title))
                .page(0, 2)
                .build();
        List<Movie> matches = session.loadAll(Movie.class, query);
        if (matches.isEmpty()) {
            throw new MovieNotFoundException(title);
        }
        if (matches.size() > 1) {
            throw new IllegalStateException("More than one movie has the title: " + title);
        }
        return matches.get(0);
    }
}
