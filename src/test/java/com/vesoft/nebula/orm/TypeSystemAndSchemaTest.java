package com.vesoft.nebula.orm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.vesoft.nebula.driver.graph.data.EmbeddingVector;
import com.vesoft.nebula.driver.graph.data.NDuration;
import com.vesoft.nebula.driver.graph.data.ValueWrapper;
import com.vesoft.nebula.driver.graph.decode.ColumnType;
import com.vesoft.nebula.orm.annotation.Convert;
import com.vesoft.nebula.orm.annotation.EndNode;
import com.vesoft.nebula.orm.annotation.Id;
import com.vesoft.nebula.orm.annotation.NodeEntity;
import com.vesoft.nebula.orm.annotation.Relationship;
import com.vesoft.nebula.orm.annotation.RelationshipEntity;
import com.vesoft.nebula.orm.annotation.StartNode;
import com.vesoft.nebula.orm.annotation.VectorField;
import com.vesoft.nebula.orm.config.NebulaOrmBuilder;
import com.vesoft.nebula.orm.executor.InMemoryGqlExecutor;
import com.vesoft.nebula.orm.mapping.NebulaRow;
import com.vesoft.nebula.orm.session.GraphSchemaGenerator;
import com.vesoft.nebula.orm.session.NebulaOgmSession;
import com.vesoft.nebula.orm.session.NebulaOgmSessionFactory;
import com.vesoft.nebula.orm.session.NodeQuery;
import com.vesoft.nebula.orm.session.NodeQuery.Filter;
import com.vesoft.nebula.orm.type.TypeHandler;
import com.vesoft.nebula.orm.type.TypeHandlerRegistry;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TypeSystemAndSchemaTest {

    enum ArticleStatus {
        DRAFT,
        PUBLISHED
    }

    static final class EmailAddress {
        final String value;

        EmailAddress(String value) {
            this.value = value;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof EmailAddress
                    && Objects.equals(value, ((EmailAddress) other).value);
        }

        @Override
        public int hashCode() {
            return Objects.hashCode(value);
        }
    }

    static class EmailTypeHandler implements TypeHandler<EmailAddress> {
        @Override
        public String toGqlLiteral(EmailAddress value) {
            return TypeHandlerRegistry.formatStringLiteral(value.value);
        }

        @Override
        public EmailAddress fromNebulaValue(
                Object rawValue, Class<? extends EmailAddress> targetType) {
            return new EmailAddress(String.valueOf(rawValue));
        }
    }

    static class CsvTagsHandler implements TypeHandler<List<String>> {
        @Override
        public String toGqlLiteral(List<String> value) {
            return TypeHandlerRegistry.formatStringLiteral(String.join("|", value));
        }

        @Override
        public List<String> fromNebulaValue(
                Object rawValue, Class<? extends List<String>> targetType) {
            String text = String.valueOf(rawValue);
            return text.isEmpty() ? Collections.emptyList() : Arrays.asList(text.split("\\|"));
        }
    }

    @NodeEntity("Article")
    static class RichArticle {
        @Id
        Long id;
        ArticleStatus status;
        UUID externalId;
        LocalDate publishDate;
        LocalTime publishTime;
        LocalDateTime createdAt;
        OffsetTime zonedTime;
        ZonedDateTime updatedAt;
        Instant indexedAt;
        NDuration retention;
        @VectorField(dim = 3)
        EmbeddingVector embedding;
        List<String> tags;
        Set<Integer> categories;
        Map<String, Long> metrics;
        EmailAddress authorEmail;
        @Convert(CsvTagsHandler.class)
        List<String> customCsv;
        @Relationship(type = "RelatedTo")
        List<RichArticle> related;
    }

    @RelationshipEntity("Cites")
    static class Citation {
        @StartNode
        RichArticle from;
        @EndNode
        RichArticle to;
        LocalDate citedOn;
    }

    @NodeEntity
    static class VectorWithoutDim {
        @Id
        Long id;
        EmbeddingVector vector;
    }

    @Test
    void persistsAndHydratesAllNebula5TypesAndCustomHandlers() {
        InMemoryGqlExecutor executor = new InMemoryGqlExecutor();
        NebulaOgmSessionFactory factory =
                new NebulaOrmBuilder()
                        .graph("knowledge")
                        .executor(executor)
                        .addTypeHandler(EmailAddress.class, new EmailTypeHandler())
                        .addEntities(RichArticle.class, Citation.class)
                        .build();

        RichArticle article = new RichArticle();
        article.id = 10L;
        article.status = ArticleStatus.PUBLISHED;
        article.externalId = UUID.fromString("11111111-2222-3333-4444-555555555555");
        article.publishDate = LocalDate.of(2026, 5, 1);
        article.publishTime = LocalTime.of(9, 30, 0);
        article.createdAt = LocalDateTime.of(2026, 5, 1, 9, 30, 0);
        article.zonedTime = OffsetTime.of(9, 30, 0, 0, ZoneOffset.ofHours(8));
        article.updatedAt = ZonedDateTime.of(2026, 5, 1, 9, 30, 0, 0, ZoneOffset.ofHours(8));
        article.indexedAt = Instant.parse("2026-05-01T01:30:00Z");
        article.retention = new NDuration(false, 0, 0, 30, 0, 0, 0, 0);
        article.embedding = new EmbeddingVector(3, Arrays.asList(0.1f, 0.2f, 0.3f));
        article.tags = Arrays.asList("graph", "nebula");
        article.categories = new LinkedHashSet<>(Arrays.asList(1, 2));
        article.metrics = new LinkedHashMap<>();
        article.metrics.put("views", 100L);
        article.authorEmail = new EmailAddress("dev@vesoft.com");
        article.customCsv = Arrays.asList("alpha", "beta");

        try (NebulaOgmSession session = factory.openSession()) {
            assertEquals(1, session.save(article, 0));
            String savedGql = executor.getHistory().get(0);
            assertTrue(savedGql.contains("`status`: 'PUBLISHED'"), savedGql);
            assertTrue(
                    savedGql.contains("`externalId`: '11111111-2222-3333-4444-555555555555'"),
                    savedGql);
            assertTrue(
                    savedGql.contains("`publishDate`: date('2026-05-01', '%Y-%m-%d')"), savedGql);
            assertTrue(
                    savedGql.contains("`publishTime`: local_time('09:30:00', '%H:%M:%S')"),
                    savedGql);
            assertTrue(
                    savedGql.contains(
                            "`createdAt`: local_datetime('2026-05-01T09:30:00',"
                                    + " '%Y-%m-%dT%H:%M:%S')"),
                    savedGql);
            assertTrue(
                    savedGql.contains(
                            "`zonedTime`: zoned_time('09:30:00 +08:00', '%H:%M:%S %Ez')"),
                    savedGql);
            assertTrue(
                    savedGql.contains(
                            "`updatedAt`: zoned_datetime('2026-05-01T09:30:00 +08:00',"
                                    + " '%Y-%m-%dT%H:%M:%S %Ez')"),
                    savedGql);
            assertTrue(
                    savedGql.contains(
                            "`indexedAt`: zoned_datetime('2026-05-01T01:30:00 +00:00',"
                                    + " '%Y-%m-%dT%H:%M:%S %Ez')"),
                    savedGql);
            assertTrue(savedGql.contains("`retention`: DURATION 'P30D'"), savedGql);
            assertTrue(
                    savedGql.contains("`embedding`: VECTOR<3, FLOAT>([0.1, 0.2, 0.3])"),
                    savedGql);
            assertTrue(savedGql.contains("`tags`: LIST['graph', 'nebula']"), savedGql);
            assertTrue(savedGql.contains("`categories`: SET{1, 2}"), savedGql);
            assertTrue(savedGql.contains("`metrics`: MAP{'views': 100}"), savedGql);
            assertTrue(savedGql.contains("`authorEmail`: 'dev@vesoft.com'"), savedGql);
            assertTrue(savedGql.contains("`customCsv`: 'alpha|beta'"), savedGql);

            // Hydrate row (TreeMap alphabetical order of 16 properties)
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("n0", "dev@vesoft.com"); // authorEmail
            row.put(
                    "n1",
                    new LinkedHashSet<>(
                            Arrays.asList(
                                    new ValueWrapper(1, ColumnType.COLUMN_TYPE_INT32),
                                    new ValueWrapper(2, ColumnType.COLUMN_TYPE_INT32))));
            row.put("n2", article.createdAt); // createdAt
            row.put("n3", "alpha|beta"); // customCsv
            row.put("n4", article.embedding); // embedding
            row.put("n5", article.externalId.toString()); // externalId
            row.put("n6", 10L); // id
            row.put("n7", article.updatedAt); // indexedAt (from ZonedDateTime -> Instant)
            Map<ValueWrapper, ValueWrapper> wrappedMap = new LinkedHashMap<>();
            wrappedMap.put(
                    new ValueWrapper("views", ColumnType.COLUMN_TYPE_STRING),
                    new ValueWrapper(100L, ColumnType.COLUMN_TYPE_INT64));
            row.put("n8", wrappedMap); // metrics
            row.put("n9", article.publishDate); // publishDate
            row.put("n10", article.publishTime); // publishTime
            row.put("n11", article.retention); // retention
            row.put("n12", "PUBLISHED"); // status
            row.put(
                    "n13",
                    Arrays.asList(
                            new ValueWrapper("graph", ColumnType.COLUMN_TYPE_STRING),
                            new ValueWrapper("nebula", ColumnType.COLUMN_TYPE_STRING))); // tags
            row.put("n14", article.updatedAt); // updatedAt
            row.put("n15", article.zonedTime); // zonedTime
            executor.setNextRows(Collections.singletonList(NebulaRow.of(row)));

            RichArticle loaded = session.load(RichArticle.class, 10L, 0);
            assertEquals(ArticleStatus.PUBLISHED, loaded.status);
            assertEquals(article.externalId, loaded.externalId);
            assertEquals(article.publishDate, loaded.publishDate);
            assertEquals(article.publishTime, loaded.publishTime);
            assertEquals(article.createdAt, loaded.createdAt);
            assertEquals(article.zonedTime, loaded.zonedTime);
            assertEquals(article.updatedAt, loaded.updatedAt);
            assertEquals(article.updatedAt.toInstant(), loaded.indexedAt);
            assertEquals(article.retention, loaded.retention);
            assertEquals(3, loaded.embedding.getDim());
            assertEquals(Arrays.asList("graph", "nebula"), loaded.tags);
            assertEquals(new LinkedHashSet<>(Arrays.asList(1, 2)), loaded.categories);
            assertEquals(Long.valueOf(100L), loaded.metrics.get("views"));
            assertEquals(new EmailAddress("dev@vesoft.com"), loaded.authorEmail);
            assertEquals(Arrays.asList("alpha", "beta"), loaded.customCsv);

            // NodeQuery works with custom TypeHandler, @Convert, LocalDate, and Enum
            NodeQuery filterQuery =
                    NodeQuery.builder()
                            .where(
                                    Filter.and(
                                            Filter.eq("status", ArticleStatus.PUBLISHED),
                                            Filter.gte("publishDate", LocalDate.of(2026, 1, 1)),
                                            Filter.eq(
                                                    "customCsv", Arrays.asList("alpha", "beta"))))
                            .build();
            executor.setNextRows(Collections.emptyList());
            session.loadAll(RichArticle.class, filterQuery, 0);
            String queryGql = executor.getHistory().get(executor.getHistory().size() - 1);
            assertTrue(queryGql.contains("n.`status` = 'PUBLISHED'"), queryGql);
            assertTrue(
                    queryGql.contains("n.`publishDate` >= date('2026-01-01', '%Y-%m-%d')"),
                    queryGql);
            assertTrue(queryGql.contains("n.`customCsv` = 'alpha|beta'"), queryGql);

            // Microseconds, negative durations, and invalid vector dimensions
            TypeHandlerRegistry registry = TypeHandlerRegistry.getDefault();
            assertEquals(
                    "local_time('09:30:05.123456', '%H:%M:%S')",
                    registry.toGqlLiteral(LocalTime.of(9, 30, 5, 123_456_789), null));
            assertEquals(
                    "duration({years: 0, months: -2})",
                    registry.toGqlLiteral(new NDuration(true, 0, -2, 0, 0, 0, 0, 0), null));
            assertThrows(
                    IllegalArgumentException.class,
                () ->
                            registry.toGqlLiteral(
                                    new EmbeddingVector(3, Arrays.asList(0.1f, 0.2f)), null));
        }
    }

    @Test
    void generatesNebula5GraphTypeDdlFromRegisteredEntities() {
        NebulaOgmSessionFactory factory =
                new NebulaOrmBuilder()
                        .graph("knowledge")
                        .executor(new InMemoryGqlExecutor())
                        .addTypeHandler(EmailAddress.class, new EmailTypeHandler())
                        .addEntities(RichArticle.class, Citation.class)
                        .build();

        String ddl = factory.generateSchemaDdl("knowledge_type");
        assertTrue(ddl.startsWith("CREATE GRAPH TYPE IF NOT EXISTS `knowledge_type` AS {"), ddl);
        assertTrue(ddl.contains("NODE `Article` (LABEL `Article` {"), ddl);
        assertTrue(ddl.contains("`id` INT64 PRIMARY KEY"), ddl);
        assertTrue(ddl.contains("`publishDate` DATE"), ddl);
        assertTrue(ddl.contains("`publishTime` LOCAL TIME"), ddl);
        assertTrue(ddl.contains("`createdAt` LOCAL DATETIME"), ddl);
        assertTrue(ddl.contains("`zonedTime` ZONED TIME"), ddl);
        assertTrue(ddl.contains("`updatedAt` ZONED DATETIME"), ddl);
        assertTrue(ddl.contains("`retention` DURATION"), ddl);
        assertTrue(ddl.contains("`embedding` VECTOR<3, FLOAT>"), ddl);
        assertTrue(ddl.contains("`tags` LIST<STRING>"), ddl);
        assertTrue(ddl.contains("`categories` SET<INT32>"), ddl);
        assertTrue(ddl.contains("`metrics` MAP<STRING, INT64>"), ddl);
        assertTrue(
                ddl.contains("EDGE `Cites` (`Article`)-[:`Cites` {`citedOn` DATE}]->(`Article`)"),
                ddl);
        assertTrue(
                ddl.contains("EDGE `RelatedTo` (`Article`)-[:`RelatedTo`]->(`Article`)"), ddl);

        assertThrows(
                IllegalArgumentException.class,
            () -> GraphSchemaGenerator.generateGraphTypeDdl("bad_type", VectorWithoutDim.class));
        assertEquals(
                "CREATE GRAPH TYPE IF NOT EXISTS `empty_type` AS {}",
                GraphSchemaGenerator.generateGraphTypeDdl("empty_type", Collections.emptyList()));
    }
}
