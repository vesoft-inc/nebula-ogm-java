package com.vesoft.nebula.ogm.examples.quickstart;

import com.vesoft.nebula.orm.annotation.Delete;
import com.vesoft.nebula.orm.annotation.Insert;
import com.vesoft.nebula.orm.annotation.Mapper;
import com.vesoft.nebula.orm.annotation.Param;
import com.vesoft.nebula.orm.annotation.Select;

@Mapper
public interface MovieGenreMapper {
    @Insert("MATCH (n@Movie{id: #{movieId}}) MATCH (m@Genre{id: #{genreId}}) "
            + "INSERT (n)-[@WithGenre]->(m)")
    int insert(@Param("movieId") long movieId, @Param("genreId") long genreId);

    @Insert("MATCH (n@Movie{id: #{movieId}}) MATCH (m@Genre{id: #{genreId}}) "
            + "INSERT OR IGNORE (n)-[@WithGenre]->(m)")
    int insertOrIgnore(@Param("movieId") long movieId, @Param("genreId") long genreId);

    @Insert("MATCH (n@Movie{id: #{movieId}}) MATCH (m@Genre{id: #{genreId}}) "
            + "INSERT OR REPLACE (n)-[@WithGenre]->(m)")
    int insertOrReplace(@Param("movieId") long movieId, @Param("genreId") long genreId);

    @Insert("MATCH (n@Movie{id: #{movieId}}) MATCH (m@Genre{id: #{genreId}}) "
            + "INSERT OR UPDATE (n)-[@WithGenre]->(m)")
    int insertOrUpdate(@Param("movieId") long movieId, @Param("genreId") long genreId);

    @Delete("MATCH (n@Movie{id: #{movieId}})-[e@WithGenre]->(m@Genre{id: #{genreId}}) DELETE e")
    int delete(@Param("movieId") long movieId, @Param("genreId") long genreId);

    @Select(
            "MATCH (n@Movie{id: #{movieId}})-[e@WithGenre]->(m@Genre{id: #{genreId}}) RETURN "
                    + "count(e) AS total")
    Long count(@Param("movieId") long movieId, @Param("genreId") long genreId);
}
