package com.vesoft.nebula.ogm.examples.showcase;

import com.vesoft.nebula.orm.annotation.EndNode;
import com.vesoft.nebula.orm.annotation.RelationshipEntity;
import com.vesoft.nebula.orm.annotation.StartNode;
import java.time.LocalDate;

/** Directed edge connecting an {@link Author} to an {@link Article}. */
@RelationshipEntity("Authored")
public class AuthoredEdge {
    @StartNode
    private Author author;

    @EndNode
    private Article article;

    private String role;
    private LocalDate since;

    public AuthoredEdge() {
    }

    public AuthoredEdge(Author author, Article article, String role, LocalDate since) {
        this.author = author;
        this.article = article;
        this.role = role;
        this.since = since;
    }

    public Author getAuthor() {
        return author;
    }

    public Article getArticle() {
        return article;
    }

    public String getRole() {
        return role;
    }

    public LocalDate getSince() {
        return since;
    }
}
