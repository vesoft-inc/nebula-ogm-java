package com.vesoft.nebula.orm.binding;

import java.beans.IntrospectionException;
import java.beans.Introspector;
import java.beans.PropertyDescriptor;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Safe, dependency-free expression evaluator for MyBatis-style dynamic GQL tags ({@code <if>},
 * {@code <when>}, {@code <bind>}).
 *
 * <p>Supports property paths, null/boolean/number/string literals, comparisons ({@code ==},
 * {@code !=}, {@code <}, {@code <=}, {@code >}, {@code >=}), logical operators ({@code and}/{@code
 * &&}, {@code or}/{@code ||}, {@code not}/{@code !}), parentheses, string concatenation ({@code
 * +}), and built-in {@code .empty}/{@code .size}/{@code .length} properties without exposing
 * arbitrary Java method execution.
 */
final class DynamicExpressionEvaluator {
    private DynamicExpressionEvaluator() {
    }

    static boolean evaluateBoolean(String expression, Map<String, Object> scope) {
        return toBoolean(evaluate(expression, scope));
    }

    static Object evaluate(String expression, Map<String, Object> scope) {
        if (expression == null || expression.trim().isEmpty()) {
            throw new IllegalArgumentException("Expression cannot be blank");
        }
        List<Token> tokens = tokenize(expression);
        Parser parser = new Parser(tokens, scope);
        Object value = parser.parseOr();
        if (!parser.isAtEnd()) {
            throw new IllegalArgumentException(
                    "Unexpected token in expression: " + parser.peek().text);
        }
        return value;
    }

    static boolean toBoolean(Object value) {
        if (value == null) {
            return false;
        }
        if (value instanceof Boolean) {
            return (Boolean) value;
        }
        if (value instanceof Number) {
            return ((Number) value).doubleValue() != 0.0;
        }
        if (value instanceof String) {
            return !((String) value).isEmpty();
        }
        if (value instanceof Collection<?>) {
            return !((Collection<?>) value).isEmpty();
        }
        if (value instanceof Map<?, ?>) {
            return !((Map<?, ?>) value).isEmpty();
        }
        if (value.getClass().isArray()) {
            return Array.getLength(value) > 0;
        }
        return true;
    }

    static Object readProperty(Object target, String property, boolean strict) {
        if (target == null) {
            if (strict) {
                throw new IllegalArgumentException("Missing property: " + property);
            }
            return null;
        }
        if ("class".equals(property)) {
            throw new IllegalArgumentException("Access to class property is forbidden");
        }
        if (target instanceof Map<?, ?>) {
            Map<?, ?> map = (Map<?, ?>) target;
            if (!map.containsKey(property)) {
                if (strict) {
                    throw new IllegalArgumentException("Missing property: " + property);
                }
                return null;
            }
            return map.get(property);
        }
        if (!strict) {
            Object virtual = readVirtualProperty(target, property);
            if (virtual != NOT_VIRTUAL) {
                return virtual;
            }
        }
        try {
            for (PropertyDescriptor descriptor :
                    Introspector.getBeanInfo(target.getClass()).getPropertyDescriptors()) {
                if (descriptor.getName().equals(property) && descriptor.getReadMethod() != null) {
                    return descriptor.getReadMethod().invoke(target);
                }
            }
        } catch (IntrospectionException | IllegalAccessException | InvocationTargetException e) {
            throw new IllegalArgumentException("Cannot read property: " + property, e);
        }
        Field field = findInstanceField(target.getClass(), property);
        if (field != null) {
            try {
                field.setAccessible(true);
                return field.get(target);
            } catch (IllegalAccessException e) {
                throw new IllegalArgumentException("Cannot read field: " + property, e);
            }
        }
        if (strict) {
            throw new IllegalArgumentException("Missing property: " + property);
        }
        return null;
    }

    private static final Object NOT_VIRTUAL = new Object();

