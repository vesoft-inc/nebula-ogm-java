package com.vesoft.nebula.ogm.examples.showcase;

import com.vesoft.nebula.driver.graph.data.EmbeddingVector;
import com.vesoft.nebula.orm.annotation.GeneratedValue;
import com.vesoft.nebula.orm.annotation.Id;
import com.vesoft.nebula.orm.annotation.NodeEntity;
import com.vesoft.nebula.orm.annotation.PostLoad;
import com.vesoft.nebula.orm.annotation.Property;
import com.vesoft.nebula.orm.annotation.Relationship;
import com.vesoft.nebula.orm.annotation.Transient;
import com.vesoft.nebula.orm.annotation.VectorField;
import com.vesoft.nebula.orm.annotation.Version;
import com.vesoft.nebula.orm.id.SnowflakeIdStrategy;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Showcases NebulaGraph 5.x native types, Snowflake IDs, optimistic locking, and {@code @PostLoad}.
 */
@NodeEntity("Article")
public class Article {
    public enum Status {
        DRAFT,
        PUBLISHED
    }

    @Id
    @GeneratedValue(strategy = SnowflakeIdStrategy.class)
    private Long id;

    private String title;
    private Status status;

    @Property("publish_date")
    private LocalDate publishDate;

    @Property("updated_at")
    private LocalDateTime updatedAt;

    private List<String> tags = new ArrayList<>();

    @VectorField(dim = 3)
    private EmbeddingVector embedding;

    @Version
    private Long version;

    @Relationship(type = "Authored", direction = Relationship.Direction.INCOMING)
    private List<AuthoredEdge> authors = new ArrayList<>();

    @Transient
    private String summary;

    public Article() {
    }

    public Article(String title, Status status, LocalDate publishDate, List<String> tags,
            EmbeddingVector embedding) {
        this.title = title;
        this.status = status;
        this.publishDate = publishDate;
        this.tags = tags;
        this.embedding = embedding;
    }

    @PostLoad
    void buildSummary() {
        this.summary = "[" + status + "] " + title + " (v" + version + ")";
    }

    public Long getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public Status getStatus() {
        return status;
    }

    public LocalDate getPublishDate() {
        return publishDate;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }

    public List<String> getTags() {
        return tags;
    }

    public EmbeddingVector getEmbedding() {
        return embedding;
    }

    public Long getVersion() {
        return version;
    }

    public List<AuthoredEdge> getAuthors() {
        return authors;
    }

    public String getSummary() {
        return summary;
    }
}
