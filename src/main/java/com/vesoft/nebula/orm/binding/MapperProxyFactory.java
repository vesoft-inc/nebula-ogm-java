package com.vesoft.nebula.orm.binding;

import com.vesoft.nebula.orm.session.NebulaOgmSession;
import java.lang.reflect.Proxy;

public class MapperProxyFactory {

    @SuppressWarnings("unchecked")
    public <T> T newInstance(Class<T> mapperInterface, NebulaOgmSession session) {
        MapperProxy<T> handler = new MapperProxy<T>(mapperInterface, session);
        return (T) Proxy.newProxyInstance(
            mapperInterface.getClassLoader(),
            new Class<?>[]{mapperInterface},
            handler
        );
    }
}

