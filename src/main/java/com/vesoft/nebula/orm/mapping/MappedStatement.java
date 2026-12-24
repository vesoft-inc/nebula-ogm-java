package com.vesoft.nebula.orm.mapping;

public class MappedStatement {
    private final String id;
    private final SqlCommandType commandType;
    private final String gql;
    private final Class<?> resultType;
    private final ResultMap resultMap;

    public MappedStatement(
            String id, SqlCommandType commandType, String gql, Class<?> resultType) {
        this(id, commandType, gql, resultType, null);
    }

    public MappedStatement(
            String id,
            SqlCommandType commandType,
            String gql,
            Class<?> resultType,
            ResultMap resultMap) {
        this.id = id;
        this.commandType = commandType;
        this.gql = gql;
        this.resultType = resultType;
        this.resultMap = resultMap;
    }

    public String getId() {
        return id;
    }

    public SqlCommandType getCommandType() {
        return commandType;
    }

    public String getGql() {
        return gql;
    }

    public Class<?> getResultType() {
        return resultType;
    }

    public ResultMap getResultMap() {
        return resultMap;
    }
}
