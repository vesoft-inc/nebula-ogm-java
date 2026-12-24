package com.vesoft.nebula.ogm.examples.showcase;

import java.time.LocalDate;
import java.util.List;

/** Search criteria POJO passed directly to {@link ArticleMapper#search}. */
public class ArticleSearchCriteria {
    private String keyword;
    private Article.Status status;
    private LocalDate publishedAfter;
    private List<Long> ids;
    private String orderBy;

    public String getKeyword() {
        return keyword;
    }

    public ArticleSearchCriteria setKeyword(String keyword) {
        this.keyword = keyword;
        return this;
    }

    public Article.Status getStatus() {
        return status;
    }

    public ArticleSearchCriteria setStatus(Article.Status status) {
        this.status = status;
        return this;
    }

    public LocalDate getPublishedAfter() {
        return publishedAfter;
    }

    public ArticleSearchCriteria setPublishedAfter(LocalDate publishedAfter) {
        this.publishedAfter = publishedAfter;
        return this;
    }

    public List<Long> getIds() {
        return ids;
    }

    public ArticleSearchCriteria setIds(List<Long> ids) {
        this.ids = ids;
        return this;
    }

    public String getOrderBy() {
        return orderBy;
    }

    public ArticleSearchCriteria setOrderBy(String orderBy) {
        this.orderBy = orderBy;
        return this;
    }
}
