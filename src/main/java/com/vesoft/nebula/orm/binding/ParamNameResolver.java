package com.vesoft.nebula.orm.binding;

import com.vesoft.nebula.orm.annotation.Param;
import com.vesoft.nebula.orm.type.TypeHandlerRegistry;
import java.beans.IntrospectionException;
import java.beans.Introspector;
import java.beans.PropertyDescriptor;
import java.lang.annotation.Annotation;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Resolves mapper method arguments and direct session parameter objects into template binding maps.
 */
public final class ParamNameResolver {
    private ParamNameResolver() {
    }

    static Map<String, Object> resolve(Method method, Object[] args) {
        Map<String, Object> values = new LinkedHashMap<String, Object>();
        if (args == null || args.length == 0) {
            return values;
        }
        Annotation[][] annotations = method.getParameterAnnotations();
        for (int i = 0; i < args.length; i++) {
            String key = "arg" + i;
            boolean named = false;
            for (Annotation annotation : annotations[i]) {
                if (annotation instanceof Param) {
                    key = ((Param) annotation).value();
                    named = true;
                    break;
                }
            }
            values.put(key, args[i]);
            if (args.length == 1 && !named && args[i] != null) {
                populateSingleUnannotated(args[i], values);
            }
        }
        return values;
    }

    /**
     * Convert a parameter passed to {@code NebulaOgmSession.selectOne/selectList/update/rawQuery}
     * into a parameter map. Supports {@code null}, {@code Map}, collections, arrays, scalars, and
     * POJO beans.
     */
    public static Map<String, Object> toParameterMap(Object parameter) {
        if (parameter == null) {
            return Collections.emptyMap();
        }
        if (parameter instanceof Map<?, ?>) {
            Map<String, Object> copy = new LinkedHashMap<String, Object>();
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) parameter).entrySet()) {
                copy.put(String.valueOf(entry.getKey()), entry.getValue());
            }
            return copy;
        }
        Map<String, Object> values = new LinkedHashMap<String, Object>();
        values.put("arg0", parameter);
        values.put("_parameter", parameter);
        populateSingleUnannotated(parameter, values);
        return values;
    }

    private static void populateSingleUnannotated(Object single, Map<String, Object> values) {
        if (single instanceof Collection<?>) {
            values.put("collection", single);
            if (single instanceof List<?>) {
                values.put("list", single);
            }
            return;
        }
        if (single.getClass().isArray()) {
            values.put("array", single);
            return;
        }
        if (single instanceof Map<?, ?>) {
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) single).entrySet()) {
                if (entry.getKey() != null) {
                    values.putIfAbsent(String.valueOf(entry.getKey()), entry.getValue());
                }
            }
            return;
        }
        if (TypeHandlerRegistry.isBuiltInScalar(single.getClass())) {
            values.putIfAbsent("value", single);
            return;
        }
        unpackBeanProperties(single, values);
    }

    private static void unpackBeanProperties(Object bean, Map<String, Object> values) {
        try {
            for (PropertyDescriptor descriptor :
                    Introspector.getBeanInfo(bean.getClass()).getPropertyDescriptors()) {
                String name = descriptor.getName();
                if ("class".equals(name) || descriptor.getReadMethod() == null) {
                    continue;
                }
                values.putIfAbsent(name, descriptor.getReadMethod().invoke(bean));
            }
        } catch (IntrospectionException | IllegalAccessException | InvocationTargetException e) {
            throw new IllegalArgumentException(
                    "Cannot inspect parameter bean " + bean.getClass().getName(), e);
        }
        for (Class<?> current = bean.getClass();
                current != null && current != Object.class;
                current = current.getSuperclass()) {
            for (Field field : current.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || field.isSynthetic()) {
                    continue;
                }
                if (values.containsKey(field.getName())) {
                    continue;
                }
                try {
                    field.setAccessible(true);
                    values.put(field.getName(), field.get(bean));
                } catch (IllegalAccessException e) {
                    throw new IllegalArgumentException(
                            "Cannot read field " + field.getName() + " on "
                                    + bean.getClass().getName(),
                            e);
                }
            }
        }
    }
}
