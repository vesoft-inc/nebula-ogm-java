package com.vesoft.nebula.orm.fixture;

import com.vesoft.nebula.orm.annotation.Mapper;
import com.vesoft.nebula.orm.annotation.Param;
import java.util.List;

@Mapper
public interface ActorMovieMapper {
    int insertBatch(@Param("rows") List<ActorMovie> rows);
}
