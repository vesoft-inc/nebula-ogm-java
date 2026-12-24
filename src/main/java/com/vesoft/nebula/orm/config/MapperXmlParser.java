package com.vesoft.nebula.orm.config;

import com.vesoft.nebula.orm.mapping.MappedStatement;
import com.vesoft.nebula.orm.mapping.ResultMap;
import com.vesoft.nebula.orm.mapping.SqlCommandType;
import com.vesoft.nebula.orm.type.TypeHandler;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;
import org.xml.sax.helpers.DefaultHandler;

/**
 * Reads MyBatis-style XML mapper files without resolving external DTDs or entities.
 *
 * <p>Supports {@code <sql>}/{@code <include>}, {@code <resultMap>}, and dynamic tags ({@code
 * <foreach>}, {@code <if>}, {@code <choose>}/{@code <when>}/{@code <otherwise>}, {@code <where>},
 * {@code <set>}, {@code <trim>}, {@code <bind>}).
 */
final class MapperXmlParser {
    private static final Map<String, Set<String>> DYNAMIC_TAG_ATTRIBUTES = buildAllowedAttributes();

    private MapperXmlParser() {
    }

    private static Map<String, Set<String>> buildAllowedAttributes() {
        Map<String, Set<String>> map = new LinkedHashMap<>();
        map.put(
                "foreach",
                new HashSet<>(
                        Arrays.asList(
                                "collection", "item", "index", "open", "close", "separator")));
        map.put("if", new HashSet<>(Collections.singletonList("test")));
        map.put("choose", Collections.emptySet());
        map.put("when", new HashSet<>(Collections.singletonList("test")));
        map.put("otherwise", Collections.emptySet());
        map.put("where", Collections.emptySet());
        map.put("set", Collections.emptySet());
        map.put(
                "trim",
                new HashSet<>(
                        Arrays.asList(
                                "prefix", "suffix", "prefixOverrides", "suffixOverrides")));
        map.put("bind", new HashSet<>(Arrays.asList("name", "value")));
        return Collections.unmodifiableMap(map);
    }

    static void parse(
            URL url,
            String expectedNamespace,
            Map<String, Class<?>> registered,
            NebulaOrmConfiguration configuration) {
        try (InputStream input = url.openStream()) {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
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
            Element root = builder.parse(input).getDocumentElement();
            if (!"mapper".equals(root.getTagName())
                    || root.getAttributes().getLength() != 1
                    || !root.hasAttribute("namespace")) {
                throw new IllegalArgumentException("Expected <mapper namespace=\"...\"> root");
            }
            String namespace = root.getAttribute("namespace");
            if (expectedNamespace != null && !expectedNamespace.equals(namespace)) {
                throw new IllegalArgumentException(
                        "Mapper namespace does not match resource: " + namespace);
            }
            Class<?> mapper = registered.get(namespace);
            if (mapper == null) {
                throw new IllegalArgumentException(
                        "Mapper namespace is not registered: " + namespace);
            }

            List<Element> elements = collectChildElements(root);
            Map<String, Element> sqlFragments = new LinkedHashMap<>();
            Map<String, ResultMap> localResultMaps = new LinkedHashMap<>();

            for (Element element : elements) {
                String tag = element.getTagName();
                if ("sql".equals(tag)) {
                    registerSqlFragment(element, sqlFragments);
                } else if ("resultMap".equals(tag)) {
                    registerResultMap(
                            element, namespace, mapper.getClassLoader(), localResultMaps,
                            configuration);
                }
            }
            for (Element element : elements) {
                String tag = element.getTagName();
                if ("sql".equals(tag) || "resultMap".equals(tag)) {
                    continue;
                }
                addStatement(element, mapper, sqlFragments, localResultMaps, configuration);
            }
        } catch (Exception e) {
            throw new IllegalArgumentException(
                    "Invalid mapper XML " + url + ": " + e.getMessage(), e);
        }
    }

