package com.vesoft.nebula.orm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.vesoft.nebula.driver.graph.data.Edge;
import com.vesoft.nebula.driver.graph.data.NRecord;
import com.vesoft.nebula.driver.graph.data.Node;
import com.vesoft.nebula.driver.graph.data.ValueWrapper;
import com.vesoft.nebula.driver.graph.decode.ColumnType;
import com.vesoft.nebula.orm.annotation.Delete;
import com.vesoft.nebula.orm.annotation.Insert;
import com.vesoft.nebula.orm.annotation.Mapper;
import com.vesoft.nebula.orm.annotation.Param;
import com.vesoft.nebula.orm.annotation.Property;
import com.vesoft.nebula.orm.annotation.Select;
import com.vesoft.nebula.orm.annotation.Update;
import com.vesoft.nebula.orm.binding.GqlTemplateEngine;
import com.vesoft.nebula.orm.config.NebulaOrmBuilder;
import com.vesoft.nebula.orm.executor.InMemoryGqlExecutor;
import com.vesoft.nebula.orm.mapping.NebulaRow;
import com.vesoft.nebula.orm.session.Cursor;
import com.vesoft.nebula.orm.session.NebulaOgmSession;
import com.vesoft.nebula.orm.session.NebulaOgmSessionFactory;
import com.vesoft.nebula.orm.type.TypeHandler;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DynamicGqlAndXmlMapperTest {
    @TempDir
    Path temp;

    public static class UserQuery {
        private String keyword;
        private Integer minAge;
        private String status;
        private List<Long> ids;

        public String getKeyword() {
            return keyword;
        }

        public void setKeyword(String keyword) {
            this.keyword = keyword;
        }

        public Integer getMinAge() {
            return minAge;
        }

        public void setMinAge(Integer minAge) {
            this.minAge = minAge;
        }

        public String getStatus() {
            return status;
        }

        public void setStatus(String status) {
            this.status = status;
        }

        public List<Long> getIds() {
            return ids;
        }

        public void setIds(List<Long> ids) {
            this.ids = ids;
        }
    }

    public static class UserDto {
        private Long userId;
        private String displayName;
        @Property("email_addr")
        private String email;
        private String roleTag;

        public Long getUserId() {
            return userId;
        }

        public String getDisplayName() {
            return displayName;
        }

        public String getEmail() {
            return email;
        }

        public String getRoleTag() {
            return roleTag;
        }
    }

    public static class UpperCaseHandler implements TypeHandler<String> {
        @Override
        public String toGqlLiteral(String value) {
            return "'" + value.toUpperCase(Locale.ROOT) + "'";
        }

        @Override
        public String fromNebulaValue(Object rawValue, Class<? extends String> targetType) {
            return String.valueOf(rawValue).toUpperCase(Locale.ROOT);
        }
    }

    @Mapper
    public interface DynamicUserMapper {
        List<UserDto> search(UserQuery query);

        int updateDynamic(
                @Param("id") long id,
                @Param("name") String name,
                @Param("age") Integer age);

        @Select("MATCH (u@User{id: #{id}}) RETURN u.id AS user_id, u.name AS display_name")
        Optional<UserDto> findOptional(@Param("id") long id);

        @Select("MATCH (u@User) RETURN u.name AS name")
        Set<String> findAllNames();

        @Select("MATCH (u@User{id: #{id}}) RETURN u.id AS id, u.name AS name")
        Map<String, Object> findAsMap(@Param("id") long id);

        @Select("MATCH (u@User) RETURN u")
        List<UserDto> findFromNodes();

        @Select("MATCH ()-[e@MemberOf]->() RETURN e")
        UserDto findFromEdge();

        @Select("MATCH (u@User) RETURN u.id AS user_id, u.name AS display_name")
        Cursor<UserDto> streamAll();

        @Insert("INSERT (@User{id: #{id}, name: #{displayName}})")
        boolean insertBoolean(@Param("id") long id, @Param("displayName") String displayName);

        @Update("MATCH (u@User{id: #{id}}) SET u.name = #{name}")
        void updateVoid(@Param("id") long id, @Param("name") String name);

        @Delete("MATCH (u@User{id: #{id}}) DELETE u")
        long deleteLong(@Param("id") long id);

        default String greeting(long id) {
            return findOptional(id).map(UserDto::getDisplayName).orElse("anonymous");
        }
    }

    @Test
    void evaluatesDynamicTagsIfChooseWhereSetTrimAndBind() {
        String searchScript =
                "<script>"
                        + "MATCH (u@User) "
                        + "<where>"
                        + "<if test=\"keyword != null and !keyword.empty\">"
                        + "<bind name=\"pattern\" value=\"'%' + keyword + '%'\"/>"
                        + "AND u.name LIKE #{pattern}"
                        + "</if>"
                        + "<if test=\"minAge != null and minAge >= 18\">"
                        + " AND u.age >= #{minAge}"
                        + "</if>"
                        + "<choose>"
                        + "<when test=\"status == 'ACTIVE'\"> AND u.active = true</when>"
                        + "<when test=\"status == 'BANNED'\"> AND u.active = false</when>"
                        + "<otherwise> AND u.status IS NOT NULL</otherwise>"
                        + "</choose>"
                        + "<if test=\"ids != null and ids.size > 0\">"
                        + " AND u.id IN "
                        + "<foreach collection=\"ids\" item=\"id\" open=\"[\" close=\"]\" "
                        + "separator=\", \">#{id}</foreach>"
                        + "</if>"
                        + "</where>"
                        + " RETURN u"
                        + "</script>";

        Map<String, Object> params = new LinkedHashMap<>();
        params.put("keyword", "Ali");
        params.put("minAge", 21);
        params.put("status", "ACTIVE");
        params.put("ids", Arrays.asList(1L, 2L));

        String rendered = GqlTemplateEngine.render(searchScript, params);
        assertEquals(
                "MATCH (u@User) WHERE u.name LIKE '%Ali%' AND u.age >= 21 "
                        + "AND u.active = true AND u.id IN [1, 2] RETURN u",
                rendered);

        // When all filters are omitted, choose falls back to <otherwise> and leading AND is trimmed
        Map<String, Object> minimal = new LinkedHashMap<>();
        minimal.put("keyword", "");
        minimal.put("minAge", 12);
        minimal.put("ids", Collections.emptyList());
        assertEquals(
                "MATCH (u@User) WHERE u.status IS NOT NULL RETURN u",
                GqlTemplateEngine.render(searchScript, minimal));

        // When <where> body is completely empty, WHERE keyword is omitted entirely
        String emptyWhere =
                "<script>MATCH (u@User)<where><if test=\"flag\">AND u.a = 1</if></where>"
                        + " RETURN u</script>";
        assertEquals(
                "MATCH (u@User) RETURN u",
                GqlTemplateEngine.render(emptyWhere, Collections.singletonMap("flag", false)));

        // <set> trims trailing comma
        final String setScript =
                "<script>MATCH (u@User{id: #{id}}) "
                        + "<set>"
                        + "<if test=\"name != null\">u.name = #{name}, </if>"
                        + "<if test=\"age != null\">u.age = #{age},</if>"
                        + "</set></script>";
        Map<String, Object> setParams = new LinkedHashMap<>();
        setParams.put("id", 7L);
        setParams.put("name", "Bob");
        setParams.put("age", null);
        assertEquals(
                "MATCH (u@User{id: 7}) SET u.name = 'Bob'",
                GqlTemplateEngine.render(setScript, setParams));

        // <trim> custom prefix/suffix/overrides
        String trimScript =
                "<script><trim prefix=\"(\" suffix=\")\" prefixOverrides=\"OR \" "
                        + "suffixOverrides=\",\">OR a = 1, </trim></script>";
        assertEquals("(a = 1)", GqlTemplateEngine.render(trimScript, Collections.emptyMap()));
    }

    @Test
    void supportsXmlSqlIncludeResultMapAndRichMapperReturnTypes() throws Exception {
        String xml =
                "<mapper namespace=\""
                        + DynamicUserMapper.class.getName()
                        + "\">"
                        + "<sql id=\"userCols\">u.id AS uid, u.name AS uname, "
                        + "u.email AS email_addr, u.`role` AS raw_role</sql>"
                        + "<resultMap id=\"userResultMap\" type=\""
                        + UserDto.class.getName()
                        + "\">"
                        + "  <id column=\"uid\" property=\"userId\"/>"
                        + "  <result column=\"uname\" property=\"displayName\"/>"
                        + "  <result column=\"raw_role\" property=\"roleTag\" typeHandler=\""
                        + UpperCaseHandler.class.getName()
                        + "\"/>"
                        + "</resultMap>"
                        + "<select id=\"search\" resultMap=\"userResultMap\">"
                        + "MATCH (u@User) "
                        + "<where>"
                        + "<if test=\"keyword != null\">AND contains(u.name, #{keyword})</if>"
                        + "<if test=\"minAge != null\"> AND u.age >= #{minAge}</if>"
                        + "</where>"
                        + " RETURN <include refid=\"userCols\"/>"
                        + "</select>"
                        + "<update id=\"updateDynamic\">"
                        + "MATCH (u@User{id: #{id}}) "
                        + "<set>"
                        + "  <if test=\"name != null\">u.name = #{name},</if>"
                        + "  <if test=\"age != null\">u.age = #{age},</if>"
                        + "</set>"
                        + "</update>"
                        + "</mapper>";
        Path xmlFile = temp.resolve("mappers/DynamicUserMapper.xml");
        Files.createDirectories(xmlFile.getParent());
        Files.write(xmlFile, xml.getBytes(StandardCharsets.UTF_8));

        InMemoryGqlExecutor executor = new InMemoryGqlExecutor();
        withContextLoader(
                new URL[] {temp.toUri().toURL()},
            () -> {
                NebulaOgmSessionFactory factory =
                            new NebulaOrmBuilder()
                                    .graph("social")
                                    .executor(executor)
                                    .mapUnderscoreToCamelCase(true)
                                    .addMapper(DynamicUserMapper.class)
                                    .addMapperXml("mappers/DynamicUserMapper.xml")
                                    .build();
                try (NebulaOgmSession session = factory.openSession()) {
                    final DynamicUserMapper mapper = session.getMapper(DynamicUserMapper.class);

                    // 1. XML <sql>/<include>, <where>/<if>, POJO parameter unpacking, <resultMap>
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("uid", 42L);
                    row.put("uname", "Alice");
                    row.put("email_addr", "alice@example.com");
                    row.put("raw_role", "admin");
                    executor.setNextRows(Collections.singletonList(NebulaRow.of(row)));

                    UserQuery query = new UserQuery();
                    query.setKeyword("Ali");
                    query.setMinAge(20);
                    List<UserDto> users = mapper.search(query);
                    assertEquals(1, users.size());
                    assertEquals(Long.valueOf(42L), users.get(0).getUserId());
                    assertEquals("Alice", users.get(0).getDisplayName());
                    assertEquals("alice@example.com", users.get(0).getEmail());
                    assertEquals("ADMIN", users.get(0).getRoleTag());
                    assertEquals(
                            "social::MATCH (u@User) WHERE contains(u.name, 'Ali') AND u.age >= 20 "
                                    + "RETURN u.id AS uid, u.name AS uname, "
                                    + "u.email AS email_addr, u.`role` AS raw_role",
                            lastQuery(executor));

                    // 2. Dynamic <set> update
                    assertEquals(1, mapper.updateDynamic(42L, "Alice Updated", null));
                    assertEquals(
                            "social::MATCH (u@User{id: 42}) SET u.name = 'Alice Updated'",
                            lastQuery(executor));

                    // 3. Optional + camelCase + default method
                    Map<String, Object> snakeRow = new LinkedHashMap<>();
                    snakeRow.put("user_id", 42L);
                    snakeRow.put("display_name", "Alice");
                    executor.setNextRows(Collections.singletonList(NebulaRow.of(snakeRow)));
                    Optional<UserDto> found = mapper.findOptional(42L);
                    assertTrue(found.isPresent());
                    assertEquals("Alice", found.get().getDisplayName());
                    assertEquals("Alice", mapper.greeting(42L));

                    executor.setNextRows(Collections.emptyList());
                    assertFalse(mapper.findOptional(99L).isPresent());
                    assertEquals("anonymous", mapper.greeting(99L));

                    // 4. Set & Map return types
                    executor.setNextRows(
                            Arrays.asList(
                                    NebulaRow.of(Collections.singletonMap("name", "Alice")),
                                    NebulaRow.of(Collections.singletonMap("name", "Bob")),
                                    NebulaRow.of(Collections.singletonMap("name", "Alice"))));
                    Set<String> names = mapper.findAllNames();
                    assertEquals(2, names.size());
                    assertTrue(names.contains("Alice"));
                    assertTrue(names.contains("Bob"));

                    Map<String, Object> rawMap = new LinkedHashMap<>();
                    rawMap.put("id", 7L);
                    rawMap.put("name", "Bob");
                    executor.setNextRows(Collections.singletonList(NebulaRow.of(rawMap)));
                    Map<String, Object> asMap = mapper.findAsMap(7L);
                    assertEquals(7L, asMap.get("id"));
                    assertEquals("Bob", asMap.get("name"));

                    // 5. Cursor return type
                    executor.setNextRows(
                            Arrays.asList(NebulaRow.of(snakeRow), NebulaRow.of(snakeRow)));
                    List<Long> streamedIds = new ArrayList<>();
                    try (Cursor<UserDto> cursor = mapper.streamAll()) {
                        for (UserDto dto : cursor) {
                            streamedIds.add(dto.getUserId());
                        }
                        assertTrue(cursor.isConsumed());
                        assertEquals(1, cursor.getCurrentIndex());
                    }
                    assertEquals(Arrays.asList(42L, 42L), streamedIds);

                    // 6. Native Nebula Node / Edge / NRecord automatic POJO hydration
                    final Node mockNode = mock(Node.class);
                    Map<String, ValueWrapper> nodeProps = new LinkedHashMap<>();
                    nodeProps.put("user_id", new ValueWrapper(100L, ColumnType.COLUMN_TYPE_INT64));
                    nodeProps.put(
                            "display_name",
                            new ValueWrapper("NodeUser", ColumnType.COLUMN_TYPE_STRING));
                    nodeProps.put(
                            "email_addr",
                            new ValueWrapper("node@example.com", ColumnType.COLUMN_TYPE_STRING));
                    when(mockNode.getProperties()).thenReturn(nodeProps);
                    executor.setNextRows(
                            Collections.singletonList(
                                    NebulaRow.of(Collections.singletonMap("u", mockNode))));
                    List<UserDto> fromNodes = mapper.findFromNodes();
                    assertEquals(1, fromNodes.size());
                    assertEquals(Long.valueOf(100L), fromNodes.get(0).getUserId());
                    assertEquals("NodeUser", fromNodes.get(0).getDisplayName());
                    assertEquals("node@example.com", fromNodes.get(0).getEmail());

                    Edge mockEdge = mock(Edge.class);
                    Map<String, ValueWrapper> edgeProps = new LinkedHashMap<>();
                    edgeProps.put(
                            "role_tag",
                            new ValueWrapper("owner", ColumnType.COLUMN_TYPE_STRING));
                    when(mockEdge.getProperties()).thenReturn(edgeProps);
                    executor.setNextRows(
                            Collections.singletonList(
                                    NebulaRow.of(Collections.singletonMap("e", mockEdge))));
                    UserDto fromEdge = mapper.findFromEdge();
                    assertNotNull(fromEdge);
                    assertEquals("owner", fromEdge.getRoleTag());

                    NRecord nrecord = new NRecord(nodeProps);
                    executor.setNextRows(
                            Collections.singletonList(
                                    NebulaRow.of(Collections.singletonMap("r", nrecord))));
                    UserDto fromRecord =
                            session.queryForObject(
                                    "RETURN {user_id: 100} AS r",
                                    Collections.emptyMap(),
                                    UserDto.class);
                    assertEquals("NodeUser", fromRecord.getDisplayName());

                    // 7. boolean, void, long update returns
                    executor.setNextUpdateCount(1);
                    assertTrue(mapper.insertBoolean(5L, "Neo"));
                    executor.setNextUpdateCount(0);
                    assertFalse(mapper.insertBoolean(5L, "Neo"));
                    mapper.updateVoid(5L, "Trinity");
                    executor.setNextUpdateCount(3);
                    assertEquals(3L, mapper.deleteLong(5L));
                }
            });
    }

    @Test
    void rejectsCircularSqlIncludeAndInvalidDynamicSyntax() throws Exception {
        String circular =
                "<mapper namespace=\""
                        + DynamicUserMapper.class.getName()
                        + "\">"
                        + "<sql id=\"a\"><include refid=\"b\"/></sql>"
                        + "<sql id=\"b\"><include refid=\"a\"/></sql>"
                        + "<select id=\"search\">RETURN <include refid=\"a\"/></select>"
                        + "</mapper>";
        Path xmlFile = temp.resolve("mappers/circular.xml");
        Files.createDirectories(xmlFile.getParent());
        Files.write(xmlFile, circular.getBytes(StandardCharsets.UTF_8));

        withContextLoader(
                new URL[] {temp.toUri().toURL()},
            () ->
                        assertThrows(
                                IllegalArgumentException.class,
                            () ->
                                        new NebulaOrmBuilder()
                                                .graph("g")
                                                .executor(new InMemoryGqlExecutor())
                                                .addMapper(DynamicUserMapper.class)
                                                .addMapperXml("mappers/circular.xml")
                                                .build()));

        assertThrows(
                IllegalArgumentException.class,
            () ->
                        GqlTemplateEngine.render(
                                "<script><choose><otherwise>A</otherwise></choose></script>",
                                Collections.emptyMap()));
        assertThrows(
                IllegalArgumentException.class,
            () ->
                        GqlTemplateEngine.render(
                                "<script><if test=\"obj.class != null\">A</if></script>",
                                Collections.singletonMap("obj", "x")));
    }

    private static String lastQuery(InMemoryGqlExecutor executor) {
        return executor.getHistory().get(executor.getHistory().size() - 1);
    }

    private void withContextLoader(URL[] urls, Runnable action) throws IOException {
        Thread thread = Thread.currentThread();
        ClassLoader original = thread.getContextClassLoader();
        try (URLClassLoader loader = new URLClassLoader(urls, original)) {
            thread.setContextClassLoader(loader);
            action.run();
        } finally {
            thread.setContextClassLoader(original);
        }
    }
}
