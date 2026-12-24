# nebula-ogm-java

Object graph mapping for NebulaGraph with annotation and XML GQL mappers. The Maven coordinates are `com.vesoft:nebula-ogm:5.0-SNAPSHOT`. The project targets Java 8 and uses Nebula Java Driver `5.4-SNAPSHOT`.

## What is included

- Annotation-based node and relationship entities (`@NodeEntity`, `@RelationshipEntity`, `@Id`, `@GeneratedValue`, `@Version`, `@Property`, `@Convert`, `@VectorField`, `@PostLoad`, `@Relationship`, `@StartNode`, `@EndNode`, `@Transient`) with cascading saves and depth-controlled loads
- Complete Session CRUD: `save` / `saveAll`, `load` / `loadAll` / `loadAllByIds` / `loadPage` (`Page<T>`), `count`, `existsById`, `delete` / `detachDelete` / `deleteById` / `detachDeleteById` / `deleteAll`, plus ad-hoc `query`, `queryForObject`, `execute`, and streaming `queryCursor` / `selectCursor` (`Cursor<T>`)
- Rich NebulaGraph 5.x type system & custom `TypeHandler` / `@Convert`: `LocalDate`, `LocalTime`, `LocalDateTime`, `OffsetTime`, `ZonedDateTime`, `Instant`, `NDuration`, `EmbeddingVector`, `Enum`, `UUID`, `List<T>`, `Set<T>`, `Map<K, V>`
- Annotation & XML mapper API (`@Mapper`, `@Select`, `@Insert`, `@Update`, `@Delete`, `@Param`) with MyBatis-style dynamic GQL: `<if>`, `<choose>`/`<when>`/`<otherwise>`, `<where>`, `<set>`, `<trim>`, `<foreach>`, `<bind>`, `<sql>`/`<include>`, and `<resultMap>`
- Flexible result mapping: POJO / primitive / `Optional<T>` / `Set<T>` / `List<T>` / `Map<String, Object>` / `Cursor<T>`, `@Property` & `mapUnderscoreToCamelCase`, and direct hydration from Nebula SDK `Node`, `Edge`, and `NRecord`
- MyBatis-style `GqlInterceptor` plugin chain (including `LoggingGqlInterceptor`), optional session-scoped local cache (`localCacheEnabled`), `OgmEventListener` lifecycle hooks, package scanning (`scanEntities` / `scanMappers`), and `GraphSchemaGenerator` DDL generation
- Real NebulaGraph 5.x driver execution (`NebulaPool` or single `NebulaClient`, per-request timeout, `skipGraphSelection`, and `StreamingResultSet` cursors)

## Quick try

```bash
mvn test
mvn -DskipTests install
mvn -f examples/pom.xml test
mvn -f examples/pom.xml compile exec:exec -Dexample.mainClass=com.vesoft.nebula.ogm.examples.quickstart.OrmBootstrap
mvn -f examples/pom.xml compile exec:exec -Dexample.mainClass=com.vesoft.nebula.ogm.examples.showcase.OgmFeatureShowcaseExample
```

See [examples/README.md](examples/README.md) for all offline and live NebulaGraph 5.x examples.

## Map graph entities

Use `@NodeEntity` for nodes and `@RelationshipEntity` for directed edges. By default, the Java class name is the graph type name and Java field names are property names. Supply an explicit name in the type annotation or on a field with `@Property("graph_name")`. Use `@Transient` for local state. Each entity needs a no-argument constructor. Scalar fields support strings, booleans and numeric types. Use boxed fields for nullable properties.

Mark the node's schema primary key with `@Id` and assign it in Java before saving. Use its Java string or integral type when loading a node or supplying a relationship endpoint ID. Mark relationship endpoints with `@StartNode` and `@EndNode`. The edge type in the graph schema must use the ordered endpoint pair as its key.

The bundled `Player` and `Follow` classes in `examples` (`com.vesoft.nebula.ogm.examples.quickstart`) map to the `Player` node type (`id INT64 PRIMARY KEY, name STRING, age INT64`) and the directed `Follow` edge type from `Player` to `Player`. Create the graph schema before using the session. With `graph` and `executor` configured as in the driver example below, use the following from application code.