    private static Object readVirtualProperty(Object target, String property) {
        if ("empty".equals(property) || "isEmpty".equals(property)) {
            if (target instanceof String) {
                return ((String) target).isEmpty();
            }
            if (target instanceof Collection<?>) {
                return ((Collection<?>) target).isEmpty();
            }
            if (target instanceof Map<?, ?>) {
                return ((Map<?, ?>) target).isEmpty();
            }
            if (target.getClass().isArray()) {
                return Array.getLength(target) == 0;
            }
        }
        if ("size".equals(property) || "length".equals(property)) {
            if (target instanceof String) {
                return ((String) target).length();
            }
            if (target instanceof Collection<?>) {
                return ((Collection<?>) target).size();
            }
            if (target instanceof Map<?, ?>) {
                return ((Map<?, ?>) target).size();
            }
            if (target.getClass().isArray()) {
                return Array.getLength(target);
            }
        }
        return NOT_VIRTUAL;
    }

    private static Field findInstanceField(Class<?> type, String name) {
        for (Class<?> current = type;
                current != null && current != Object.class;
                current = current.getSuperclass()) {
            try {
                Field field = current.getDeclaredField(name);
                if (!Modifier.isStatic(field.getModifiers()) && !field.isSynthetic()) {
                    return field;
                }
            } catch (NoSuchFieldException ignored) {
                // continue walking hierarchy
            }
        }
        return null;
    }

    private enum TokenType {
        IDENT,
        NUMBER,
        STRING,
        TRUE,
        FALSE,
        NULL,
        AND,
        OR,
        NOT,
        EQ,
        NE,
        LT,
        LTE,
        GT,
        GTE,
        PLUS,
        LPAREN,
        RPAREN,
        DOT,
        EOF
    }

    private static final class Token {
        final TokenType type;
        final String text;

        Token(TokenType type, String text) {
            this.type = type;
            this.text = text;
        }
    }

    private static List<Token> tokenize(String expr) {
        List<Token> tokens = new ArrayList<>();
        int index = 0;
        int len = expr.length();
        while (index < len) {
            char ch = expr.charAt(index);
            if (Character.isWhitespace(ch)) {
                index++;
                continue;
            }
            if (ch == '(') {
                tokens.add(new Token(TokenType.LPAREN, "("));
                index++;
            } else if (ch == ')') {
                tokens.add(new Token(TokenType.RPAREN, ")"));
                index++;
            } else if (ch == '.') {
                tokens.add(new Token(TokenType.DOT, "."));
                index++;
            } else if (ch == '+') {
                tokens.add(new Token(TokenType.PLUS, "+"));
                index++;
            } else if (ch == '=' && index + 1 < len && expr.charAt(index + 1) == '=') {
                tokens.add(new Token(TokenType.EQ, "=="));
                index += 2;
            } else if (ch == '!') {
                if (index + 1 < len && expr.charAt(index + 1) == '=') {
                    tokens.add(new Token(TokenType.NE, "!="));
                    index += 2;
                } else {
                    tokens.add(new Token(TokenType.NOT, "!"));
                    index++;
                }
            } else if (ch == '<') {
                if (index + 1 < len && expr.charAt(index + 1) == '=') {
                    tokens.add(new Token(TokenType.LTE, "<="));
                    index += 2;
                } else {
                    tokens.add(new Token(TokenType.LT, "<"));
                    index++;
                }
            } else if (ch == '>') {
                if (index + 1 < len && expr.charAt(index + 1) == '=') {
                    tokens.add(new Token(TokenType.GTE, ">="));
                    index += 2;
                } else {
                    tokens.add(new Token(TokenType.GT, ">"));
                    index++;
                }
            } else if (ch == '&' && index + 1 < len && expr.charAt(index + 1) == '&') {
                tokens.add(new Token(TokenType.AND, "&&"));
                index += 2;
            } else if (ch == '|' && index + 1 < len && expr.charAt(index + 1) == '|') {
                tokens.add(new Token(TokenType.OR, "||"));
                index += 2;
            } else if (ch == '\'' || ch == '"') {
                char quote = ch;
                index++;
                StringBuilder text = new StringBuilder();
                boolean closed = false;
                while (index < len) {
                    char next = expr.charAt(index++);
                    if (next == '\\' && index < len) {
                        char esc = expr.charAt(index++);
                        switch (esc) {
                            case 'n':
                                text.append('\n');
                                break;
                            case 'r':
                                text.append('\r');
                                break;
                            case 't':
                                text.append('\t');
                                break;
                            case '\\':
                            case '\'':
                            case '"':
                                text.append(esc);
                                break;
                            default:
                                text.append(esc);
                                break;
                        }
                    } else if (next == quote) {
                        closed = true;
                        break;
                    } else {
                        text.append(next);
                    }
                }
                if (!closed) {
                    throw new IllegalArgumentException("Unterminated string literal in expression");
                }
                tokens.add(new Token(TokenType.STRING, text.toString()));
            } else if (Character.isDigit(ch)
                    || (ch == '-' && index + 1 < len && Character.isDigit(expr.charAt(index + 1))
                            && canStartNegativeNumber(tokens))) {
                final int start = index;
                if (ch == '-') {
                    index++;
                }
                while (index < len && Character.isDigit(expr.charAt(index))) {
                    index++;
                }
                if (index < len && expr.charAt(index) == '.'
                        && index + 1 < len && Character.isDigit(expr.charAt(index + 1))) {
                    index++;
                    while (index < len && Character.isDigit(expr.charAt(index))) {
                        index++;
                    }
                }
                tokens.add(new Token(TokenType.NUMBER, expr.substring(start, index)));
            } else if (Character.isLetter(ch) || ch == '_') {
                int start = index;
                while (index < len
                        && (Character.isLetterOrDigit(expr.charAt(index))
                                || expr.charAt(index) == '_')) {
                    index++;
                }
                String word = expr.substring(start, index);
                tokens.add(keywordOrIdent(word));
            } else {
                throw new IllegalArgumentException(
                        "Unsupported character '" + ch + "' in expression: " + expr);
            }
        }
        tokens.add(new Token(TokenType.EOF, ""));
        return tokens;
    }

