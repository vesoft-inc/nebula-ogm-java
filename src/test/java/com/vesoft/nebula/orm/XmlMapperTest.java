package com.vesoft.nebula.orm;

import com.vesoft.nebula.orm.annotation.Mapper;
import com.vesoft.nebula.orm.annotation.Param;
import com.vesoft.nebula.orm.annotation.Select;
import com.vesoft.nebula.orm.config.NebulaOrmBuilder;
import com.vesoft.nebula.orm.executor.InMemoryGqlExecutor;
import com.vesoft.nebula.orm.fixture.ActorMovieMapper;
import com.vesoft.nebula.orm.fixture.Player;
import com.vesoft.nebula.orm.mapping.NebulaRow;
import com.vesoft.nebula.orm.session.NebulaOgmSession;
import com.vesoft.nebula.orm.session.NebulaOgmSessionFactory;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class XmlMapperTest {
    @TempDir
    Path temp;

    @Mapper
    public interface MixedMapper {
        @Select("RETURN #{id} AS id")
        Player annotated(@Param("id") long id);

        List<Player> find(@Param("id") long id);

        int insert(@Param("value") String value);

        int update(@Param("value") String value);

        int delete(@Param("value") String value);
    }

    @Mapper
    public interface OverloadedMapper {
        int write(int value);

        int write(String value);
    }

    @Test
    void shouldLoadXmlAndAnnotationsAndMapDirectSessionResults() throws Exception {
        String xml = mapper(MixedMapper.class,
            "<select id=\"find\">RETURN #{id} AS id</select>"
            + "<insert id=\"insert\">INSERT #{value}</insert>"
            + "<update id=\"update\"><![CDATA[UPDATE x WHERE x < 10 SET x = ]]>#{value}</update>"
            + "<delete id=\"delete\">DELETE #{value}</delete>");
        write("mappers/mixed.xml", xml);
        InMemoryGqlExecutor executor = new InMemoryGqlExecutor();
        executor.setNextRows(
                Collections.singletonList(
                        NebulaRow.of(Collections.<String, Object>singletonMap("id", 7L))));
        executor.setNextUpdateCount(1);
        withContextLoader(
                new URL[] {temp.toUri().toURL()},
            () -> {
                NebulaOgmSessionFactory factory =
                            builder(executor)
                                    .addMapper(MixedMapper.class)
                                    .addMapperXml("mappers/mixed.xml")
                                    .addMapperXml("mappers/mixed.xml")
                                    .build();
                try (NebulaOgmSession session = factory.openSession()) {
                    MixedMapper mapper = session.getMapper(MixedMapper.class);
                    Assertions.assertEquals(Long.valueOf(7), mapper.annotated(7).getId());
                    Assertions.assertEquals(Long.valueOf(7), mapper.find(7).get(0).getId());
                    List<Player> rows =
                                session.selectList(
                                        MixedMapper.class.getName() + ".find",
                                        Collections.singletonMap("id", 7));
                    Assertions.assertEquals(Long.valueOf(7), rows.get(0).getId());
                    Assertions.assertEquals(1, mapper.insert("O'Neil"));
                    Assertions.assertEquals(1, mapper.update("x"));
                    Assertions.assertEquals(1, mapper.delete("x"));
                }
                Assertions.assertEquals(
                            Arrays.asList(
                                    "g::RETURN 7 AS id",
                                    "g::RETURN 7 AS id",
                                    "g::RETURN 7 AS id",
                                    "g::INSERT 'O\\'Neil'",
                                    "g::UPDATE x WHERE x < 10 SET x = 'x'",
                                    "g::DELETE 'x'"),
                            executor.getHistory());
            });
    }

    @Test
    void shouldLoadExplicitResourceFromJarAndDeduplicateAutoDiscovery() throws Exception {
        Path jar = temp.resolve("mapper.jar");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
            zip.putNextEntry(new ZipEntry("custom/mixed.xml"));
            zip.write(mapper(MixedMapper.class, "<insert id=\"insert\">INSERT #{value}</insert>")
                .getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        withContextLoader(new URL[] {jar.toUri().toURL()}, () -> {
            InMemoryGqlExecutor executor = new InMemoryGqlExecutor();
            NebulaOgmSessionFactory factory = builder(executor).addMapper(MixedMapper.class)
                .addMapperXml("custom/mixed.xml").build();
            try (NebulaOgmSession session = factory.openSession()) {
                session.getMapper(MixedMapper.class).insert("jar");
                Assertions.assertEquals("g::INSERT 'jar'", executor.getHistory().get(0));
            }
        });
        builder(new InMemoryGqlExecutor()).addMapper(ActorMovieMapper.class)
            .addMapperXml("com/vesoft/nebula/orm/fixture/ActorMovieMapper.xml").build();
    }

    @Test
    void shouldRejectInvalidXmlAndConflictingMappings() throws Exception {
        String[] documents = {
            "<!DOCTYPE mapper [<!ENTITY xxe SYSTEM \"file:///etc/passwd\">]>"
                    + mapper(MixedMapper.class, "<insert id=\"insert\">&xxe;</insert>"),
            mapper(MixedMapper.class, "<select id=\"annotated\">RETURN 1</select>"),
            mapper(
                    MixedMapper.class,
                    "<insert id=\"insert\">A</insert><insert id=\"insert\">B</insert>"),
            mapper(MixedMapper.class, "<insert id=\"absent\">A</insert>"),
            mapper(MixedMapper.class, "<insert id=\"insert\"><unknown>A</unknown></insert>"),
            mapper(MixedMapper.class, "<insert id=\"insert\" resultType=\"int\">A</insert>"),
            mapper(OverloadedMapper.class, "<insert id=\"write\">A</insert>"),
            "<mapper namespace=\"not.registered\"><insert id=\"insert\">A</insert></mapper>"
        };
        for (int i = 0; i < documents.length; i++) {
            write("invalid/" + i + ".xml", documents[i]);
        }
        withContextLoader(
                new URL[] {temp.toUri().toURL()},
            () -> {
                for (int i = 0; i < documents.length; i++) {
                    final int index = i;
                    IllegalArgumentException error =
                                Assertions.assertThrows(
                                        IllegalArgumentException.class,
                                    () ->
                                                builder(new InMemoryGqlExecutor())
                                                        .addMapper(MixedMapper.class)
                                                        .addMapper(OverloadedMapper.class)
                                                        .addMapperXml("invalid/" + index + ".xml")
                                                        .build());
                    Assertions.assertTrue(error.getMessage().contains("invalid/" + i + ".xml"));
                }
                Assertions.assertThrows(
                            IllegalArgumentException.class,
                    () ->
                                    builder(new InMemoryGqlExecutor())
                                            .addMapperXml("absent.xml")
                                            .build());
            });
        Assertions.assertThrows(
                IllegalArgumentException.class,
            () -> builder(new InMemoryGqlExecutor()).addMapperXml("/absolute.xml"));
    }

    @Test
    void shouldRejectAmbiguousClasspathResource() throws Exception {
        Path first = Files.createDirectories(temp.resolve("first"));
        Path second = Files.createDirectories(temp.resolve("second"));
        Files.write(
                first.resolve("same.xml"),
                mapper(MixedMapper.class, "").getBytes(StandardCharsets.UTF_8));
        Files.write(
                second.resolve("same.xml"),
                mapper(MixedMapper.class, "").getBytes(StandardCharsets.UTF_8));
        withContextLoader(
                new URL[] {first.toUri().toURL(), second.toUri().toURL()},
            () ->
                        Assertions.assertThrows(
                                IllegalArgumentException.class,
                            () ->
                                        builder(new InMemoryGqlExecutor())
                                                .addMapper(MixedMapper.class)
                                                .addMapperXml("same.xml")
                                                .build()));
    }

    private NebulaOrmBuilder builder(InMemoryGqlExecutor executor) {
        return new NebulaOrmBuilder().graph("g").executor(executor);
    }

    private String mapper(Class<?> type, String content) {
        return "<mapper namespace=\"" + type.getName() + "\">" + content + "</mapper>";
    }

    private void write(String resource, String content) throws IOException {
        Path path = temp.resolve(resource);
        Files.createDirectories(path.getParent());
        Files.write(path, content.getBytes(StandardCharsets.UTF_8));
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
