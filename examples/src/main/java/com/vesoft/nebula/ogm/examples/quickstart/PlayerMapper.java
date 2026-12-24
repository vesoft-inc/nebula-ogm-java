package com.vesoft.nebula.ogm.examples.quickstart;

import com.vesoft.nebula.orm.annotation.Delete;
import com.vesoft.nebula.orm.annotation.Insert;
import com.vesoft.nebula.orm.annotation.Mapper;
import com.vesoft.nebula.orm.annotation.Param;
import com.vesoft.nebula.orm.annotation.Select;
import com.vesoft.nebula.orm.annotation.Update;
import java.util.List;

@Mapper
public interface PlayerMapper {

    @Select("MATCH (v@Player{id: #{id}}) RETURN v.id AS id, v.name AS name, v.age AS age")
    Player findById(@Param("id") long id);

    @Select(
            "MATCH (v@Player{id: #{id}})<-[@Follow]-(f@Player) RETURN f.id AS id, f.name AS name, "
                    + "f.age AS age LIMIT #{limit}")
    List<Player> findFollowers(@Param("id") long id, @Param("limit") int limit);

    @Insert("INSERT (@Player{id: #{id}, name: #{name}, age: #{age}})")
    int insert(@Param("id") long id, @Param("name") String name, @Param("age") int age);

    @Insert("INSERT OR IGNORE (@Player{id: #{id}, name: #{name}, age: #{age}})")
    int insertOrIgnore(@Param("id") long id, @Param("name") String name, @Param("age") int age);

    @Insert("INSERT OR REPLACE (@Player{id: #{id}, name: #{name}, age: #{age}})")
    int insertOrReplace(@Param("id") long id, @Param("name") String name, @Param("age") int age);

    @Insert("INSERT OR UPDATE (@Player{id: #{id}, name: #{name}, age: #{age}})")
    int insertOrUpdate(@Param("id") long id, @Param("name") String name, @Param("age") int age);

    @Update("MATCH (v@Player{id: #{id}}) SET v.name = #{name}, v.age = #{age}")
    int update(@Param("id") long id, @Param("name") String name, @Param("age") int age);

    @Delete("MATCH (v@Player{id: #{id}}) DELETE v")
    int delete(@Param("id") long id);

    @Delete("MATCH (v@Player{id: #{id}}) DETACH DELETE v")
    int detachDelete(@Param("id") long id);
}
