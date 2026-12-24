package com.vesoft.nebula.orm.executor;

import com.vesoft.nebula.orm.mapping.NebulaRow;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class InMemoryGqlExecutor implements GqlExecutor {
    private final List<String> history = new ArrayList<String>();
    private List<NebulaRow> nextRows = Collections.emptyList();
    private int nextUpdateCount = 1;

    @Override
    public List<NebulaRow> query(String graph, String gql) {
        history.add(graph + "::" + gql);
        return nextRows;
    }

    @Override
    public int update(String graph, String gql) {
        history.add(graph + "::" + gql);
        return nextUpdateCount;
    }

    public void setNextRows(List<NebulaRow> nextRows) {
        this.nextRows = nextRows;
    }

    public void setNextUpdateCount(int nextUpdateCount) {
        this.nextUpdateCount = nextUpdateCount;
    }

    public List<String> getHistory() {
        return Collections.unmodifiableList(history);
    }
}

