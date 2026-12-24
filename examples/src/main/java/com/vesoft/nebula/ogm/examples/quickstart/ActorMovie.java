package com.vesoft.nebula.ogm.examples.quickstart;

/** A row in the Actor/Movie batch insert example. */
public class ActorMovie {
    private final long actorId;
    private final long movieId;
    private final String movieName;

    public ActorMovie(long actorId, long movieId, String movieName) {
        this.actorId = actorId;
        this.movieId = movieId;
        this.movieName = movieName;
    }

    public long getActorId() {
        return actorId;
    }

    public long getMovieId() {
        return movieId;
    }

    public String getMovieName() {
        return movieName;
    }
}
