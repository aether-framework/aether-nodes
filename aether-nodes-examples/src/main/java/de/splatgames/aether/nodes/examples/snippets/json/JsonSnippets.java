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

package de.splatgames.aether.nodes.examples.snippets.json;

import de.splatgames.aether.nodes.json.DuplicateKeyPolicy;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonError;
import de.splatgames.aether.nodes.json.JsonLimits;
import de.splatgames.aether.nodes.json.JsonNumber;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonParseResult;
import de.splatgames.aether.nodes.json.JsonReader;
import de.splatgames.aether.nodes.json.JsonSyntaxException;
import de.splatgames.aether.nodes.json.JsonToken;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.JsonWriter;
import org.jetbrains.annotations.NotNull;

/**
 * Supplies complete JSON model, reader, writer, limit, and precision examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class JsonSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private JsonSnippets() {
    }

    /**
     * Reads a configuration and handles the structured error path first.
     *
     * @return {@code port 8080}
     */
    @NotNull
    public static String readJson() {
        // @formatter:off
        // @start region="readJson"
        final JsonParseResult result = Json.read("{\"host\":\"example.org\",\"port\":8080}");
        if (result.error() != null) {
            return "invalid configuration: " + result.error().message().toPlainString();
        }
        if (result.valueOrThrow() instanceof JsonObject config && config.find("port") instanceof JsonNumber port) {
            return "port " + port.intValueExact();
        }
        return "no port";
        // @end
        // @formatter:on
    }

    /**
     * Builds a mixed immutable value and writes compact JSON.
     *
     * @return the exact object text
     */
    @NotNull
    public static String buildJson() {
        // @formatter:off
        // @start region="buildJson"
        final JsonValue document = JsonObject.builder()
                .put("name", "Aether")
                .put("versions", JsonArray.ofInts(new int[] {1, 2}))
                .put("active", true)
                .build();
        return document.toJson();
        // @end
        // @formatter:on
    }

    /**
     * Pulls an array and sums exact integer tokens without building a tree.
     *
     * @return {@code 6}
     */
    @NotNull
    public static String pullReader() {
        // @formatter:off
        // @start region="pullReader"
        final JsonReader reader = JsonReader.of("[1,2,3]");
        int sum = 0;
        while (true) {
            final JsonToken token = reader.next();
            if (token == JsonToken.NUMBER) {
                sum += reader.numberValue().intValueExact();
            } else if (token == JsonToken.ERROR) {
                return reader.error().toString();
            } else if (token == JsonToken.END) {
                return Integer.toString(sum);
            }
        }
        // @end
        // @formatter:on
    }

    /**
     * Streams a nested protocol-shaped object without an intermediate model.
     *
     * @return the exact compact document
     */
    @NotNull
    public static String streamWriter() {
        // @formatter:off
        // @start region="streamWriter"
        return JsonWriter.compact()
                .beginObject()
                .name("method").value("textDocument/didOpen")
                .name("params").beginObject()
                .name("version").value(1)
                .endObject()
                .endObject()
                .toJson();
        // @end
        // @formatter:on
    }

    /**
     * Applies tighter limits and deterministic last-wins duplicate handling.
     *
     * @return {@code {"mode":"safe"}}
     */
    @NotNull
    public static String jsonLimits() {
        // @formatter:off
        // @start region="jsonLimits"
        final JsonLimits limits = JsonLimits.defaults()
                .withMaxDepth(128)
                .withMaxLength(1_048_576)
                .withDuplicateKeys(DuplicateKeyPolicy.LAST_WINS);
        final JsonValue value = Json.read("{\"mode\":\"fast\",\"mode\":\"safe\"}", limits).valueOrThrow();
        return Json.write(value);
        // @end
        // @formatter:on
    }

    /**
     * Converts a malformed-document result to a diagnostic exception at an explicit boundary.
     *
     * @return {@code AN0920 at 3}
     */
    @NotNull
    public static String parseOrThrow() {
        // @formatter:off
        // @start region="parseOrThrow"
        try {
            Json.parse("[1,]");
            return "valid";
        } catch (final JsonSyntaxException exception) {
            final JsonError error = exception.error();
            return error.code().id() + " at " + error.offset();
        }
        // @end
        // @formatter:on
    }

    /**
     * Keeps a large integer's decimal text until an explicit binary conversion is requested.
     *
     * @return the exact lexeme followed by the rounded binary64 value
     */
    @NotNull
    public static String numberPrecision() {
        // @formatter:off
        // @start region="numberPrecision"
        final JsonNumber identifier = (JsonNumber) Json.parse("9007199254740993");
        return identifier.lexeme() + " / " + identifier.doubleValue();
        // @end
        // @formatter:on
    }
}
