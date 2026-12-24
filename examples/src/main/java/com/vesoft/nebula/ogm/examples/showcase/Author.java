package com.vesoft.nebula.ogm.examples.showcase;

import com.vesoft.nebula.orm.annotation.GeneratedValue;
import com.vesoft.nebula.orm.annotation.Id;
import com.vesoft.nebula.orm.annotation.NodeEntity;
import com.vesoft.nebula.orm.annotation.Relationship;
import com.vesoft.nebula.orm.id.UuidStrategy;
import java.util.ArrayList;
import java.util.List;

/** Showcases UUID-based {@code @GeneratedValue} IDs and outgoing rich relationships. */
@NodeEntity("Author")
public class Author {
    @Id
    @GeneratedValue(strategy = UuidStrategy.class)
    private String id;

    private String name;

    @Relationship
    private List<AuthoredEdge> articles = new ArrayList<>();

    public Author() {
    }

    public Author(String name) {
        this.name = name;
    }

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public List<AuthoredEdge> getArticles() {
        return articles;
    }
}