    private static List<Element> collectChildElements(Element root) {
        List<Element> result = new ArrayList<>();
        for (Node node = root.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node.getNodeType() == Node.COMMENT_NODE
                    || (node.getNodeType() == Node.TEXT_NODE
                            && node.getNodeValue().trim().isEmpty())) {
                continue;
            }
            if (node.getNodeType() != Node.ELEMENT_NODE) {
                throw new IllegalArgumentException(
                        "Unexpected mapper content: " + node.getNodeName());
            }
            result.add((Element) node);
        }
        return result;
    }

    private static void registerSqlFragment(Element element, Map<String, Element> sqlFragments) {
        if (element.getAttributes().getLength() != 1 || !element.hasAttribute("id")) {
            throw new IllegalArgumentException("<sql> requires only an id attribute");
        }
        String id = element.getAttribute("id").trim();
        if (id.isEmpty()) {
            throw new IllegalArgumentException("<sql> id must not be blank");
        }
        if (sqlFragments.putIfAbsent(id, element) != null) {
            throw new IllegalArgumentException("Duplicate <sql> fragment id: " + id);
        }
    }

    @SuppressWarnings("unchecked")
    private static void registerResultMap(
            Element element,
            String namespace,
            ClassLoader classLoader,
            Map<String, ResultMap> localResultMaps,
            NebulaOrmConfiguration configuration) {
        if (element.getAttributes().getLength() != 2
                || !element.hasAttribute("id")
                || !element.hasAttribute("type")) {
            throw new IllegalArgumentException(
                    "<resultMap> requires exactly id and type attributes");
        }
        String id = element.getAttribute("id").trim();
        String typeName = element.getAttribute("type").trim();
        if (id.isEmpty() || typeName.isEmpty()) {
            throw new IllegalArgumentException("<resultMap> id and type must not be blank");
        }
        Class<?> targetType = loadClass(typeName, classLoader);
        List<ResultMap.ResultMapping> mappings = new ArrayList<>();
        for (Node child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child.getNodeType() == Node.COMMENT_NODE
                    || (child.getNodeType() == Node.TEXT_NODE
                            && child.getNodeValue().trim().isEmpty())) {
                continue;
            }
            if (child.getNodeType() != Node.ELEMENT_NODE) {
                throw new IllegalArgumentException(
                        "Unexpected <resultMap> content: " + child.getNodeName());
            }
            Element entry = (Element) child;
            String tag = entry.getTagName();
            if (!"id".equals(tag) && !"result".equals(tag)) {
                throw new IllegalArgumentException(
                        "Unsupported <resultMap> child element: " + tag);
            }
            NamedNodeMap attrs = entry.getAttributes();
            for (int i = 0; i < attrs.getLength(); i++) {
                String attrName = attrs.item(i).getNodeName();
                if (!"column".equals(attrName)
                        && !"property".equals(attrName)
                        && !"typeHandler".equals(attrName)) {
                    throw new IllegalArgumentException(
                            "Unsupported attribute on <" + tag + ">: " + attrName);
                }
            }
            if (!entry.hasAttribute("column") || !entry.hasAttribute("property")) {
                throw new IllegalArgumentException(
                        "<" + tag + "> requires column and property attributes");
            }
            String column = entry.getAttribute("column").trim();
            String property = entry.getAttribute("property").trim();
            if (column.isEmpty() || property.isEmpty()) {
                throw new IllegalArgumentException(
                        "<" + tag + "> column and property must not be blank");
            }
            Class<? extends TypeHandler<?>> handlerClass = null;
            if (entry.hasAttribute("typeHandler")) {
                Class<?> loaded = loadClass(entry.getAttribute("typeHandler").trim(), classLoader);
                if (!TypeHandler.class.isAssignableFrom(loaded)) {
                    throw new IllegalArgumentException(
                            "typeHandler does not implement TypeHandler: " + loaded.getName());
                }
                handlerClass = (Class<? extends TypeHandler<?>>) loaded;
            }
            mappings.add(
                    new ResultMap.ResultMapping(column, property, handlerClass, "id".equals(tag)));
        }
        String qualifiedId = namespace + "." + id;
        ResultMap resultMap = new ResultMap(qualifiedId, targetType, mappings);
        if (localResultMaps.putIfAbsent(id, resultMap) != null) {
            throw new IllegalArgumentException("Duplicate <resultMap> id: " + id);
        }
        configuration.addResultMap(resultMap);
    }

    private static Class<?> loadClass(String className, ClassLoader loader) {
        ClassLoader effective =
                loader != null ? loader : Thread.currentThread().getContextClassLoader();
        try {
            return Class.forName(className, false, effective);
        } catch (ClassNotFoundException e) {
            try {
                return Class.forName(className);
            } catch (ClassNotFoundException fallback) {
                throw new IllegalArgumentException("Cannot load class: " + className, fallback);
            }
        }
    }

    private static void addStatement(
            Element element,
            Class<?> mapper,
            Map<String, Element> sqlFragments,
            Map<String, ResultMap> localResultMaps,
            NebulaOrmConfiguration configuration) {
        SqlCommandType type;
        switch (element.getTagName()) {
            case "select":
                type = SqlCommandType.SELECT;
                break;
            case "insert":
                type = SqlCommandType.INSERT;
                break;
            case "update":
                type = SqlCommandType.UPDATE;
                break;
            case "delete":
                type = SqlCommandType.DELETE;
                break;
            default:
                throw new IllegalArgumentException(
                        "Unsupported mapper element: " + element.getTagName());
        }
        final ResultMap resultMap =
                validateStatementAttributes(element, type, localResultMaps, configuration);
        String methodName = element.getAttribute("id");
        Method method = null;
        for (Method candidate : mapper.getMethods()) {
            if (candidate.getName().equals(methodName)) {
                if (method != null) {
                    throw new IllegalArgumentException(
                            "Overloaded mapper method is not supported: " + methodName);
                }
                method = candidate;
            }
        }
        if (method == null) {
            throw new IllegalArgumentException("No mapper method for statement: " + methodName);
        }
        String id = mapper.getName() + "." + methodName;
        if (configuration.hasMappedStatement(id)) {
            throw new IllegalArgumentException("Duplicate mapped statement: " + id);
        }
        StringBuilder script = new StringBuilder("<script>");
        appendChildren(element, script, sqlFragments, new LinkedHashSet<>());
        script.append("</script>");
        Class<?> resultType =
                type == SqlCommandType.SELECT
                        ? (resultMap != null
                                ? resultMap.getType()
                                : MapperAnnotationParser.resultType(method))
                        : Integer.class;
        configuration.addMappedStatement(
                new MappedStatement(id, type, script.toString(), resultType, resultMap));
    }

    private static ResultMap validateStatementAttributes(
            Element element,
            SqlCommandType type,
            Map<String, ResultMap> localResultMaps,
            NebulaOrmConfiguration configuration) {
        if (!element.hasAttribute("id")) {
            throw new IllegalArgumentException("Statement requires an id attribute");
        }
        NamedNodeMap attrs = element.getAttributes();
        String resultMapRef = null;
        for (int i = 0; i < attrs.getLength(); i++) {
            String attr = attrs.item(i).getNodeName();
            if ("id".equals(attr)) {
                continue;
            }
            if (type == SqlCommandType.SELECT && "resultMap".equals(attr)) {
                resultMapRef = attrs.item(i).getNodeValue().trim();
                continue;
            }
            throw new IllegalArgumentException(
                    "Unsupported statement attribute '" + attr + "' on <"
                            + element.getTagName() + ">");
        }
        if (resultMapRef == null) {
            return null;
        }
        ResultMap resolved = localResultMaps.get(resultMapRef);
        if (resolved == null) {
            resolved = configuration.getResultMap(resultMapRef);
        }
        if (resolved == null) {
            throw new IllegalArgumentException("Unknown resultMap reference: " + resultMapRef);
        }
        return resolved;
    }

    private static void appendChildren(
            Node parent,
            StringBuilder script,
            Map<String, Element> sqlFragments,
            Set<String> activeIncludes) {
        for (Node child = parent.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child.getNodeType() == Node.TEXT_NODE
                    || child.getNodeType() == Node.CDATA_SECTION_NODE) {
                appendEscaped(script, child.getNodeValue(), false);
            } else if (child.getNodeType() == Node.ELEMENT_NODE) {
                Element element = (Element) child;
                String tag = element.getTagName();
                if ("include".equals(tag)) {
                    expandInclude(element, script, sqlFragments, activeIncludes);
                    continue;
                }
                Set<String> allowedAttrs = DYNAMIC_TAG_ATTRIBUTES.get(tag);
                if (allowedAttrs == null) {
                    throw new IllegalArgumentException("Unsupported dynamic element: " + tag);
                }
                script.append('<').append(tag);
                NamedNodeMap attributes = element.getAttributes();
                for (int i = 0; i < attributes.getLength(); i++) {
                    Node attribute = attributes.item(i);
                    String name = attribute.getNodeName();
                    if (!allowedAttrs.contains(name)) {
                        throw new IllegalArgumentException(
                                "Unsupported " + tag + " attribute: " + name);
                    }
                    script.append(' ').append(name).append("=\"");
                    appendEscaped(script, attribute.getNodeValue(), true);
                    script.append('"');
                }
                script.append('>');
                appendChildren(child, script, sqlFragments, activeIncludes);
                script.append("</").append(tag).append('>');
            } else if (child.getNodeType() != Node.COMMENT_NODE) {
                throw new IllegalArgumentException(
                        "Unsupported template content: " + child.getNodeName());
            }
        }
    }

    private static void expandInclude(
            Element element,
            StringBuilder script,
            Map<String, Element> sqlFragments,
            Set<String> activeIncludes) {
        if (element.getAttributes().getLength() != 1 || !element.hasAttribute("refid")) {
            throw new IllegalArgumentException("<include> requires only a refid attribute");
        }
        if (element.hasChildNodes()) {
            throw new IllegalArgumentException("<include> must be an empty element");
        }
        String refid = element.getAttribute("refid").trim();
        Element fragment = sqlFragments.get(refid);
        if (fragment == null) {
            throw new IllegalArgumentException("Unknown <sql> fragment refid: " + refid);
        }
        if (!activeIncludes.add(refid)) {
            throw new IllegalArgumentException("Circular <include> reference detected: " + refid);
        }
        try {
            appendChildren(fragment, script, sqlFragments, activeIncludes);
        } finally {
            activeIncludes.remove(refid);
        }
    }

    private static void appendEscaped(StringBuilder result, String value, boolean attribute) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '&') {
                result.append("&amp;");
            } else if (c == '<') {
                result.append("&lt;");
            } else if (c == '>') {
                result.append("&gt;");
            } else if (attribute && c == '"') {
                result.append("&quot;");
            } else if (attribute && c == '\n') {
                result.append("&#10;");
            } else if (attribute && c == '\r') {
                result.append("&#13;");
            } else if (attribute && c == '\t') {
                result.append("&#9;");
            } else {
                result.append(c);
            }
        }
    }
}
