package com.vesoft.nebula.ogm.examples.movies;

import com.vesoft.nebula.orm.annotation.Id;
import com.vesoft.nebula.orm.annotation.NodeEntity;
import com.vesoft.nebula.orm.annotation.Relationship;
import java.util.ArrayList;
import java.util.List;

@NodeEntity
public class Movie {
    @Id
    private long id;
    private String title;
    private int released;
    private String tagline;

    @Relationship(direction = Relationship.Direction.INCOMING)
    private List<ActingCredit> cast = new ArrayList<>();

    public Movie() {
    }

    public Movie(long id, String title, int released) {
        this.id = id;
        this.title = title;
        this.released = released;
    }

    public long getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public int getReleased() {
        return released;
    }

    public String getTagline() {
        return tagline;
    }

    public void setTagline(String tagline) {
        this.tagline = tagline;
    }

    public List<ActingCredit> getCast() {
        return cast;
    }
}
