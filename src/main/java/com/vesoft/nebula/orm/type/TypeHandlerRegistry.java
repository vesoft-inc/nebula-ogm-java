package com.vesoft.nebula.orm.type;

import com.vesoft.nebula.driver.graph.data.EmbeddingVector;
import com.vesoft.nebula.driver.graph.data.NDuration;
import com.vesoft.nebula.driver.graph.data.NRecord;
import com.vesoft.nebula.driver.graph.data.ValueWrapper;
import java.lang.reflect.Constructor;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.OffsetTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.StringJoiner;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Central registry of built-in NebulaGraph 5.x type conversions and user-registered {@link
 * TypeHandler} instances.
 */
public final class TypeHandlerRegistry {
    private static final TypeHandlerRegistry DEFAULT = new TypeHandlerRegistry();
    private static final DateTimeFormatter OFFSET_COLON = DateTimeFormatter.ofPattern("xxx");

    private final Map<Class<?>, TypeHandler<?>> customHandlers = new ConcurrentHashMap<>();
    private final Map<Class<? extends TypeHandler<?>>, TypeHandler<?>> handlerInstances =
            new ConcurrentHashMap<>();

    public TypeHandlerRegistry() {
    }

    public static TypeHandlerRegistry getDefault() {
        return DEFAULT;
    }

    /** Register a custom type handler for the given Java type. */
    public <T> void register(Class<T> javaType, TypeHandler<? extends T> handler) {
        Objects.requireNonNull(javaType, "javaType");
        Objects.requireNonNull(handler, "handler");
        customHandlers.put(boxed(javaType), handler);
    }

    /** Resolve a registered custom handler for the exact type or a matching supertype/interface. */
    @SuppressWarnings("unchecked")
    public <T> TypeHandler<T> getHandler(Class<T> javaType) {
        if (javaType == null) {
            return null;
        }
        Class<?> boxedType = boxed(javaType);
        TypeHandler<?> exact = customHandlers.get(boxedType);
        if (exact != null) {
            return (TypeHandler<T>) exact;
        }
        for (Map.Entry<Class<?>, TypeHandler<?>> entry : customHandlers.entrySet()) {
            if (entry.getKey().isAssignableFrom(boxedType)) {
                return (TypeHandler<T>) entry.getValue();
            }
        }
        return null;
    }

    /**
     * Instantiate or reuse a handler class referenced by {@code @Convert} or XML resultMap.
     */
    public TypeHandler<?> resolveHandlerClass(Class<? extends TypeHandler<?>> handlerClass) {
        Objects.requireNonNull(handlerClass, "handlerClass");
        return handlerInstances.computeIfAbsent(
                handlerClass,
            type -> {
                try {
                    Constructor<? extends TypeHandler<?>> constructor =
                            type.getDeclaredConstructor();
                    constructor.setAccessible(true);
                    return constructor.newInstance();
                } catch (ReflectiveOperationException e) {
                    throw new IllegalArgumentException(
                            "Cannot instantiate TypeHandler "
                                    + type.getName()
                                    + " (requires a no-arg constructor)",
                            e);
                }
            });
    }

    /**
     * Check whether a field type is supported as a persisted entity property (scalar, temporal,
     * enum, vector, scalar collection/map, or backed by a {@link TypeHandler}).
     */
    public boolean isSupportedPropertyType(
            Class<?> rawType, Type genericType, TypeHandler<?> explicitHandler) {
        if (explicitHandler != null || getHandler(rawType) != null) {
            return true;
        }
        Class<?> type = boxed(rawType);
        if (isBuiltInScalar(type)) {
            return true;
        }
        if (List.class.isAssignableFrom(type) || Set.class.isAssignableFrom(type)) {
            if (!type.isAssignableFrom(
                    Set.class.isAssignableFrom(type) ? LinkedHashSet.class : ArrayList.class)) {
                return false;
            }
            if (!(genericType instanceof ParameterizedType)) {
                return false;
            }
            Type element = ((ParameterizedType) genericType).getActualTypeArguments()[0];
            return element instanceof Class<?> && isBuiltInScalar(boxed((Class<?>) element));
        }
        if (Map.class.isAssignableFrom(type)) {
            if (!type.isAssignableFrom(LinkedHashMap.class)
                    || !(genericType instanceof ParameterizedType)) {
                return false;
            }
            Type[] args = ((ParameterizedType) genericType).getActualTypeArguments();
            return args.length == 2
                    && args[0] instanceof Class<?>
                    && args[1] instanceof Class<?>
                    && isBuiltInScalar(boxed((Class<?>) args[0]))
                    && isBuiltInScalar(boxed((Class<?>) args[1]));
        }
        return false;
    }

