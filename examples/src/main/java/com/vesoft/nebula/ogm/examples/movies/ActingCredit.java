package com.vesoft.nebula.ogm.examples.movies;

import com.vesoft.nebula.orm.annotation.EndNode;
import com.vesoft.nebula.orm.annotation.RelationshipEntity;
import com.vesoft.nebula.orm.annotation.StartNode;

@RelationshipEntity("ActedIn")
public class ActingCredit {
    @StartNode
    private Person actor;
    @EndNode
    private Movie movie;
    private String role;

    public ActingCredit() {
    }

    ActingCredit(Person actor, Movie movie, String role) {
        this.actor = actor;
        this.movie = movie;
        this.role = role;
    }

    public Person getActor() {
        return actor;
    }

    public Movie getMovie() {
        return movie;
    }

    public String getRole() {
        return role;
    }
}
