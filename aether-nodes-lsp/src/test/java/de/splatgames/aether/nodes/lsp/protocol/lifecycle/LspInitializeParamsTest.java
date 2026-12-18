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
package de.splatgames.aether.nodes.lsp.protocol.lifecycle;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonBoolean;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonNumber;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspWorkspaceFolder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies initialization null semantics, copying, hashing, and wire order.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspInitializeParamsTest {

    @Test
    @DisplayName("required nullable members always encode and may be absent while decoding")
    void handlesRequiredNullableMembers() {
        final LspInitializeParams value = minimal(JsonObject.empty(), null);
        final String json = "{\"processId\":null,\"rootUri\":null,\"capabilities\":{}}";

        assertAll(
                () -> assertThat(Json.write(LspInitializeParams.CODEC.encode(value))).isEqualTo(json),
                () -> assertThat(LspInitializeParams.CODEC.decode(Json.parse("{\"capabilities\":{}}")))
                        .isEqualTo(value),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> minimal(null, null))
                        .withMessage("capabilities"));
    }

    @Test
    @DisplayName("initialization decoding rejects a string process identifier")
    void rejectsStringProcessId() {
        assertThatThrownBy(() -> LspInitializeParams.CODEC.decode(Json.parse("""
                {"processId":"12","capabilities":{}}
                """)))
                .isInstanceOf(JsonDecodeException.class)
                .hasMessage("expected an integer, found a string at /processId");
    }

    @Test
    @DisplayName("workspace folder null and absence remain distinct from an empty array")
    void distinguishesWorkspaceFolderAbsenceAndEmptyArray() {
        final LspInitializeParams absent = LspInitializeParams.CODEC.decode(Json.parse("""
                {"capabilities":{}}
                """));
        final LspInitializeParams nullValue = LspInitializeParams.CODEC.decode(Json.parse("""
                {"capabilities":{},"workspaceFolders":null}
                """));
        final LspInitializeParams empty = LspInitializeParams.CODEC.decode(Json.parse("""
                {"capabilities":{},"workspaceFolders":[]}
                """));

        assertAll(
                () -> assertThat(absent.workspaceFolders()).isNull(),
                () -> assertThat(nullValue.workspaceFolders()).isNull(),
                () -> assertThat(empty.workspaceFolders()).isEmpty());
    }

    @Test
    @DisplayName("raw initialization JSON null survives and workspace folders are copied")
    void preservesRawNullAndCopiesFolders() {
        final List<LspWorkspaceFolder> source = new ArrayList<>();
        source.add(new LspWorkspaceFolder("file:///a", "a"));
        final LspInitializeParams value = new LspInitializeParams(
                12,
                new LspClientInfo("editor", "1"),
                "en",
                "file:///root",
                JsonObject.builder().put("x", true).build(),
                JsonNull.INSTANCE,
                LspTraceValue.VERBOSE,
                source);
        source.add(new LspWorkspaceFolder("file:///b", "b"));
        final LspInitializeParams decoded = LspInitializeParams.CODEC.decode(
                LspInitializeParams.CODEC.encode(value));

        assertAll(
                () -> assertThat(value.workspaceFolders()).hasSize(1),
                () -> assertThat(value.initializationOptions()).isSameAs(JsonNull.INSTANCE),
                () -> assertThat(decoded).isEqualTo(value),
                () -> assertThat(Json.write(LspInitializeParams.CODEC.encode(value)))
                        .contains("\"initializationOptions\":null"),
                () -> assertThat(value.toString()).hasSizeLessThan(1_000));
    }

    @Test
    @DisplayName("initialization descriptions bound nested peer strings")
    void boundsNestedPeerStrings() {
        final String large = "x".repeat(1_000_000);
        final LspInitializeParams value = new LspInitializeParams(
                null,
                new LspClientInfo(large, null),
                null,
                null,
                JsonObject.empty(),
                null,
                null,
                List.of(new LspWorkspaceFolder("file:///workspace", large)));

        assertThat(value.toString()).hasSizeLessThan(1_000);
    }

    @Test
    @DisplayName("initialization hash is deterministic and separates raw values")
    void hashesDeterministicallyAndApart() {
        final LspInitializeParams truth = minimal(JsonObject.empty(), JsonBoolean.TRUE);
        final LspInitializeParams nil = minimal(JsonObject.empty(), JsonNull.INSTANCE);
        final LspInitializeParams verbose = new LspInitializeParams(
                null, null, null, null, JsonObject.empty(), null, LspTraceValue.VERBOSE, null);
        final Set<Integer> hashes = new HashSet<>();
        for (int value = 0; value < 256; value++) {
            hashes.add(minimal(JsonObject.empty(), JsonNumber.of(value)).hashCode());
        }

        assertAll(
                () -> assertThat(truth.hashCode()).isEqualTo(1_934_811_306),
                () -> assertThat(nil.hashCode()).isEqualTo(437_048_583),
                () -> assertThat(verbose.hashCode()).isEqualTo(1_933_628_377),
                () -> assertThat(hashes).hasSizeGreaterThanOrEqualTo(250));
    }

    /**
     * Creates a minimal initialization value with selected raw options.
     *
     * @param capabilities raw capabilities
     * @param options raw initialization options
     * @return initialization value
     */
    @org.jetbrains.annotations.NotNull
    private static LspInitializeParams minimal(
            @org.jetbrains.annotations.NotNull final JsonObject capabilities,
            @org.jetbrains.annotations.Nullable final de.splatgames.aether.nodes.json.JsonValue options) {
        return new LspInitializeParams(null, null, null, null, capabilities, options, null, null);
    }
}