    private static boolean canStartNegativeNumber(List<Token> tokens) {
        if (tokens.isEmpty()) {
            return true;
        }
        TokenType prev = tokens.get(tokens.size() - 1).type;
        return prev != TokenType.IDENT
                && prev != TokenType.NUMBER
                && prev != TokenType.STRING
                && prev != TokenType.RPAREN;
    }

    private static Token keywordOrIdent(String word) {
        if ("true".equals(word)) {
            return new Token(TokenType.TRUE, word);
        }
        if ("false".equals(word)) {
            return new Token(TokenType.FALSE, word);
        }
        if ("null".equals(word)) {
            return new Token(TokenType.NULL, word);
        }
        if ("and".equals(word)) {
            return new Token(TokenType.AND, word);
        }
        if ("or".equals(word)) {
            return new Token(TokenType.OR, word);
        }
        if ("not".equals(word)) {
            return new Token(TokenType.NOT, word);
        }
        return new Token(TokenType.IDENT, word);
    }

    private static final class Parser {
        private final List<Token> tokens;
        private final Map<String, Object> scope;
        private int position;

        Parser(List<Token> tokens, Map<String, Object> scope) {
            this.tokens = tokens;
            this.scope = scope;
        }

        boolean isAtEnd() {
            return peek().type == TokenType.EOF;
        }

        Token peek() {
            return tokens.get(position);
        }

        Token advance() {
            return tokens.get(position++);
        }

        boolean match(TokenType type) {
            if (peek().type == type) {
                advance();
                return true;
            }
            return false;
        }

        Object parseOr() {
            Object left = parseAnd();
            while (match(TokenType.OR)) {
                Object right = parseAnd();
                left = toBoolean(left) || toBoolean(right);
            }
            return left;
        }

        Object parseAnd() {
            Object left = parseNot();
            while (match(TokenType.AND)) {
                Object right = parseNot();
                left = toBoolean(left) && toBoolean(right);
            }
            return left;
        }