```java
import com.vesoft.nebula.ogm.examples.quickstart.Follow;
import com.vesoft.nebula.ogm.examples.quickstart.Player;
import com.vesoft.nebula.orm.config.NebulaOrmBuilder;
import com.vesoft.nebula.orm.session.NebulaOgmSession;
import com.vesoft.nebula.orm.session.NebulaOgmSessionFactory;

NebulaOgmSessionFactory factory = new NebulaOrmBuilder()
    .graph(graph)
    .executor(executor)
    .addEntity(Player.class)
    .addEntity(Follow.class)
    .build();

try (NebulaOgmSession session = factory.openSession()) {
    Player alice = new Player();
    alice.setId(1L);
    alice.setName("Alice");
    alice.setAge(25);
    session.save(alice);

    Player bob = new Player();
    bob.setId(2L);
    bob.setName("Bob");
    bob.setAge(26);
    session.save(bob);

    session.save(new Follow(alice, bob));
    Player reloaded = session.load(Player.class, 1L);
    Follow follow = session.loadRelationship(Follow.class, 1L, 2L);
    session.delete(follow);
}
```

For standalone nodes and edges, `save` sends an `INSERT OR UPDATE` statement with the mapped properties. Save endpoint nodes before saving a standalone edge, or use the depth overload to save them together. `load` and `loadRelationship` return `null` for missing data. `loadAll` returns all nodes of the registered type, and loading a relationship includes both endpoint objects. Delete attached relationships before deleting a node. Writes return the executor's affected node and edge count.

Use `NebulaOrmBuilder.build()` to obtain a `NebulaOgmSessionFactory`. The same session supports entity operations and `getMapper` for interfaces registered with `addMapper`.

### Save and load associations

Annotate a node field with `@Relationship` to map a directed edge. For a field containing other nodes, name the graph edge type explicitly. A field containing registered relationship entities can infer the edge type from their `@RelationshipEntity` annotation. Single entities, `List<T>`, `Set<T>`, and `Collection<T>` are supported. Direction defaults to `OUTGOING`. Use `direction = Relationship.Direction.INCOMING` for edges pointing to the owning node. Register the node types and any relationship entity types with the builder.

```java
@NodeEntity
class Person {
    @Id
    Long id;

    @Relationship(type = "Knows")
    List<Person> contacts = new ArrayList<>();
}
```

With `Person` registered and a `Knows` edge type from `Person` to `Person` in the schema, attach contacts to the root node and save it in one call.

```java
session.save(person);                            // Save the entire reachable object graph.
session.save(person, 1);                         // Save the root, direct contacts, and their links.
Person root = session.load(Person.class, 1L, 0);  // Load only the root node.
Person graph = session.load(Person.class, 1L, 2); // Load associations up to two hops away.
```

Depth `0` operates on the root alone, a positive depth counts relationship hops, and `-1` traverses every reachable mapped association. `load(type, id)` and `loadAll(type)` default to one hop. For a relationship entity root, `save(edge)` uses existing endpoints and `save(edge, 1)` also saves those endpoints. `loadRelationship(type, startId, endId, depth)` expands associations from the two endpoints.

During a load, shared nodes and relationship entities reuse the same Java instances, including across cycles. A save expects a single Java object per mapped identity. For relationship entity fields, set both endpoints and reference the owning node instance at the annotated end. Cascade writes use separate GQL statements and can partially succeed if the server rejects a later write.

### Save after removing associations

Use `RelationshipSaveMode.PRESERVE` to keep existing edges when you remove elements from a collection. This is also the default for both existing `save` overloads. Choose `RelationshipSaveMode.DELETE_REMOVED` to synchronize the removal to NebulaGraph.

```java
import com.vesoft.nebula.orm.session.RelationshipSaveMode;

Person person = session.load(Person.class, 1L, 1);
person.contacts.removeIf(contact -> contact.id.equals(2L));
session.save(person, 1, RelationshipSaveMode.DELETE_REMOVED);
```

