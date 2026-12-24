package com.vesoft.nebula.ogm.examples.showcase;

import com.vesoft.nebula.driver.graph.data.EmbeddingVector;
import com.vesoft.nebula.orm.config.NebulaOrmBuilder;
import com.vesoft.nebula.orm.event.OgmEvent;
import com.vesoft.nebula.orm.event.OgmEventListener;
import com.vesoft.nebula.orm.exception.OptimisticLockingException;
import com.vesoft.nebula.orm.executor.InMemoryGqlExecutor;
import com.vesoft.nebula.orm.mapping.NebulaRow;
import com.vesoft.nebula.orm.plugin.GqlInterceptor;
import com.vesoft.nebula.orm.plugin.LoggingGqlInterceptor;
import com.vesoft.nebula.orm.session.Cursor;
import com.vesoft.nebula.orm.session.NebulaOgmSession;
import com.vesoft.nebula.orm.session.NebulaOgmSessionFactory;
import com.vesoft.nebula.orm.session.NodeQuery;
import com.vesoft.nebula.orm.session.NodeQuery.Direction;
import com.vesoft.nebula.orm.session.NodeQuery.Filter;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Self-contained runnable showcase of NebulaGraph OGM + MyBatis features (no live server needed).
 */
public final class OgmFeatureShowcaseExample {
    private OgmFeatureShowcaseExample() {
    }