    /** Render a Java value into a NebulaGraph 5.x GQL literal. */
    @SuppressWarnings("unchecked")
    public String toGqlLiteral(Object value, TypeHandler<?> explicitHandler) {
        if (value == null) {
            return "NULL";
        }
        if (explicitHandler != null) {
            return ((TypeHandler<Object>) explicitHandler).toGqlLiteral(value);
        }
        TypeHandler<Object> custom = (TypeHandler<Object>) getHandler(value.getClass());
        if (custom != null) {
            return custom.toGqlLiteral(value);
        }
        if (value instanceof Byte
                || value instanceof Short
                || value instanceof Integer
                || value instanceof Long
                || value instanceof BigInteger
                || value instanceof Boolean) {
            return String.valueOf(value);
        }
        if (value instanceof BigDecimal) {
            return ((BigDecimal) value).toPlainString();
        }
        if (value instanceof Float || value instanceof Double) {
            double number = ((Number) value).doubleValue();
            if (Double.isNaN(number) || Double.isInfinite(number)) {
                throw new IllegalArgumentException("Non-finite numbers are not supported");
            }
            return String.valueOf(value);
        }
        if (value instanceof String) {
            return formatStringLiteral((String) value);
        }
        if (value instanceof Enum<?>) {
            return formatStringLiteral(((Enum<?>) value).name());
        }
        if (value instanceof UUID) {
            return formatStringLiteral(value.toString());
        }
        if (value instanceof LocalDate) {
            String text = DateTimeFormatter.ISO_LOCAL_DATE.format((LocalDate) value);
            return "date(" + formatStringLiteral(text) + ", '%Y-%m-%d')";
        }
        if (value instanceof LocalTime) {
            return "local_time("
                    + formatStringLiteral(formatLocalTime((LocalTime) value))
                    + ", '%H:%M:%S')";
        }
        if (value instanceof LocalDateTime) {
            LocalDateTime dt = (LocalDateTime) value;
            String text =
                    DateTimeFormatter.ISO_LOCAL_DATE.format(dt.toLocalDate())
                            + "T"
                            + formatLocalTime(dt.toLocalTime());
            return "local_datetime(" + formatStringLiteral(text) + ", '%Y-%m-%dT%H:%M:%S')";
        }
        if (value instanceof OffsetTime) {
            OffsetTime ot = (OffsetTime) value;
            String text =
                    formatLocalTime(ot.toLocalTime()) + " " + formatZoneOffset(ot.getOffset());
            return "zoned_time(" + formatStringLiteral(text) + ", '%H:%M:%S %Ez')";
        }
        if (value instanceof ZonedDateTime) {
            ZonedDateTime zdt = (ZonedDateTime) value;
            String text =
                    DateTimeFormatter.ISO_LOCAL_DATE.format(zdt.toLocalDate())
                            + "T"
                            + formatLocalTime(zdt.toLocalTime())
                            + " "
                            + formatZoneOffset(zdt.getOffset());
            return "zoned_datetime(" + formatStringLiteral(text) + ", '%Y-%m-%dT%H:%M:%S %Ez')";
        }
        if (value instanceof Instant) {
            OffsetDateTime utc = ((Instant) value).atOffset(ZoneOffset.UTC);
            String text =
                    DateTimeFormatter.ISO_LOCAL_DATE.format(utc.toLocalDate())
                            + "T"
                            + formatLocalTime(utc.toLocalTime())
                            + " +00:00";
            return "zoned_datetime(" + formatStringLiteral(text) + ", '%Y-%m-%dT%H:%M:%S %Ez')";
        }
        if (value instanceof NDuration) {
            return formatDurationLiteral((NDuration) value);
        }
        if (value instanceof EmbeddingVector) {
            EmbeddingVector vector = (EmbeddingVector) value;
            if (vector.getDim() < 1
                    || vector.getValues() == null
                    || vector.getValues().size() != vector.getDim()) {
                throw new IllegalArgumentException(
                        "EmbeddingVector dimension must be positive and match coordinate count");
            }
            StringJoiner joiner = new StringJoiner(", ", "[", "]");
            for (Float item : vector.getValues()) {
                if (item == null || !Float.isFinite(item)) {
                    throw new IllegalArgumentException(
                            "EmbeddingVector elements must be finite floats");
                }
                joiner.add(String.valueOf(item));
            }
            return "VECTOR<" + vector.getDim() + ", FLOAT>(" + joiner + ")";
        }
        if (value instanceof List<?>) {
            StringJoiner joiner = new StringJoiner(", ", "LIST[", "]");
            for (Object item : (List<?>) value) {
                joiner.add(toGqlLiteral(item, null));
            }
            return joiner.toString();
        }
        if (value instanceof Set<?>) {
            StringJoiner joiner = new StringJoiner(", ", "SET{", "}");
            for (Object item : (Set<?>) value) {
                joiner.add(toGqlLiteral(item, null));
            }
            return joiner.toString();
        }
        if (value instanceof Map<?, ?>) {
            StringJoiner joiner = new StringJoiner(", ", "MAP{", "}");
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                joiner.add(
                        toGqlLiteral(entry.getKey(), null)
                                + ": "
                                + toGqlLiteral(entry.getValue(), null));
            }
            return joiner.toString();
        }
        throw new IllegalArgumentException(
                "Unsupported parameter type: " + value.getClass().getName());
    }

    /**
     * Convert a driver value to the expected Java type with strict exact numeric bounds checking
     * (used by OGM entity hydration).
     */
    public Object fromNebulaValue(
            Object rawValue, Class<?> fieldType, Type genericType, TypeHandler<?> explicitHandler) {
        return convertValue(rawValue, fieldType, genericType, explicitHandler, true);
    }

    /**
     * Convert a driver value to the expected Java type with lenient string coercion (used by mapper
     * result mapping).
     */
    public Object fromNebulaValueLenient(
            Object rawValue, Class<?> fieldType, Type genericType, TypeHandler<?> explicitHandler) {
        return convertValue(rawValue, fieldType, genericType, explicitHandler, false);
    }

    /**
     * Recursively unwrap Nebula SDK {@link ValueWrapper} inside collections, maps, and records.
     */
    public static Object unwrapNebulaValue(Object raw) {
        if (raw == null) {
            return null;
        }
        if (raw instanceof ValueWrapper) {
            return unwrapNebulaValue(((ValueWrapper) raw).getValue());
        }
        if (raw instanceof List<?>) {
            List<?> source = (List<?>) raw;
            List<Object> unwrapped = new ArrayList<>(source.size());
            for (Object item : source) {
                unwrapped.add(unwrapNebulaValue(item));
            }
            return unwrapped;
        }
        if (raw instanceof Set<?>) {
            Set<?> source = (Set<?>) raw;
            Set<Object> unwrapped = new LinkedHashSet<>(source.size());
            for (Object item : source) {
                unwrapped.add(unwrapNebulaValue(item));
            }
            return unwrapped;
        }
        if (raw instanceof Map<?, ?>) {
            Map<?, ?> source = (Map<?, ?>) raw;
            Map<Object, Object> unwrapped = new LinkedHashMap<>(source.size());
            for (Map.Entry<?, ?> entry : source.entrySet()) {
                unwrapped.put(
                        unwrapNebulaValue(entry.getKey()),
                        unwrapNebulaValue(entry.getValue()));
            }
            return unwrapped;
        }
        if (raw instanceof NRecord) {
            NRecord record = (NRecord) raw;
            Map<String, Object> unwrapped = new LinkedHashMap<>();
            for (Map.Entry<String, ValueWrapper> entry : record.getValuesMap().entrySet()) {
                unwrapped.put(entry.getKey(), unwrapNebulaValue(entry.getValue()));
            }
            return unwrapped;
        }
        return raw;
    }

    private static String formatLocalTime(LocalTime time) {
        int micros = time.getNano() / 1_000;
        if (micros == 0) {
            return String.format(
                    Locale.ROOT,
                    "%02d:%02d:%02d",
                    time.getHour(),
                    time.getMinute(),
                    time.getSecond());
        }
        return String.format(
                Locale.ROOT,
                "%02d:%02d:%02d.%06d",
                time.getHour(),
                time.getMinute(),
                time.getSecond(),
                micros);
    }

    private static String formatZoneOffset(ZoneOffset offset) {
        if (offset.getTotalSeconds() % 60 != 0) {
            throw new IllegalArgumentException(
                    "NebulaGraph zoned temporal offset does not support sub-minute offsets: "
                            + offset);
        }
        return OFFSET_COLON.format(offset);
    }

    private static String formatDurationLiteral(NDuration duration) {
        if (duration.isMonthBased()) {
            if (duration.getYear() < 0 || duration.getMonth() < 0) {
                return "duration({years: "
                        + duration.getYear()
                        + ", months: "
                        + duration.getMonth()
                        + "})";
            }
            return "DURATION " + formatStringLiteral(duration.toString());
        }
        if (duration.getDay() < 0
                || duration.getHour() < 0
                || duration.getMinute() < 0
                || duration.getSecond() < 0
                || duration.getMicrosecond() < 0) {
            return "duration({days: "
                    + duration.getDay()
                    + ", hours: "
                    + duration.getHour()
                    + ", minutes: "
                    + duration.getMinute()
                    + ", seconds: "
                    + duration.getSecond()
                    + ", microseconds: "
                    + duration.getMicrosecond()
                    + "})";
        }
        return "DURATION " + formatStringLiteral(duration.toString());
    }

    /** Format a Java string as an escaped NebulaGraph single-quoted literal. */
    public static String formatStringLiteral(String raw) {
        String text =
                raw.replace("\\", "\\\\")
                        .replace("'", "\\'")
                        .replace("\n", "\\n")
                        .replace("\r", "\\r")
                        .replace("\t", "\\t")
                        .replace("\b", "\\b")
                        .replace("\f", "\\f");
        for (int i = 0; i < text.length(); i++) {
            if (Character.isISOControl(text.charAt(i))) {
                throw new IllegalArgumentException("Unsupported control character in parameter");
            }
        }
        return "'" + text + "'";
    }

    public static boolean isBuiltInScalar(Class<?> type) {
        Class<?> boxed = boxed(type);
        return boxed == String.class
                || boxed == Boolean.class
                || isNumber(boxed)
                || boxed.isEnum()
                || boxed == UUID.class
                || boxed == LocalDate.class
                || boxed == LocalTime.class
                || boxed == LocalDateTime.class
                || boxed == OffsetTime.class
                || boxed == ZonedDateTime.class
                || boxed == Instant.class
                || boxed == NDuration.class
                || boxed == EmbeddingVector.class;
    }

    public static boolean isNumber(Class<?> type) {
        Class<?> boxed = boxed(type);
        return boxed == Byte.class
                || boxed == Short.class
                || boxed == Integer.class
                || boxed == Long.class
                || boxed == Float.class
                || boxed == Double.class
                || boxed == BigInteger.class
                || boxed == BigDecimal.class;
    }

    public static Class<?> boxed(Class<?> type) {
        if (type == byte.class) {
            return Byte.class;
        }
        if (type == short.class) {
            return Short.class;
        }
        if (type == int.class) {
            return Integer.class;
        }
        if (type == long.class) {
            return Long.class;
        }
        if (type == float.class) {
            return Float.class;
        }
        if (type == double.class) {
            return Double.class;
        }
        if (type == char.class) {
            return Character.class;
        }
        return type == boolean.class ? Boolean.class : type;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private Object convertValue(
            Object rawValue,
            Class<?> fieldType,
            Type genericType,
            TypeHandler<?> explicitHandler,
            boolean strict) {
        Object value = unwrapNebulaValue(rawValue);
        if (value == null) {
            if (fieldType.isPrimitive()) {
                throw new IllegalArgumentException(
                        "Null value cannot be assigned to primitive " + fieldType.getName());
            }
            return null;
        }
        Class<?> target = boxed(fieldType);
        if (explicitHandler != null) {
            return ((TypeHandler) explicitHandler).fromNebulaValue(value, target);
        }
        TypeHandler<?> custom = getHandler(target);
        if (custom != null) {
            return ((TypeHandler) custom).fromNebulaValue(value, target);
        }
        if (target == Object.class) {
            return value;
        }
        if (List.class.isAssignableFrom(target) && value instanceof Collection<?>) {
            return convertCollection(
                    (Collection<?>) value, genericType, new ArrayList<>(), strict);
        }
        if (Set.class.isAssignableFrom(target) && value instanceof Collection<?>) {
            return convertCollection(
                    (Collection<?>) value, genericType, new LinkedHashSet<>(), strict);
        }
        if (Map.class.isAssignableFrom(target) && value instanceof Map<?, ?>) {
            return convertMap((Map<?, ?>) value, genericType, strict);
        }
        if (target.isInstance(value)) {
            return value;
        }
        if (target.isEnum()) {
            return Enum.valueOf((Class<? extends Enum>) target, String.valueOf(value));
        }
        if (target == UUID.class && value instanceof String) {
            return UUID.fromString((String) value);
        }
        if (target == LocalDate.class && value instanceof String) {
            return LocalDate.parse((String) value);
        }
        if (target == LocalTime.class && value instanceof String) {
            return LocalTime.parse((String) value);
        }
        if (target == LocalDateTime.class && value instanceof String) {
            return LocalDateTime.parse((String) value);
        }
        if (target == OffsetTime.class && value instanceof String) {
            return OffsetTime.parse((String) value);
        }
        if (target == ZonedDateTime.class) {
            if (value instanceof Instant) {
                return ((Instant) value).atZone(ZoneOffset.UTC);
            }
            if (value instanceof String) {
                return ZonedDateTime.parse((String) value);
            }
        }
        if (target == Instant.class) {
            if (value instanceof ZonedDateTime) {
                return ((ZonedDateTime) value).toInstant();
            }
            if (value instanceof String) {
                return Instant.parse((String) value);
            }
        }
        if (target == EmbeddingVector.class && value instanceof List<?>) {
            List<?> rawList = (List<?>) value;
            List<Float> floats = new ArrayList<>(rawList.size());
            for (Object item : rawList) {
                floats.add((Float) convertNumber(item, Float.class));
            }
            return new EmbeddingVector(floats.size(), floats);
        }
        if (isNumber(target)) {
            if (value instanceof Number) {
                return convertNumber(value, target);
            }
            if (!strict && value instanceof String) {
                return convertNumber(new BigDecimal((String) value), target);
            }
        }
        if (!strict) {
            if (target == String.class) {
                return String.valueOf(value);
            }
            if (target == Boolean.class) {
                return Boolean.valueOf(String.valueOf(value));
            }
        }
        throw new IllegalArgumentException(
                "Expected " + target.getSimpleName() + " but got " + value.getClass().getName());
    }

    private Collection<Object> convertCollection(
            Collection<?> source, Type genericType, Collection<Object> target, boolean strict) {
        Class<?> elementType = Object.class;
        if (genericType instanceof ParameterizedType) {
            Type arg = ((ParameterizedType) genericType).getActualTypeArguments()[0];
            if (arg instanceof Class<?>) {
                elementType = (Class<?>) arg;
            }
        }
        for (Object item : source) {
            target.add(convertValue(item, elementType, elementType, null, strict));
        }
        return target;
    }

    private Map<Object, Object> convertMap(
            Map<?, ?> source, Type genericType, boolean strict) {
        Class<?> keyType = Object.class;
        Class<?> valueType = Object.class;
        if (genericType instanceof ParameterizedType) {
            Type[] args = ((ParameterizedType) genericType).getActualTypeArguments();
            if (args.length == 2) {
                if (args[0] instanceof Class<?>) {
                    keyType = (Class<?>) args[0];
                }
                if (args[1] instanceof Class<?>) {
                    valueType = (Class<?>) args[1];
                }
            }
        }
        Map<Object, Object> result = new LinkedHashMap<>(source.size());
        for (Map.Entry<?, ?> entry : source.entrySet()) {
            Object key = convertValue(entry.getKey(), keyType, keyType, null, strict);
            Object val = convertValue(entry.getValue(), valueType, valueType, null, strict);
            result.put(key, val);
        }
        return result;
    }

    private static Object convertNumber(Object value, Class<?> target) {
        BigDecimal number =
                value instanceof BigDecimal ? (BigDecimal) value : new BigDecimal(value.toString());
        if (target == Byte.class) {
            return number.byteValueExact();
        }
        if (target == Short.class) {
            return number.shortValueExact();
        }
        if (target == Integer.class) {
            return number.intValueExact();
        }
        if (target == Long.class) {
            return number.longValueExact();
        }
        if (target == BigInteger.class) {
            return number.toBigIntegerExact();
        }
        if (target == Float.class && Float.isFinite(number.floatValue())) {
            return number.floatValue();
        }
        if (target == Double.class && Double.isFinite(number.doubleValue())) {
            return number.doubleValue();
        }
        if (target == BigDecimal.class) {
            return number;
        }
        throw new IllegalArgumentException("Number outside range of " + target.getSimpleName());
    }
}