        Object parseNot() {
            if (match(TokenType.NOT)) {
                return !toBoolean(parseNot());
            }
            return parseComparison();
        }

        Object parseComparison() {
            Object left = parseAdditive();
            TokenType op = peek().type;
            if (op == TokenType.EQ
                    || op == TokenType.NE
                    || op == TokenType.LT
                    || op == TokenType.LTE
                    || op == TokenType.GT
                    || op == TokenType.GTE) {
                advance();
                Object right = parseAdditive();
                switch (op) {
                    case EQ:
                        return areEqual(left, right);
                    case NE:
                        return !areEqual(left, right);
                    case LT:
                        return compare(left, right) < 0;
                    case LTE:
                        return compare(left, right) <= 0;
                    case GT:
                        return compare(left, right) > 0;
                    case GTE:
                        return compare(left, right) >= 0;
                    default:
                        throw new IllegalStateException("Unexpected operator: " + op);
                }
            }
            return left;
        }

        Object parseAdditive() {
            Object left = parsePrimary();
            while (match(TokenType.PLUS)) {
                Object right = parsePrimary();
                if (left instanceof String || right instanceof String) {
                    left = String.valueOf(left) + String.valueOf(right);
                } else if (left instanceof Number && right instanceof Number) {
                    left = toBigDecimal((Number) left).add(toBigDecimal((Number) right));
                } else {
                    throw new IllegalArgumentException(
                            "Operator '+' requires strings or numbers");
                }
            }
            return left;
        }

        Object parsePrimary() {
            Token token = peek();
            switch (token.type) {
                case LPAREN:
                    advance();
                    Object inner = parseOr();
                    if (!match(TokenType.RPAREN)) {
                        throw new IllegalArgumentException("Expected ')' in expression");
                    }
                    return inner;
                case TRUE:
                    advance();
                    return Boolean.TRUE;
                case FALSE:
                    advance();
                    return Boolean.FALSE;
                case NULL:
                    advance();
                    return null;
                case STRING:
                    advance();
                    return token.text;
                case NUMBER:
                    advance();
                    return token.text.contains(".")
                            ? new BigDecimal(token.text)
                            : Long.valueOf(token.text);
                case IDENT:
                    return parsePath();
                default:
                    throw new IllegalArgumentException(
                            "Unexpected token in expression: " + token.text);
            }
        }

        private Object parsePath() {
            String root = advance().text;
            Object current = scope.get(root);
            while (match(TokenType.DOT)) {
                Token segment = peek();
                if (segment.type != TokenType.IDENT) {
                    throw new IllegalArgumentException(
                            "Expected property name after '.' in expression");
                }
                advance();
                current = readProperty(current, segment.text, false);
            }
            return current;
        }

        private static boolean areEqual(Object left, Object right) {
            if (left == right) {
                return true;
            }
            if (left == null || right == null) {
                return false;
            }
            if (left instanceof Number && right instanceof Number) {
                return toBigDecimal((Number) left).compareTo(toBigDecimal((Number) right)) == 0;
            }
            if (left instanceof Enum<?> && right instanceof String) {
                return ((Enum<?>) left).name().equals(right);
            }
            if (left instanceof String && right instanceof Enum<?>) {
                return left.equals(((Enum<?>) right).name());
            }
            return Objects.equals(left, right);
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private static int compare(Object left, Object right) {
            if (left == null || right == null) {
                throw new IllegalArgumentException("Cannot compare null with relational operator");
            }
            if (left instanceof Number && right instanceof Number) {
                return toBigDecimal((Number) left).compareTo(toBigDecimal((Number) right));
            }
            if (left instanceof Comparable<?> && left.getClass().isInstance(right)) {
                return ((Comparable) left).compareTo(right);
            }
            throw new IllegalArgumentException(
                    "Cannot compare " + left.getClass().getName()
                            + " with " + right.getClass().getName());
        }

        private static BigDecimal toBigDecimal(Number value) {
            return value instanceof BigDecimal
                    ? (BigDecimal) value
                    : new BigDecimal(value.toString());
        }
    }
}
