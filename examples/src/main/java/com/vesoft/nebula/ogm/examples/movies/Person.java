package com.vesoft.nebula.ogm.examples.movies;

import com.vesoft.nebula.orm.annotation.Id;
import com.vesoft.nebula.orm.annotation.NodeEntity;
import com.vesoft.nebula.orm.annotation.Relationship;
import java.util.ArrayList;
import java.util.List;

@NodeEntity
public class Person {
    @Id
    private long id;
    private String name;

    @Relationship
    private List<ActingCredit> credits = new ArrayList<>();

    public Person() {
    }

    public Person(long id, String name) {
        this.id = id;
        this.name = name;
    }

    public void actIn(Movie movie, String role) {
        ActingCredit credit = new ActingCredit(this, movie, role);
        credits.add(credit);
        movie.getCast().add(credit);
    }

    public long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public List<ActingCredit> getCredits() {
        return credits;
    }
}
