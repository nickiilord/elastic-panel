package com.elasticpanel.core;

import com.elasticpanel.core.json.JsonUtil;
import tools.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * JsonUtil 的单元测试：解析、对象校验、漂亮打印、紧凑输出与合法性判断。
 */
class JsonUtilTest {

    @Test
    void parse_returnsNodeForObjectArrayAndScalars() {
        assertEquals("logs", JsonUtil.parse("{\"index\":\"logs\"}").get("index").asString());
        assertEquals(2, JsonUtil.parse("[1,2]").size());
        assertEquals("文本", JsonUtil.parse("\"文本\"").asString());
        assertEquals(42, JsonUtil.parse("42").asInt());
        assertTrue(JsonUtil.parse("null").isNull());
        assertTrue(JsonUtil.parse("true").asBoolean());
    }

    @Test
    void parse_rejectsNullEmptyAndBlank() {
        JsonFormatException e1 = assertThrows(JsonFormatException.class, () -> JsonUtil.parse(null));
        assertTrue(e1.getMessage().contains("空"));
        assertThrows(JsonFormatException.class, () -> JsonUtil.parse(""));
        assertThrows(JsonFormatException.class, () -> JsonUtil.parse("   \n\t "));
        assertThrows(JsonFormatException.class, () -> JsonUtil.parse("\uFEFF"));
    }

    @Test
    void parse_rejectsMalformedJsonWithReason() {
        for (String bad : new String[]{"{", "{\"a\":}", "[1,2", "{'a':1}", "{a:1}", "{}{}", "{\"a\":1} trailing", "{\"a\":1,}"}) {
            JsonFormatException e = assertThrows(JsonFormatException.class, () -> JsonUtil.parse(bad), "应拒绝: " + bad);
            assertTrue(e.getMessage().length() > 0, "异常应带有原因");
        }
    }

    @Test
    void parseObject_returnsObjectNode() {
        JsonNode node = JsonUtil.parseObject("  {\"a\":{\"b\":[1,2,3]}}  ");
        assertTrue(node.isObject());
        assertEquals(3, node.get("a").get("b").size());
    }

    @Test
    void parseObject_rejectsNonObjectTopLevel() {
        for (String bad : new String[]{"[1,2]", "\"text\"", "42", "true", "null"}) {
            JsonFormatException e = assertThrows(JsonFormatException.class, () -> JsonUtil.parseObject(bad));
            assertEquals("请求体必须是 JSON 对象", e.getMessage());
        }
        assertThrows(JsonFormatException.class, () -> JsonUtil.parseObject(""));
        assertThrows(JsonFormatException.class, () -> JsonUtil.parseObject("{bad"));
    }

    @Test
    void pretty_usesTwoSpaceIndentAndKeepsChineseUnescaped() {
        String pretty = JsonUtil.pretty("{\"name\":\"中文\",\"nested\":{\"list\":[1,2]}}");
        // Jackson 3 的带缩进格式器会让数组元素各占一行并缩进两个空格。
        String expected = "{\n  \"name\": \"中文\",\n  \"nested\": {\n    \"list\": [\n      1,\n      2\n    ]\n  }\n}";
        assertEquals(expected, pretty);
        assertFalse(pretty.contains("\r"), "漂亮打印应统一使用 LF 换行");
        assertFalse(pretty.contains("\\u"));
        assertFalse(pretty.contains("\"中文\"".replace("中", "\\u4e2d")));
    }

    @Test
    void pretty_preservesCharacterContent() {
        String pretty = JsonUtil.pretty("{\"text\":\"中文\"}");
        assertTrue(pretty.contains("中文"));
        String roundTrip = JsonUtil.compact(pretty);
        assertEquals("中文", JsonUtil.parse(roundTrip).get("text").asString());
    }

    @Test
    void pretty_nodeOverloadFormatsWithoutReParsing() {
        JsonNode node = JsonUtil.parse("{\"a\":[{\"b\":\"值\"}]}");
        String pretty = JsonUtil.pretty(node);
        assertTrue(pretty.contains("\n  \"a\""));
        assertTrue(pretty.contains("值"));
    }

    @Test
    void pretty_rejectsInvalidJsonAndNullNode() {
        assertThrows(JsonFormatException.class, () -> JsonUtil.pretty("{bad"));
        assertThrows(JsonFormatException.class, () -> JsonUtil.pretty(""));
        assertThrows(JsonFormatException.class, () -> JsonUtil.pretty((JsonNode) null));
    }

    @Test
    void compact_outputsSingleLineWithoutEscapingChinese() {
        String compact = JsonUtil.compact("{\n  \"名称\" : \"日志\",\n  \"n\" : 1\n}");
        assertEquals("{\"名称\":\"日志\",\"n\":1}", compact);
        assertFalse(compact.contains("\n"));
        assertFalse(compact.contains("\\u"));
    }

    @Test
    void compact_nodeOverloadWorksAndRejectsNull() {
        assertEquals("[1,2,3]", JsonUtil.compact(JsonUtil.parse("[ 1, 2, 3 ]")));
        assertThrows(JsonFormatException.class, () -> JsonUtil.compact((JsonNode) null));
    }

    @Test
    void compact_rejectsInvalidJson() {
        assertThrows(JsonFormatException.class, () -> JsonUtil.compact("{bad"));
        assertThrows(JsonFormatException.class, () -> JsonUtil.compact(""));
        assertThrows(JsonFormatException.class, () -> JsonUtil.compact((String) null));
    }

    @Test
    void isValidJson_distinguishesValidFromInvalid() {
        assertTrue(JsonUtil.isValidJson("{\"a\":1}"));
        assertTrue(JsonUtil.isValidJson("[1,2]"));
        assertTrue(JsonUtil.isValidJson(" null "));
        assertFalse(JsonUtil.isValidJson("{bad"));
        assertFalse(JsonUtil.isValidJson("{}{}"));
        assertFalse(JsonUtil.isValidJson(""));
        assertFalse(JsonUtil.isValidJson("   "));
        assertFalse(JsonUtil.isValidJson(null));
    }

    @Test
    void parse_doesNotShareMutableTreeBetweenCalls() {
        JsonNode first = JsonUtil.parse("{\"a\":1}");
        JsonNode second = JsonUtil.parse("{\"a\":1}");
        assertTrue(first != second);
        assertSame(first.get("a"), first.get("a"));
        assertEquals(1, second.get("a").asInt());
    }
}
