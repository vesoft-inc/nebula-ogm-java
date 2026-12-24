# Examples

This module contains runnable examples organized by scenario:

1. **Quickstart (`com.vesoft.nebula.ogm.examples.quickstart`)**:
   - `OrmBootstrap` (offline): minimal in-memory mapper demo using `Player`, `Follow`, `PlayerMapper`, and `MovieGenreMapper`.
   - `MovieGenreExample` (live server): CLI demonstrating edge `INSERT` / `INSERT OR IGNORE` / `INSERT OR REPLACE` / `INSERT OR UPDATE` / `COUNT` / `DELETE`.
   - `ActorMovieMapper` & `ActorMovieMapper.xml`: XML `<foreach>` batch insert using NebulaGraph 5.x `TABLE` variables.
2. **Feature Showcase (`com.vesoft.nebula.ogm.examples.showcase`)**:
   - `OgmFeatureShowcaseExample` (offline): demonstrates DDL generation (`GraphSchemaGenerator`), `@GeneratedValue` (`UuidStrategy`, `SnowflakeIdStrategy`), `@Version` optimistic locking, `@PostLoad`, `OgmEventListener`, NebulaGraph 5.x native types (`LocalDate`, `LocalDateTime`, `Enum`, `List<String>`, `EmbeddingVector`), MyBatis dynamic XML GQL (`<sql>`/`<include>`, `<where>`, `<if>`, `<choose>`, `<bind>`, `<foreach>`, `<set>`, `<resultMap>`), `GqlInterceptor` plugins, session local cache, streaming `Cursor`, and `detachDelete`.
3. **Person and Movie (`com.vesoft.nebula.ogm.examples.movies`)**:
   - `MovieExample` (live server): creates a temporary NebulaGraph 5.x graph from `movies.gql` and walks through entity mapping, cascading saves, `MovieMapper` dynamic XML queries, paged `loadPage`, depth-controlled loads, and `PRESERVE` vs `DELETE_REMOVED`.

## Run Tests and Offline Examples

From the repository root:

```bash
mvn -DskipTests install
mvn -f examples/pom.xml test
mvn -f examples/pom.xml compile exec:exec -Dexample.mainClass=com.vesoft.nebula.ogm.examples.quickstart.OrmBootstrap
mvn -f examples/pom.xml compile exec:exec -Dexample.mainClass=com.vesoft.nebula.ogm.examples.showcase.OgmFeatureShowcaseExample
```

## Run Person and Movie against NebulaGraph

Use Java 8 or newer, Maven, and a compatible NebulaGraph 5.x database. The example creates a randomly named graph and graph type in the current schema and drops both on exit.

Set `NEBULA_ADDRESS` (`host:port`), `NEBULA_USER`, and `NEBULA_PASSWORD`, then run:

```bash
mvn -DskipTests install
mvn -f examples/pom.xml compile exec:exec
```