Load and save the same entity instance in the same session to synchronize removals. The save depth controls which loaded fields participate. A save at depth zero only writes the root. The session tracks edges read from loaded fields and edges later saved through those fields. Closing the session clears that record.

Synchronization deletes only the matching edge type and ordered endpoint pair for each removal. It preserves both endpoint nodes, associations outside the loaded fields, and edges added to the graph after the load. After a successful deletion, the session also removes the edge from any loaded inverse field that still contains it. You can choose `PRESERVE` first and synchronize the same edit later with `DELETE_REMOVED` in the same session.

### Filter, sort and page nodes

Use `NodeQuery` with `loadAll` to query mapped node properties. Property names can use Java field names or the corresponding graph property names declared with `@Property`. Filters support comparisons, `LIKE`, `IN`, null checks, and grouped `AND` and `OR`.

```java
import com.vesoft.nebula.orm.session.NodeQuery;
import com.vesoft.nebula.orm.session.NodeQuery.Comparison;
import com.vesoft.nebula.orm.session.NodeQuery.Direction;
import com.vesoft.nebula.orm.session.NodeQuery.Filter;

NodeQuery query = NodeQuery.builder()
    .where(Filter.and(
        Filter.compare("age", Comparison.GTE, 21),
        Filter.like("name", "A%")))
    .orderBy("age", Direction.DESC)
    .orderBy("name", Direction.ASC)
    .page(0, 10)
    .build();
List<Player> firstPage = session.loadAll(Player.class, query, 0);
```

Page indexes start at zero and page size must be positive. A paged query adds the mapped ID as an ascending tie-breaker unless you explicitly sort by it. NebulaGraph applies filters, sorting and pagination to the root nodes before associations are expanded. The depth overload uses `0` for root nodes alone. The shorter overload loads one hop.

## Integrate real Nebula Driver

Use a NebulaGraph service compatible with the configured 5.3-series driver. Configure the target graph using `NebulaOrmBuilder.graph(...)`. Create the pool once and close it when the application stops:

```java
import com.vesoft.nebula.driver.graph.net.NebulaPool;
import com.vesoft.nebula.orm.annotation.Mapper;
import com.vesoft.nebula.orm.annotation.Param;
import com.vesoft.nebula.orm.annotation.Select;
import com.vesoft.nebula.orm.config.NebulaOrmBuilder;
import com.vesoft.nebula.orm.executor.NebulaDriverExecutor;
import com.vesoft.nebula.orm.session.NebulaOgmSession;
import com.vesoft.nebula.orm.session.NebulaOgmSessionFactory;

@Mapper
interface EchoMapper {
    @Select("RETURN #{value} AS echoed")
    String echo(@Param("value") String value);
}

// In application startup; supply credentials through your secret manager.
String graph = System.getenv("NEBULA_GRAPH");
NebulaPool pool = NebulaPool.builder(System.getenv("NEBULA_ADDRESS"),
    System.getenv("NEBULA_USER"), System.getenv("NEBULA_PASSWORD")).build();
try {
    NebulaOgmSessionFactory factory = new NebulaOrmBuilder()
        .graph(graph)
        .executor(new NebulaDriverExecutor(pool, graph))
        .addMapper(EchoMapper.class)
        .build();
    try (NebulaOgmSession session = factory.openSession()) {
        System.out.println(session.getMapper(EchoMapper.class).echo("hello"));
    }
} finally {
    pool.close();
}
```

The executor borrows and returns a client per operation, and executes `SESSION SET GRAPH` on each borrow. Its graph name must match `[A-Za-z_][A-Za-z0-9_]*`; it does not own the pool. Mapper statements must be trusted and must not change session graph or other session state. The `OrmBootstrap` and `OgmFeatureShowcaseExample` classes in `examples/` use an in-memory executor and do not connect to a server.

The former `NebulaOrmBuilder.space(...)` and `NebulaOrmConfiguration.getSpace()` methods have been removed. Migrate existing calls to `graph(...)` and `getGraph()`.

## GQL 5.x examples and scope