    public static void main(String[] args) {
        InMemoryGqlExecutor executor = new InMemoryGqlExecutor();

        // Audit interceptor printing every GQL operation passing through the plugin chain
        GqlInterceptor auditPlugin = invocation -> {
            System.out.printf("  [Plugin %s] %s%n",
                    invocation.getOperationType(), invocation.getGql());
            return invocation.proceed();
        };

        // Entity lifecycle listener automatically setting updatedAt on PRE_SAVE
        OgmEventListener timestampListener = new OgmEventListener() {
            @Override
            public void onPreSave(OgmEvent event) {
                if (event.getEntity() instanceof Article) {
                    ((Article) event.getEntity()).setUpdatedAt(
                            LocalDateTime.of(2026, 6, 1, 12, 0, 0));
                }
            }
        };

        // 1. Package scanning + plugin chain + lifecycle listener + local cache + camelCase
        NebulaOgmSessionFactory factory = new NebulaOrmBuilder()
                .graph("knowledge_graph")
                .executor(executor)
                .scanEntities("com.vesoft.nebula.ogm.examples.showcase")
                .scanMappers("com.vesoft.nebula.ogm.examples.showcase")
                .addInterceptor(auditPlugin)
                .addInterceptor(new LoggingGqlInterceptor(1000L))
                .addEventListener(timestampListener)
                .mapUnderscoreToCamelCase(true)
                .localCacheEnabled(true)
                .build();

        // 2. Generate NebulaGraph 5.x CREATE GRAPH TYPE DDL directly from @NodeEntity/@RelationshipEntity
        System.out.println("=== 1. Generated NebulaGraph 5.x Schema DDL ===");
        System.out.println(factory.generateSchemaDdl("knowledge_graph_type"));

        try (NebulaOgmSession session = factory.openSession()) {
            // 3. Auto ID generation (UUID + Snowflake), Nebula 5.x types, @Version optimistic locking
            System.out.println("\n=== 2. Entity Save (@GeneratedValue, @Version, Nebula 5.x Types) ===");
            Author author = new Author("Ada Lovelace");
            Article article = new Article(
                    "Graph Modeling with NebulaGraph 5",
                    Article.Status.PUBLISHED,
                    LocalDate.of(2026, 5, 20),
                    Arrays.asList("nebulagraph", "ogm", "gql"),
                    new EmbeddingVector(3, Arrays.asList(0.12f, 0.85f, 0.44f)));
            AuthoredEdge edge = new AuthoredEdge(
                    author, article, "Lead Author", LocalDate.of(2026, 5, 1));
            author.getArticles().add(edge);
            article.getAuthors().add(edge);

            executor.setNextUpdateCount(1);
            session.save(author);
            System.out.printf("  Assigned Author UUID=%s, Article SnowflakeId=%d, Version=%d%n",
                    author.getId(), article.getId(), article.getVersion());

            // Versioned update increments version 0 -> 1
            article.setTitle("Graph Modeling with NebulaGraph 5 (2nd Ed.)");
            session.save(article, 0);
            System.out.printf("  Updated Article Version=%d%n", article.getVersion());

            // Simulate concurrent modification conflict (0 rows matched WHERE version = 1)
            executor.setNextUpdateCount(0);
            try {
                session.save(article, 0);
            } catch (OptimisticLockingException conflict) {
                System.out.println("  Caught expected conflict: " + conflict.getMessage());
            }
            executor.setNextUpdateCount(1);

            // 4. MyBatis Dynamic XML Mapper (<sql>/<include>, <where>/<if>/<bind>/<choose>/<foreach>, <set>)
            System.out.println("\n=== 3. Dynamic XML Mapper + ResultMap + Local Cache + Cursor ===");
            Map<String, Object> articleRow = new LinkedHashMap<>();
            articleRow.put("article_id", article.getId());
            articleRow.put("article_title", article.getTitle());
            articleRow.put("status", "PUBLISHED");
            articleRow.put("publish_date", LocalDate.of(2026, 5, 20));
            articleRow.put("version", 1L);
            executor.setNextRows(Collections.singletonList(NebulaRow.of(articleRow)));

            ArticleMapper mapper = session.getMapper(ArticleMapper.class);
            ArticleSearchCriteria criteria = new ArticleSearchCriteria()
                    .setKeyword("Nebula")
                    .setStatus(Article.Status.PUBLISHED)
                    .setPublishedAfter(LocalDate.of(2026, 1, 1))
                    .setIds(Collections.singletonList(article.getId()))
                    .setOrderBy("date_desc");
            List<Article> results = mapper.search(criteria);
            System.out.println("  First search hit DB -> @PostLoad summary: "
                    + results.get(0).getSummary());

            int queriesBeforeSecondCall = executor.getHistory().size();
            mapper.search(criteria);
            System.out.printf("  Second identical search served from local cache? %s%n",
                    executor.getHistory().size() == queriesBeforeSecondCall);

            // Dynamic <set> patch invalidates local cache
            mapper.patchArticle(article.getId(), "NebulaGraph 5 OGM Guide", null);

            // Streaming Cursor<String>
            executor.setNextRows(Arrays.asList(
                    NebulaRow.of(Collections.singletonMap("title", "NebulaGraph 5 OGM Guide")),
                    NebulaRow.of(Collections.singletonMap("title", "Vector Search in GQL"))));
            System.out.print("  Streamed titles via Cursor: ");
            try (Cursor<String> cursor = mapper.streamTitles()) {
                for (String title : cursor) {
                    System.out.print("[" + title + "] ");
                }
            }
            System.out.println();

            // 5. Complete Session CRUD: NodeQuery shorthand filters, count, detachDelete
            System.out.println("\n=== 4. Enhanced NodeQuery, Count & Detach Delete ===");
            NodeQuery richQuery = NodeQuery.builder()
                    .where(Filter.and(
                            Filter.eq("status", Article.Status.PUBLISHED),
                            Filter.startsWith("title", "Nebula"),
                            Filter.between(
                                    "publishDate",
                                    LocalDate.of(2026, 1, 1),
                                    LocalDate.of(2026, 12, 31))))
                    .orderBy("publishDate", Direction.DESC)
                    .page(0, 10)
                    .build();
            executor.setNextRows(Collections.singletonList(
                    NebulaRow.of(Collections.singletonMap("total", 1L))));
            System.out.println("  Matching published articles count: "
                    + session.count(Article.class, richQuery));

            session.detachDelete(article);
            System.out.println("  Detached and deleted article id=" + article.getId());
        }
    }
}
