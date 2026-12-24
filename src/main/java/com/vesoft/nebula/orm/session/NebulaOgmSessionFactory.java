package com.vesoft.nebula.orm.session;

import com.vesoft.nebula.orm.config.NebulaOrmConfiguration;
import java.util.Collection;

/** Opens sessions that share an executor configuration and validated entity mappings. */
public interface NebulaOgmSessionFactory {
    NebulaOgmSession openSession();

    /**
     * Generate a NebulaGraph 5.x {@code CREATE GRAPH TYPE IF NOT EXISTS} DDL statement from the
     * entity types registered with this factory.
     */
    default String generateSchemaDdl(String graphTypeName) {
        throw new UnsupportedOperationException(
                "Schema DDL generation is not supported by this factory");
    }

    static NebulaOgmSessionFactory create(
            NebulaOrmConfiguration configuration, Collection<Class<?>> entityTypes) {
        GraphEntityOperations entities = new GraphEntityOperations(configuration, entityTypes);
        return new NebulaOgmSessionFactory() {
            @Override
            public NebulaOgmSession openSession() {
                return new DefaultNebulaOgmSession(configuration, entities);
            }

            @Override
            public String generateSchemaDdl(String graphTypeName) {
                return GraphSchemaGenerator.generateGraphTypeDdl(graphTypeName, entities);
            }
        };
    }
}