`PlayerMapper` demonstrates typed `MATCH`, property projections, `LIMIT`, `INSERT`, `INSERT OR IGNORE`, `INSERT OR REPLACE`, `INSERT OR UPDATE`, `MATCH ... SET`, `DELETE` and `DETACH DELETE`. Its sample `Player` type has an integer `id`, `name` and `age`; the traversal also requires a `Follow` edge type. `MovieGenreMapper` demonstrates matching `Movie` and `Genre` endpoints, inserting a directed `WithGenre` edge using the four modes, counting edges, and deleting an edge. Register the mappers with `NebulaOrmBuilder.addMapper(...)`. Your graph types, properties and permissions must match the examples.

Examples were checked against the supplied 5.x reference: `dql/match.md`, `dql/return.md`, `dql/clauses/limit.md`, `dml/insert.md`, `dml/set.md`, `dml/delete.md`, `fe/literals.md`, and `executions/parameters.md`. `@Insert`, `@Update` and `@Delete` send the full rendered statement to the update executor, including a leading `MATCH`; they do not interpret GQL, resolve conflicts, or create missing endpoints. The server determines conflict and deletion semantics.

This is not a full GQL parser or validator: arbitrary trusted GQL is passed through, and there is no guarantee that every documented statement, type, expression, clause or schema is supported. Unit tests verify rendering and forwarding using mocks, not server syntax. Use the optional integration tests and a compatible server to verify actual behavior.

## Batch insert

`ActorMovieMapper.insertBatch` is defined in `examples/src/main/resources/com/vesoft/nebula/ogm/examples/quickstart/ActorMovieMapper.xml`, using the supplied `TABLE ... USE movie ... FOR ... INSERT` syntax. Register the interface and configure the executor for the `movie` graph:

```java
NebulaOgmSessionFactory factory = new NebulaOrmBuilder()
    .graph("movie")
    .executor(executor)
    .addMapper(ActorMovieMapper.class)
    .build();
```

Then call it with rows:

```java
try (NebulaOgmSession session = factory.openSession()) {
    int affected = session.getMapper(ActorMovieMapper.class).insertBatch(Arrays.asList(
        new ActorMovie(2, 20001, "Movie1"),
        new ActorMovie(3, 20002, "Movie2"),
        new ActorMovie(4, 20003, "Movie3")));
}
```

The mapper expands the rows into one statement and calls the update executor once; it is not JDBC-style batch execution and does not automatically split large lists. Empty or null collections are rejected before execution. Null elements can only be used as scalar `#{item}` values; property access on a null element fails. Returned counts follow the executor's existing node/edge count semantics, not necessarily the input row count. The server controls matching, conflicts and atomicity. The example uses a literal `movie` graph and requires compatible `Actor`, `Movie` and `Act` schema and permissions. Its exact syntax follows the supplied example and has only been tested for rendering/forwarding, not against a live server; verify it on the target version before use.

## XML mapper files

For every registered interface, the builder automatically looks for a same-package, same-name classpath resource, e.g. `com/vesoft/nebula/ogm/examples/quickstart/ActorMovieMapper.xml`. To use another location, register both the interface and the classpath-relative resource with `.addMapper(MyMapper.class).addMapperXml("mappers/MyMapper.xml")`. Explicit resources are resolved with the thread context class loader; both mechanisms work with resources in JARs. Missing explicit resources and ambiguous duplicate classpath resources fail at build time.

The root is `<mapper namespace="fully.qualified.Interface">`; the namespace must be a registered `@Mapper` interface. Its `<select>`, `<insert>`, `<update>` and `<delete>` children each have an `id` matching an interface method. Reusable `<sql id="...">` fragments (`<include refid="..."/>`) and `<resultMap id="..." type="...">` (`<id>`, `<result column="..." property="..." typeHandler="..."/>`) are supported, along with MyBatis-style dynamic elements: `<if test="...">`, `<choose>`/`<when>`/`<otherwise>`, `<where>`, `<set>`, `<trim>`, `<bind>`, and `<foreach>`. Method overloads and duplicate statement IDs, including annotation/XML conflicts, are rejected. MyBatis DTD/DOCTYPE declarations, external entities, arbitrary OGNL method invocation, and `${}` remain disabled for safety. Mapper XML and query templates must be trusted.

