/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package de.splatgames.aether.nodes.lsp.internal;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests iterative pushed-settings flattening.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SettingsFlattenerTest {

    @Test
    @DisplayName("nested scalars and arrays flatten while nulls and invalid keys disappear")
    void flattensSupportedValues() {
        final JsonObject settings = (JsonObject) Json.parse("""
                {"editor":{"tabSize":4,"enabled":true,"names":["a","b"],"skip":null},
                 "bad..key":{"x":"ignored"},"plain":"value"}
                """);

        assertThat(SettingsFlattener.flatten(settings).values()).isEqualTo(Map.of(
                "editor.enabled", "true",
                "editor.names", "[\"a\",\"b\"]",
                "editor.tabSize", "4",
                "plain", "value"));
    }

    @Test
    @DisplayName("later document-order collisions win")
    void laterCollisionWins() {
        final JsonObject settings = (JsonObject) Json.parse("{" +
                "\"a.b\":\"first\",\"a\":{\"b\":\"second\"}}");

        assertThat(SettingsFlattener.flatten(settings).values()).containsExactly(Map.entry("a.b", "second"));
    }

    @Test
    @DisplayName("a later dotted key wins over an earlier nested path")
    void laterDottedCollisionWins() {
        final JsonObject settings = (JsonObject) Json.parse("{" +
                "\"a\":{\"b\":\"first\"},\"a.b\":\"second\"}");

        assertThat(SettingsFlattener.flatten(settings).values())
                .containsExactly(Map.entry("a.b", "second"));
    }

    @Test
    @DisplayName("null and non-object settings become empty settings")
    void ignoresNonObjects() {
        assertThat(SettingsFlattener.flatten(null).values()).isEmpty();
        assertThat(SettingsFlattener.flatten(Json.parse("null")).values()).isEmpty();
        assertThat(SettingsFlattener.flatten(Json.parse("[1,2]")).values()).isEmpty();
        assertThat(SettingsFlattener.flatten(Json.parse("true")).values()).isEmpty();
    }

    @Test
    @DisplayName("invalid member names drop their complete subtrees")
    void dropsInvalidSubtrees() {
        final JsonObject settings = (JsonObject) Json.parse("{" +
                "\"\":{\"x\":1},\".a\":{\"x\":2},\"a.\":{\"x\":3}," +
                "\"a..b\":{\"x\":4},\"ok\":{\"x\":5}}");

        assertThat(SettingsFlattener.flatten(settings).values())
                .containsExactly(Map.entry("ok.x", "5"));
    }

    @Test
    @DisplayName("bounds retained key storage when many leaves share a long prefix")
    void boundsCombinedKeyStorage() {
        final JsonObject.Builder leaves = JsonObject.builder();
        for (int index = 0; index < 100; index++) {
            leaves.put("k" + index, new de.splatgames.aether.nodes.json.JsonString("value"));
        }
        final JsonObject settings = JsonObject.builder().put("x".repeat(20_000), leaves.build()).build();

        assertThat(SettingsFlattener.flatten(settings).values()).hasSize(52);
    }

    @Test
    @DisplayName("drops entries whose dotted keys exceed the configured limit")
    void dropsOverlongKeys() {
        final JsonObject settings = JsonObject.builder()
                .put("x".repeat(65_537), new de.splatgames.aether.nodes.json.JsonString("value"))
                .build();

        assertThat(SettingsFlattener.flatten(settings).values()).isEmpty();
    }

    @Test
    @DisplayName("ten thousand nested objects flatten without recursive stack use")
    void handlesDeepObjectsIteratively() {
        de.splatgames.aether.nodes.json.JsonValue value = new de.splatgames.aether.nodes.json.JsonString("v");
        for (int depth = 0; depth < 10_000; depth++) {
            value = JsonObject.builder().put("x", value).build();
        }

        assertThat(SettingsFlattener.flatten(value).values()).hasSize(1);
    }
}
