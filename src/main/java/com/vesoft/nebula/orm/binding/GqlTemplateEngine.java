package com.vesoft.nebula.orm.binding;

import com.vesoft.nebula.orm.type.TypeHandlerRegistry;
import java.io.StringReader;
import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;
import org.xml.sax.helpers.DefaultHandler;

/**
 * Renders GQL templates and MyBatis-style dynamic {@code <script>} templates ({@code <if>},
 * {@code <choose>}/{@code <when>}/{@code <otherwise>}, {@code <where>}, {@code <set>}, {@code
 * <trim>}, {@code <foreach>}, {@code <bind>}) using escaped NebulaGraph literals.
 */
public final class GqlTemplateEngine {
    private static final Pattern PLACEHOLDER =
            Pattern.compile("#\\{([a-zA-Z0-9_]+(?:\\.[a-zA-Z0-9_]+)*)}");
    private static final Pattern NAME = Pattern.compile("[a-zA-Z_][a-zA-Z0-9_]*");
    private static final String[] WHERE_PREFIX_OVERRIDES = {
        "AND ", "OR ", "AND\n", "OR\n", "AND\r", "OR\r", "AND\t", "OR\t"
    };

    private GqlTemplateEngine() {
    }

    public static String render(String template, Map<String, Object> values) {
        return render(template, values, TypeHandlerRegistry.getDefault());
    }

    public static String render(
            String template, Map<String, Object> values, TypeHandlerRegistry typeHandlers) {
        TypeHandlerRegistry registry =
                typeHandlers == null ? TypeHandlerRegistry.getDefault() : typeHandlers;
        if (template.contains("${")) {
            throw new IllegalArgumentException("Text substitution is not supported");
        }
        if (template.trim().startsWith("<script")) {
            Map<String, Object> bindings = new LinkedHashMap<String, Object>();
            String expanded = expandScript(template, values, bindings);
            return renderLiterals(expanded, bindings, registry);
        }
        return renderLiterals(template, values, registry);
    }

    private static String renderLiterals(
            String template, Map<String, Object> values, TypeHandlerRegistry typeHandlers) {
        if (template.contains("${")) {
            throw new IllegalArgumentException("Text substitution is not supported");
        }
        Matcher matcher = PLACEHOLDER.matcher(template);
        StringBuffer buffer = new StringBuffer();
        int scanned = 0;
        char quote = 0;
        boolean escaped = false;
        while (matcher.find()) {
            if (template.substring(scanned, matcher.start()).contains("#{")) {
                throw new IllegalArgumentException("Invalid placeholder");
            }
            for (int i = scanned; i < matcher.start(); i++) {
                char c = template.charAt(i);
                if (escaped) {
                    escaped = false;
                } else if (quote != 0 && c == '\\') {
                    escaped = true;
                } else if (quote != 0 && c == quote) {
                    quote = 0;
                } else if (quote == 0 && (c == '\'' || c == '"' || c == '`')) {
                    quote = c;
                }
            }
            if (quote != 0) {
                throw new IllegalArgumentException(
                        "Placeholders cannot appear inside quoted literals or identifiers");
            }
            String key = matcher.group(1);
            matcher.appendReplacement(
                    buffer,
                    Matcher.quoteReplacement(
                            typeHandlers.toGqlLiteral(resolve(key, values), null)));
            scanned = matcher.end();
        }
        if (template.substring(scanned).contains("#{")) {
            throw new IllegalArgumentException("Invalid or unresolved placeholder");
        }
        matcher.appendTail(buffer);
        return buffer.toString();
    }

