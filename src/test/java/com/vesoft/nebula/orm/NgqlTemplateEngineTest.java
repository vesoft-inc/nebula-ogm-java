package com.vesoft.nebula.orm;

import com.vesoft.nebula.orm.binding.GqlTemplateEngine;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class NgqlTemplateEngineTest {

    @Test
    void shouldRenderForeachScopesArraysMapsAndNestedProperties() {
        Map<String, Object> row = new LinkedHashMap<String, Object>();
        row.put("name", "O'Neil");
        row.put("values", new int[] {7, 8});
        Map<String, Object> params = new LinkedHashMap<String, Object>();
        params.put("rows", Arrays.asList(row, Collections.singletonMap("name", "Second")));
        params.put("item", "outer");
        String nested =
                "<script>#{item}:<foreach collection=\"rows\" item=\"item\" index=\"i\" "
                    + "separator=\";\">"
                        + "#{i}=#{item.name}</foreach>:#{item}</script>";
        Assertions.assertEquals(
                "'outer':0='O\\'Neil';1='Second':'outer'",
                GqlTemplateEngine.render(nested, params));

        params.put("rows", Collections.singletonList(row));
        String arrays =
                "<script><foreach collection=\"rows\" item=\"row\">#{row.name}"
                        + "<foreach collection=\"row.values\" item=\"v\" index=\"n\" open=\"[\" "
                        + "close=\"]\" separator=\",\">"
                        + "#{n}:#{v}</foreach></foreach></script>";
        Assertions.assertEquals("'O\\'Neil'[0:7,1:8]", GqlTemplateEngine.render(arrays, params));

        Map<String, Object> entries = new LinkedHashMap<String, Object>();
        entries.put("first", 10);
        entries.put("second", 20);
        params.put("entries", entries);
        Assertions.assertEquals(
                "'first'=10,'second'=20",
                GqlTemplateEngine.render(
                        "<script><foreach collection=\"entries\" item=\"v\" index=\"k\" "
                            + "separator=\",\">#{k}=#{v}</foreach></script>",
                        params));
    }

    @Test
    void shouldRejectInvalidForeachAndUnsafeScripts() {
        Map<String, Object> params = new LinkedHashMap<String, Object>();
        params.put("rows", Arrays.asList("x", "y"));
        params.put("empty", Collections.emptyList());
        params.put("nullValue", null);
        String[] invalid = {
            "<script><foreach collection=\"empty\">#{item}</foreach></script>",
            "<script><foreach collection=\"nullValue\">#{item}</foreach></script>",
            "<script><foreach collection=\"missing\">#{item}</foreach></script>",
            "<script><foreach collection=\"rows\" item=\"x\" index=\"x\">#{x}</foreach></script>",
            "<script><foreach collection=\"rows\" nullable=\"true\">#{item}</foreach></script>",
            "<script><foreach collection=\"rows\" separator=\"#{rows}\">#{item}</foreach></script>",
            "<script><foreach collection=\"rows\">'#{item}'</foreach></script>",
            "<script><foreach collection=\"rows\">#{item.missing}</foreach></script>",
            "<script><foreach collection=\"rows\">#{item.class}</foreach></script>",
            "<script><if>RETURN 1</if></script>",
            "<script>RETURN &#36;{rows}</script>",
            "<script>RETURN #{bad-name}</script>",
            "<script>RETURN &external;</script>"
        };
        for (String template : invalid) {
            Assertions.assertThrows(
                    IllegalArgumentException.class,
                () -> GqlTemplateEngine.render(template, params),
                    template);
        }
    }

    @Test
    void shouldEscapeAndRenderLiteral() {
        Map<String, Object> params = new LinkedHashMap<String, Object>();
        params.put("name", "O'Neil");
        params.put("age", 18);

        String ngql = GqlTemplateEngine.render("RETURN #{name} AS name, #{age} AS age", params);

        Assertions.assertEquals("RETURN 'O\\'Neil' AS name, 18 AS age", ngql);
    }

    @Test
    void shouldEscapeBackslashAndKeepPlaceholderTextInValues() {
        Map<String, Object> params = new LinkedHashMap<String, Object>();
        params.put("name", "\\' OR true // #{x}\n");
        Assertions.assertEquals("RETURN '\\\\\\' OR true // #{x}\\n'",
                                GqlTemplateEngine.render("RETURN #{name}", params));
    }

    @Test
    void shouldRejectUnsafeTemplatesAndUnsupportedValues() {
        Map<String, Object> params = new LinkedHashMap<String, Object>();
        params.put("name", "x");
        Assertions.assertThrows(IllegalArgumentException.class,
            () -> GqlTemplateEngine.render("RETURN '#{name}'", params));
        Assertions.assertThrows(IllegalArgumentException.class,
            () -> GqlTemplateEngine.render("RETURN ${name}", params));
        Assertions.assertThrows(IllegalArgumentException.class,
            () -> GqlTemplateEngine.render("RETURN #{missing}", params));
        Assertions.assertThrows(IllegalArgumentException.class,
            () -> GqlTemplateEngine.render("RETURN #{bad.name}", params));
        params.put("name", new Object());
        Assertions.assertThrows(IllegalArgumentException.class,
            () -> GqlTemplateEngine.render("RETURN #{name}", params));
        params.put("name", Double.NaN);
        Assertions.assertThrows(IllegalArgumentException.class,
            () -> GqlTemplateEngine.render("RETURN #{name}", params));
    }

    @Test
    void shouldRenderDocumentedScalarLiteralsAndEscapes() {
        Map<String, Object> params = new LinkedHashMap<String, Object>();
        params.put("text", "a\\b'\"\t\b\n\r\f中文");
        params.put("flag", true);
        params.put("num", 1.5);
        params.put("empty", null);
        Assertions.assertEquals("RETURN 'a\\\\b\\'\"\\t\\b\\n\\r\\f中文', true, 1.5, NULL",
            GqlTemplateEngine.render("RETURN #{text}, #{flag}, #{num}, #{empty}", params));
        params.put("text", "\u0000");
        Assertions.assertThrows(IllegalArgumentException.class,
            () -> GqlTemplateEngine.render("RETURN #{text}", params));
    }
}