Inside a statement, `<foreach collection="rows" item="row" index="i" open="..." close="..." separator="...">...</foreach>` expands a collection. `collection` refers to a named parameter (for example `@Param("rows")`); a single unannotated list also has `list` and `collection` aliases, other collections have `collection`, and arrays have `array`. Multiple or explicitly named arguments use `@Param` names or `arg0`, `arg1`, etc. Iterables, arrays and maps are supported; `index` is the zero-based index or map key. Nested loops and `#{row.property}` paths through maps and public JavaBean getters are supported. Each placeholder must resolve to a supported scalar. Escape XML-sensitive text such as `<` and `&` (or use CDATA); `&#10;` preserves a newline in attributes. Existing annotation `<script>` / `<foreach>` templates remain supported.

To run the optional integration test against a configured server and existing graph:

```bash
export NEBULA_ADDRESS='localhost:9669'
export NEBULA_USER='your-user'
export NEBULA_PASSWORD='your-password'
export NEBULA_GRAPH='your_graph'
mvn -Dtest=NebulaDriverIntegrationTest test
```

The address is an example; use the endpoint and credentials for your 5.3-series deployment. This suite runs when both `NEBULA_ADDRESS` and `NEBULA_GRAPH` are set. Do not commit credentials.

`NebulaIsolatedIntegrationTest` checks authentication and graph listing with the connection settings alone. Its opt-in tests each create a uniquely named graph type and graph in the current schema and drop both during cleanup. They exercise mapper CRUD, XML batch inserts, nullable properties, cascade depth, and preserving or deleting edges removed from loaded associations. Run with an account that has permission to create and drop temporary graph objects. The suite logs generated object names to help identify leftovers if a run is interrupted. Set `NEBULA_ADDRESS`, `NEBULA_USER`, and `NEBULA_PASSWORD`, then run:

```bash
NEBULA_ISOLATED_TEST=true mvn -Dtest=NebulaIsolatedIntegrationTest test
```

Do not enable this test against a server where temporary graph creation is prohibited. It is not a full GQL compatibility suite.

The separate write integration test is disabled by default. To enable it, use a **disposable graph** with `Player` (`id`, `name`, `age`), `Movie` (`id`), `Genre` (`id`) and `WithGenre` schemas, a currently unused player ID, and existing movie/genre endpoints without a matching edge. It mutates data; successful execution deletes the test player and edge, but a failure can leave data behind:

```bash
export NEBULA_WRITE_TEST='true'
export NEBULA_TEST_PLAYER_ID='11'
export NEBULA_TEST_MOVIE_ID='10000'
export NEBULA_TEST_GENRE_ID='11002'
mvn -Dtest=NebulaDriverIntegrationTest test
```

Set the connection variables shown above as well. Choose IDs appropriate for the disposable graph. The test checks node and edge state after insert, conflict handling, update and deletion; it does not verify every GQL construct or schema.

## Limitations

- The current `NebulaClient.execute` API accepts a query string, not a per-query parameter map. `#{...}` therefore renders scalar literals, escaping strings per `fe/literals.md` and rejecting unsupported types. It is **not prepared-statement binding**; query templates must be trusted, and placeholders must not be put inside quotes. `${...}` is rejected. GQL's query-level `PARAMETERS` clause and session parameters are documented by the server, but this ORM does not automatically generate or manage them.
- Driver `ExtraInfo` cannot distinguish a genuine zero count from a missing summary. The executor returns the sum of affected nodes and edges, or `0` if `ExtraInfo` is null; consequently `0` does not prove that the server supplied a count. Errors throw exceptions instead of returning a count.
- Applications manage schema and ID assignment. Cascade reads issue a query per expanded node and mapped association. Use explicit GQL mappers for multi-edge keys or custom traversals. For POJO projections in mappers, alias result columns to Java field names.