    private static String expandScript(
            String template, Map<String, Object> values, Map<String, Object> bindings) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            DocumentBuilder builder = factory.newDocumentBuilder();
            builder.setErrorHandler(
                    new DefaultHandler() {
                        @Override
                        public void error(SAXParseException e) throws SAXException {
                            throw e;
                        }

                        @Override
                        public void fatalError(SAXParseException e) throws SAXException {
                            throw e;
                        }
                    });
            Element root =
                    builder.parse(new InputSource(new StringReader(template))).getDocumentElement();
            if (!"script".equals(root.getTagName()) || root.hasAttributes()) {
                throw new IllegalArgumentException("Expected a script element without attributes");
            }
            return expandChildren(root, new LinkedHashMap<String, Object>(values), bindings);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid script template", e);
        }
    }

    private static String expandChildren(
            Node parent, Map<String, Object> scope, Map<String, Object> bindings) {
        StringBuilder result = new StringBuilder();
        Map<String, Object> localScope = scope;
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node.getNodeType() == Node.TEXT_NODE
                    || node.getNodeType() == Node.CDATA_SECTION_NODE) {
                Matcher matcher = PLACEHOLDER.matcher(node.getNodeValue());
                StringBuffer text = new StringBuffer();
                while (matcher.find()) {
                    String name = "_binding" + bindings.size();
                    bindings.put(name, resolve(matcher.group(1), localScope));
                    matcher.appendReplacement(text, Matcher.quoteReplacement("#{" + name + "}"));
                }
                matcher.appendTail(text);
                result.append(text);
            } else if (node.getNodeType() == Node.ELEMENT_NODE) {
                Element element = (Element) node;
                String tag = element.getTagName();
                switch (tag) {
                    case "foreach":
                        result.append(expandForeach(element, localScope, bindings));
                        break;
                    case "if":
                        result.append(expandIf(element, localScope, bindings));
                        break;
                    case "choose":
                        result.append(expandChoose(element, localScope, bindings));
                        break;
                    case "where":
                        result.append(expandWhere(element, localScope, bindings));
                        break;
                    case "set":
                        result.append(expandSet(element, localScope, bindings));
                        break;
                    case "trim":
                        result.append(expandTrim(element, localScope, bindings));
                        break;
                    case "bind":
                        if (localScope == scope) {
                            localScope = new LinkedHashMap<String, Object>(scope);
                        }
                        applyBind(element, localScope);
                        break;
                    default:
                        throw new IllegalArgumentException("Unsupported script element: " + tag);
                }
            } else if (node.getNodeType() != Node.COMMENT_NODE) {
                throw new IllegalArgumentException(
                        "Unsupported script element: " + node.getNodeName());
            }
        }
        return result.toString();
    }

    private static String expandIf(
            Element element, Map<String, Object> scope, Map<String, Object> bindings) {
        validateAttributes(element, true, "test");
        String test = element.getAttribute("test");
        if (test.trim().isEmpty()) {
            throw new IllegalArgumentException("<if> requires a non-empty test attribute");
        }
        if (DynamicExpressionEvaluator.evaluateBoolean(test, scope)) {
            return expandChildren(element, scope, bindings);
        }
        return "";
    }

    private static String expandChoose(
            Element element, Map<String, Object> scope, Map<String, Object> bindings) {
        if (element.hasAttributes()) {
            throw new IllegalArgumentException("<choose> does not support attributes");
        }
        int whenCount = 0;
        Element otherwiseElement = null;
        Element matched = null;
        for (Node child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child.getNodeType() == Node.COMMENT_NODE
                    || (child.getNodeType() == Node.TEXT_NODE
                            && child.getNodeValue().trim().isEmpty())) {
                continue;
            }
            if (child.getNodeType() != Node.ELEMENT_NODE) {
                throw new IllegalArgumentException(
                        "Unexpected content inside <choose>: " + child.getNodeName());
            }
            Element childElement = (Element) child;
            String tag = childElement.getTagName();
            if ("when".equals(tag)) {
                if (otherwiseElement != null) {
                    throw new IllegalArgumentException(
                            "<when> cannot appear after <otherwise> inside <choose>");
                }
                validateAttributes(childElement, true, "test");
                whenCount++;
                if (matched == null
                        && DynamicExpressionEvaluator.evaluateBoolean(
                                childElement.getAttribute("test"), scope)) {
                    matched = childElement;
                }
            } else if ("otherwise".equals(tag)) {
                if (otherwiseElement != null) {
                    throw new IllegalArgumentException(
                            "<choose> allows at most one <otherwise>");
                }
                if (childElement.hasAttributes()) {
                    throw new IllegalArgumentException("<otherwise> does not support attributes");
                }
                otherwiseElement = childElement;
            } else {
                throw new IllegalArgumentException(
                        "Unsupported element inside <choose>: " + tag);
            }
        }
        if (whenCount == 0) {
            throw new IllegalArgumentException("<choose> requires at least one <when>");
        }
        if (matched != null) {
            return expandChildren(matched, scope, bindings);
        }
        if (otherwiseElement != null) {
            return expandChildren(otherwiseElement, scope, bindings);
        }
        return "";
    }

    private static String expandWhere(
            Element element, Map<String, Object> scope, Map<String, Object> bindings) {
        if (element.hasAttributes()) {
            throw new IllegalArgumentException("<where> does not support attributes");
        }
        String body = expandChildren(element, scope, bindings);
        return applyTrim(body, "WHERE ", "", WHERE_PREFIX_OVERRIDES, new String[0]);
    }

    private static String expandSet(
            Element element, Map<String, Object> scope, Map<String, Object> bindings) {
        if (element.hasAttributes()) {
            throw new IllegalArgumentException("<set> does not support attributes");
        }
        String body = expandChildren(element, scope, bindings);
        return applyTrim(body, "SET ", "", new String[0], new String[] {","});
    }

    private static String expandTrim(
            Element element, Map<String, Object> scope, Map<String, Object> bindings) {
        validateAttributes(
                element, false, "prefix", "suffix", "prefixOverrides", "suffixOverrides");
        String prefix = element.getAttribute("prefix");
        String suffix = element.getAttribute("suffix");
        String[] prefixOverrides = splitOverrides(element.getAttribute("prefixOverrides"));
        String[] suffixOverrides = splitOverrides(element.getAttribute("suffixOverrides"));
        String body = expandChildren(element, scope, bindings);
        return applyTrim(body, prefix, suffix, prefixOverrides, suffixOverrides);
    }

    private static void applyBind(Element element, Map<String, Object> scope) {
        validateAttributes(element, true, "name", "value");
        String name = element.getAttribute("name");
        String expr = element.getAttribute("value");
        if (!NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Invalid <bind> variable name: " + name);
        }
        if (element.hasChildNodes()) {
            throw new IllegalArgumentException("<bind> must be an empty element");
        }
        scope.put(name, DynamicExpressionEvaluator.evaluate(expr, scope));
    }

    private static String applyTrim(
            String rawBody,
            String prefix,
            String suffix,
            String[] prefixOverrides,
            String[] suffixOverrides) {
        String trimmed = rawBody.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        String upper = trimmed.toUpperCase(Locale.ROOT);
        for (String override : prefixOverrides) {
            if (!override.isEmpty() && upper.startsWith(override.toUpperCase(Locale.ROOT))) {
                trimmed = trimmed.substring(override.length()).trim();
                upper = trimmed.toUpperCase(Locale.ROOT);
                break;
            }
        }
        for (String override : suffixOverrides) {
            if (!override.isEmpty() && upper.endsWith(override.toUpperCase(Locale.ROOT))) {
                trimmed = trimmed.substring(0, trimmed.length() - override.length()).trim();
                break;
            }
        }
        if (trimmed.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        if (prefix != null && !prefix.isEmpty()) {
            out.append(prefix);
        }
        out.append(trimmed);
        if (suffix != null && !suffix.isEmpty()) {
            out.append(suffix);
        }
        return out.toString();
    }

    private static String[] splitOverrides(String raw) {
        if (raw == null || raw.isEmpty()) {
            return new String[0];
        }
        return raw.split("\\|");
    }

    private static void validateAttributes(
            Element element, boolean requireAll, String... allowed) {
        NamedNodeMap attributes = element.getAttributes();
        for (int i = 0; i < attributes.getLength(); i++) {
            String attr = attributes.item(i).getNodeName();
            String value = attributes.item(i).getNodeValue();
            boolean valid = false;
            for (String candidate : allowed) {
                if (candidate.equals(attr)) {
                    valid = true;
                    break;
                }
            }
            if (!valid) {
                throw new IllegalArgumentException(
                        "Unsupported attribute '" + attr + "' on <" + element.getTagName() + ">");
            }
            if (value.contains("#{") || value.contains("${")) {
                throw new IllegalArgumentException(
                        "Placeholders are not supported in <"
                                + element.getTagName()
                                + "> attributes");
            }
        }
        if (requireAll) {
            for (String required : allowed) {
                if (!element.hasAttribute(required)) {
                    throw new IllegalArgumentException(
                            "Missing required attribute '"
                                    + required
                                    + "' on <"
                                    + element.getTagName()
                                    + ">");
                }
            }
        }
    }

    private static String expandForeach(
            Element element, Map<String, Object> scope, Map<String, Object> bindings) {
        for (int i = 0; i < element.getAttributes().getLength(); i++) {
            String attr = element.getAttributes().item(i).getNodeName();
            String value = element.getAttributes().item(i).getNodeValue();
            if (!attr.equals("collection") && !attr.equals("item") && !attr.equals("index")
                    && !attr.equals("open") && !attr.equals("close")
                    && !attr.equals("separator")) {
                throw new IllegalArgumentException("Unsupported foreach attribute: " + attr);
            }
            if (value.contains("#{") || value.contains("${")) {
                throw new IllegalArgumentException(
                        "Placeholders are not supported in foreach attributes");
            }
        }
        String collection = element.getAttribute("collection");
        String item = element.hasAttribute("item") ? element.getAttribute("item") : "item";
        String index = element.hasAttribute("index") ? element.getAttribute("index") : "index";
        if (!NAME.matcher(item).matches() || !NAME.matcher(index).matches() || item.equals(index)
                || !collection.matches("[a-zA-Z0-9_]+(?:\\.[a-zA-Z0-9_]+)*")) {
            throw new IllegalArgumentException("Invalid foreach collection, item or index");
        }
        Object source = resolve(collection, scope);
        List<Object> keys = new ArrayList<Object>();
        List<Object> items = new ArrayList<Object>();
        if (source instanceof Map<?, ?>) {
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) source).entrySet()) {
                keys.add(entry.getKey());
                items.add(entry.getValue());
            }
        } else if (source instanceof Iterable<?>) {
            for (Object value : (Iterable<?>) source) {
                keys.add(items.size());
                items.add(value);
            }
        } else if (source != null && source.getClass().isArray()) {
            for (int i = 0; i < Array.getLength(source); i++) {
                keys.add(i);
                items.add(Array.get(source, i));
            }
        } else {
            throw new IllegalArgumentException(
                    "Foreach collection must be an iterable, array or map: " + collection);
        }
        if (items.isEmpty()) {
            throw new IllegalArgumentException("Foreach collection is empty: " + collection);
        }
        StringBuilder result = new StringBuilder(element.getAttribute("open"));
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) {
                result.append(element.getAttribute("separator"));
            }
            Map<String, Object> child = new LinkedHashMap<String, Object>(scope);
            child.put(item, items.get(i));
            child.put(index, keys.get(i));
            result.append(expandChildren(element, child, bindings));
        }
        return result.append(element.getAttribute("close")).toString();
    }

    private static Object resolve(String path, Map<String, Object> scope) {
        String[] parts = path.split("\\.");
        if (!scope.containsKey(parts[0])) {
            throw new IllegalArgumentException("Missing parameter: " + path);
        }
        Object value = scope.get(parts[0]);
        for (int i = 1; i < parts.length; i++) {
            value = DynamicExpressionEvaluator.readProperty(value, parts[i], true);
        }
        return value;
    }
}
