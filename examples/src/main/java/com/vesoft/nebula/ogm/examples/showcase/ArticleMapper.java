package com.vesoft.nebula.ogm.examples.showcase;

import com.vesoft.nebula.orm.annotation.Mapper;
import com.vesoft.nebula.orm.annotation.Param;
import com.vesoft.nebula.orm.annotation.Select;
import com.vesoft.nebula.orm.session.Cursor;
import java.util.List;
import java.util.Optional;

/** MyBatis-style mapper with XML dynamic GQL, resultMap, Optional, Cursor, and default method. */
@Mapper
public interface ArticleMapper {
    List<Article> search(ArticleSearchCriteria criteria);

    int patchArticle(
            @Param("id") long id,
            @Param("title") String title,
            @Param("status") Article.Status status);

    @Select("MATCH (a@Article{id: #{id}}) RETURN a.id AS id, a.title AS title, "
            + "a.status AS status, a.version AS version")
    Optional<Article> findOptional(@Param("id") long id);

    @Select("MATCH (a@Article) RETURN a.title AS title")
    Cursor<String> streamTitles();

    default String titleOrFallback(long id) {
        return findOptional(id).map(Article::getTitle).orElse("<not-found>");
    }
}
