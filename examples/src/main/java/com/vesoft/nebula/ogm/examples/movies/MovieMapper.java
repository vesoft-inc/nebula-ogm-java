package com.vesoft.nebula.ogm.examples.movies;

import com.vesoft.nebula.orm.annotation.Mapper;
import com.vesoft.nebula.orm.annotation.Param;
import com.vesoft.nebula.orm.annotation.Select;
import com.vesoft.nebula.orm.session.Cursor;
import java.util.List;
import java.util.Optional;

/** MyBatis-style dynamic GQL mapper complementing entity operations in the Movies domain. */
@Mapper
public interface MovieMapper {
    List<Movie> search(MovieFilter filter);

    int updateMovieFields(
            @Param("id") long id,
            @Param("title") String title,
            @Param("tagline") String tagline);

    @Select("MATCH (m@Movie{id: #{id}}) RETURN m")
    Optional<Movie> findOptionalById(@Param("id") long id);

    @Select("MATCH (m@Movie) RETURN m.title AS title ORDER BY title ASC")
    Cursor<String> streamTitles();

    default String titleOrUnknown(long id) {
        return findOptionalById(id).map(Movie::getTitle).orElse("Unknown Movie");
    }
}
