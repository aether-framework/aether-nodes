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

package de.splatgames.aether.nodes.lsp.protocol;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.rpc.RpcErrorCodes;
import de.splatgames.aether.nodes.lsp.ProtocolFeature;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspMessageParams;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the test-only LSP meta-model interpreter against known model facts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MetaModelTest {

    @Test
    @DisplayName("models load with their exact versions and declaration counts")
    void loadsExpectedModels() {
        assertAll(
                () -> assertThat(MetaModel.v317().version()).isEqualTo("3.17.0"),
                () -> assertThat(MetaModel.v318().version()).isEqualTo("3.18.0"),
                () -> assertThat(counts(MetaModel.v317())).containsExactly(67, 26, 324, 37, 21),
                () -> assertThat(counts(MetaModel.v318())).containsExactly(69, 26, 387, 40, 23));
    }

    @Test
    @DisplayName("property resolution preserves inheritance order and union optionality")
    void resolvesEffectiveProperties() {
        final List<MetaModel.Property> reference = MetaModel.v317().properties(reference("ReferenceParams"));
        final List<MetaModel.Property> changes = MetaModel.v317().properties(reference(
                "TextDocumentContentChangeEvent"));

        assertAll(
                () -> assertThat(reference).extracting(MetaModel.Property::name).containsExactly(
                        "textDocument", "position", "workDoneToken", "partialResultToken", "context"),
                () -> assertThat(changes).extracting(MetaModel.Property::name)
                        .containsExactly("range", "rangeLength", "text"),
                () -> assertThat(changes).extracting(MetaModel.Property::optional)
                        .containsExactly(true, true, false));
    }

    @Test
    @DisplayName("leading versions parse even when their since text continues with prose")
    void parsesLeadingVersion() {
        assertAll(
                () -> assertThat(MetaModel.version(
                                "3.17.0 - support for negotiated position encoding."))
                        .containsExactly(3, 17, 0),
                () -> assertThat(MetaModel.version("3.18 ServerInfo type name added."))
                        .containsExactly(3, 18, 0),
                () -> assertThat(MetaModel.version("version 3.12.0")).containsExactly(3, 12, 0));
    }

    @Test
    @DisplayName("type checker rejects shape, range, membership, and unknown-member violations")
    void checkerRejectsViolations() {
        final MetaModel model = MetaModel.v317();
        final JsonValue positionType = reference("Position");
        final JsonValue severityType = reference("DiagnosticSeverity");
        final JsonValue foldingKindType = reference("FoldingRangeKind");

        assertAll(
                () -> assertThat(model.check(Json.parse("{\"line\":0}"), positionType, "")).isNotEmpty(),
                () -> assertThat(model.check(
                                Json.parse("{\"line\":0,\"character\":0,\"extra\":1}"), positionType, ""))
                        .isNotEmpty(),
                () -> assertThat(model.check(Json.parse("-1"), reference("uinteger"), "")).isNotEmpty(),
                () -> assertThat(model.check(Json.parse("5"), severityType, "")).isNotEmpty(),
                () -> assertThat(model.check(Json.parse("\"custom\""), foldingKindType, "")).isEmpty());
    }

    @Test
    @DisplayName("every protocol feature path resolves through the 3.18 ClientCapabilities model")
    void featurePathsResolve() {
        final MetaModel model = MetaModel.v318();
        for (final ProtocolFeature feature : ProtocolFeature.values()) {
            assertThat(resolvePath(model, feature.path())).as(feature.name()).isNotNull();
        }
    }

    @Test
    @DisplayName("feature paths resolve to the types their capability checks require")
    void featurePathsResolveToRequiredTypes() {
        final MetaModel model = MetaModel.v318();
        for (final ProtocolFeature feature : ProtocolFeature.values()) {
            final JsonValue type = resolvePath(model, feature.path());
            if (feature == ProtocolFeature.DIAGNOSTIC_TAGS) {
                assertThat(type).as(feature.name()).isEqualTo(reference("ClientDiagnosticsTagOptions"));
            } else if (feature == ProtocolFeature.DOCUMENT_SYMBOL_TAGS) {
                assertThat(type).as(feature.name()).isEqualTo(reference("ClientSymbolTagOptions"));
            } else if (feature == ProtocolFeature.CODE_ACTION_LITERALS) {
                assertThat(type).as(feature.name()).isEqualTo(reference("ClientCodeActionKindOptions"));
            } else if (feature == ProtocolFeature.CODE_ACTION_RESOLVE_EDIT
                    || feature == ProtocolFeature.INLAY_HINT_RESOLVE_TOOLTIP) {
                assertThat(type).as(feature.name()).isEqualTo(JsonObject.builder()
                        .put("kind", "array")
                        .put("element", JsonObject.builder().put("kind", "base").put("name", "string").build())
                        .build());
            } else if (feature == ProtocolFeature.COMPLETION_TAGS) {
                assertThat(type).as(feature.name()).isEqualTo(reference("CompletionItemTagOptions"));
            } else if (feature == ProtocolFeature.HOVER_MARKDOWN
                    || feature == ProtocolFeature.COMPLETION_DOCUMENTATION_MARKDOWN
                    || feature == ProtocolFeature.SIGNATURE_DOCUMENTATION_MARKDOWN) {
                assertThat(type).as(feature.name()).isEqualTo(JsonObject.builder()
                        .put("kind", "array")
                        .put("element", reference("MarkupKind"))
                        .build());
            } else if (feature == ProtocolFeature.COMPLETION_LAZY_EDITS) {
                assertThat(type).as(feature.name()).isEqualTo(JsonObject.builder()
                        .put("kind", "array")
                        .put("element", JsonObject.builder().put("kind", "base").put("name", "string").build())
                        .build());
            } else {
                assertThat(type).as(feature.name()).isEqualTo(JsonObject.builder()
                        .put("kind", "base")
                        .put("name", "boolean")
                        .build());
            }
        }
    }

    @Test
    @DisplayName("conformance rejects an ungated member introduced after the baseline")
    void requiresGatesForPostBaselineMembers() {
        final JsonObject full = JsonObject.builder()
                .put("workDoneProgress", true)
                .put("rangesSupport", true)
                .build();
        final ConformanceCase<JsonObject> testCase = new ConformanceCase<>(
                JsonObject.class,
                "DocumentRangeFormattingOptions",
                "DocumentRangeFormattingOptions",
                objectCodec(),
                full,
                JsonObject.empty(),
                Map.of(),
                java.util.Set.of());

        assertThatThrownBy(() -> MetaModelAssertions.assertConforms(testCase))
                .hasMessageContaining("gates post-3.17 member rangesSupport");
    }

    @Test
    @DisplayName("conformance rejects an ungated post-baseline enumeration value")
    void requiresGateForPostBaselineEnumerationValues() {
        final ConformanceCase<LspMessageParams> testCase = new ConformanceCase<>(
                LspMessageParams.class,
                "LogMessageParams",
                "LogMessageParams",
                LspMessageParams.CODEC,
                new LspMessageParams(5, "debug"),
                new LspMessageParams(1, ""),
                Map.of(),
                java.util.Set.of());

        assertThatThrownBy(() -> MetaModelAssertions.assertConforms(testCase))
                .hasMessageContaining("gates post-3.17 member type at /type");
    }

    @Test
    @DisplayName("post-baseline nested properties and enumeration values are found")
    void findsNestedPostBaselineElements() {
        final JsonValue enumerationType = Json.parse("""
                {"kind":"literal","value":{"properties":[
                {"name":"message","optional":false,"type":{"kind":"reference","name":"MessageType"}}
                ]}}
                """);
        final JsonValue propertyType = Json.parse("""
                {"kind":"literal","value":{"properties":[
                {"name":"outer","optional":false,"type":{"kind":"literal","value":{"properties":[
                {"name":"future","optional":false,"since":"3.18.0","type":{"kind":"base","name":"boolean"}}
                ]}}}
                ]}}
                """);

        assertAll(
                () -> assertThat(MetaModel.v317().postBaselinePaths(
                                Json.parse("{\"message\":5}"), enumerationType))
                        .containsExactly("/message"),
                () -> assertThat(MetaModel.v317().postBaselinePaths(
                                Json.parse("{\"outer\":{\"future\":true}}"), propertyType))
                        .containsExactly("/outer/future"));
    }

    @Test
    @DisplayName("closed protocol enumerations match both bundled meta models")
    void closedEnumerationsMatchModels() {
        assertClosedEnumerations(MetaModel.v317(), "TraceValues");
        assertClosedEnumerations(MetaModel.v318(), "TraceValue");
    }

    @Test
    @DisplayName("JSON-RPC constants equal standard meta-model enumeration values")
    void rpcErrorConstantsMatch() {
        final Map<String, Integer> values = enumerationIntegers(MetaModel.v317(), "ErrorCodes");
        final Map<String, Integer> lsp = enumerationIntegers(MetaModel.v317(), "LSPErrorCodes");

        assertAll(
                () -> assertThat(values.get("ParseError")).isEqualTo(RpcErrorCodes.PARSE_ERROR),
                () -> assertThat(values.get("InvalidRequest")).isEqualTo(RpcErrorCodes.INVALID_REQUEST),
                () -> assertThat(values.get("MethodNotFound")).isEqualTo(RpcErrorCodes.METHOD_NOT_FOUND),
                () -> assertThat(values.get("InvalidParams")).isEqualTo(RpcErrorCodes.INVALID_PARAMS),
                () -> assertThat(values.get("InternalError")).isEqualTo(RpcErrorCodes.INTERNAL_ERROR),
                () -> assertThat(values.get("ServerNotInitialized")).isEqualTo(RpcErrorCodes.SERVER_NOT_INITIALIZED),
                () -> assertThat(values.get("UnknownErrorCode")).isEqualTo(RpcErrorCodes.UNKNOWN_ERROR_CODE),
                () -> assertThat(lsp.get("RequestFailed")).isEqualTo(RpcErrorCodes.REQUEST_FAILED),
                () -> assertThat(lsp.get("ServerCancelled")).isEqualTo(RpcErrorCodes.SERVER_CANCELLED),
                () -> assertThat(lsp.get("ContentModified")).isEqualTo(RpcErrorCodes.CONTENT_MODIFIED),
                () -> assertThat(lsp.get("RequestCancelled")).isEqualTo(RpcErrorCodes.REQUEST_CANCELLED));
    }

    /**
     * Supplies identity conversion for the locally constructed object samples.
     *
     * @return object identity codec
     */
    @NotNull
    private static JsonCodec<JsonObject> objectCodec() {
        return new JsonCodec<>() {
            @NotNull
            @Override
            public JsonValue encode(@NotNull final JsonObject value) {
                return value;
            }

            @NotNull
            @Override
            public JsonObject decode(@NotNull final JsonValue json) {
                if (json instanceof JsonObject object) {
                    return object;
                }
                throw new AssertionError("test sample was not an object: " + json);
            }
        };
    }

    /**
     * Asserts each closed protocol enumeration's complete declared value set.
     *
     * @param model selected meta model
     * @param traceName version-specific trace enumeration name
     */
    private static void assertClosedEnumerations(@NotNull final MetaModel model,
            @NotNull final String traceName) {
        assertAll(
                () -> assertThat(enumerationIntegers(model, "DiagnosticSeverity").values())
                        .containsExactly(1, 2, 3, 4),
                () -> assertThat(enumerationIntegers(model, "DiagnosticTag").values())
                        .containsExactly(1, 2),
                () -> assertThat(enumerationIntegers(model, "SymbolKind").values())
                        .containsExactly(
                                1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13,
                                14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24, 25, 26),
                () -> assertThat(enumerationIntegers(model, "SymbolTag").values()).containsExactly(1),
                () -> assertThat(enumerationIntegers(model, "CompletionItemKind").values())
                        .containsExactly(
                                1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13,
                                14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24, 25),
                () -> assertThat(enumerationIntegers(model, "CompletionItemTag").values()).containsExactly(1),
                () -> assertThat(enumerationIntegers(model, "InsertTextFormat").values()).containsExactly(1, 2),
                () -> assertThat(enumerationIntegers(model, "CompletionTriggerKind").values())
                        .containsExactly(1, 2, 3),
                () -> assertThat(enumerationIntegers(model, "SignatureHelpTriggerKind").values())
                        .containsExactly(1, 2, 3),
                () -> assertThat(enumerationIntegers(model, "FileChangeType").values()).containsExactly(1, 2, 3),
                () -> assertThat(enumerationIntegers(model, "MessageType").values()).containsExactly(1, 2, 3, 4, 5),
                () -> assertThat(enumerationStrings(model, "MarkupKind").values())
                        .containsExactly("plaintext", "markdown"),
                () -> assertThat(enumerationStrings(model, traceName).values())
                        .containsExactly("off", "messages", "verbose"));
    }

    /**
     * Returns top-level declaration counts in the documented order.
     *
     * @param model selected model
     * @return requests, notifications, structures, enumerations, and aliases
     */
    private static int @NotNull [] counts(@NotNull final MetaModel model) {
        return new int[]{
                model.count("requests"),
                model.count("notifications"),
                model.count("structures"),
                model.count("enumerations"),
                model.count("typeAliases")
        };
    }

    /**
     * Constructs a reference descriptor used by the test interpreter.
     *
     * @param name reference name
     * @return reference type descriptor
     */
    @NotNull
    private static JsonValue reference(@NotNull final String name) {
        if (name.equals("uinteger")) {
            return JsonObject.builder().put("kind", "base").put("name", name).build();
        }
        return JsonObject.builder().put("kind", "reference").put("name", name).build();
    }

    /**
     * Resolves a dotted property path through structure references.
     *
     * @param model selected model
     * @param path dotted path rooted at ClientCapabilities
     * @return final type descriptor, or {@code null} when unresolved
     */
    @org.jetbrains.annotations.Nullable
    private static JsonValue resolvePath(@NotNull final MetaModel model, @NotNull final String path) {
        JsonValue type = reference("ClientCapabilities");
        int start = 0;
        while (start < path.length()) {
            final int dot = path.indexOf('.', start);
            final String segment = path.substring(start, dot < 0 ? path.length() : dot);
            MetaModel.Property found = null;
            for (final MetaModel.Property property : model.properties(type)) {
                if (property.name().equals(segment)) {
                    found = property;
                    break;
                }
            }
            if (found == null) {
                return null;
            }
            type = found.type();
            if (dot < 0) {
                return type;
            }
            start = dot + 1;
        }
        return null;
    }

    /**
     * Extracts integer enumeration values by declared member name.
     *
     * @param model selected model
     * @param name enumeration name
     * @return insertion-ordered name-to-integer map
     */
    @NotNull
    private static Map<String, Integer> enumerationIntegers(@NotNull final MetaModel model,
            @NotNull final String name) {
        final JsonObject enumeration = java.util.Objects.requireNonNull(model.enumeration(name), name);
        final JsonArray values = (JsonArray) enumeration.require("values");
        final Map<String, Integer> result = new LinkedHashMap<>();
        for (final JsonValue value : values.elements()) {
            final JsonObject item = (JsonObject) value;
            final String itemName = ((de.splatgames.aether.nodes.json.JsonString) item.require("name")).value();
            final int itemValue = ((de.splatgames.aether.nodes.json.JsonNumber) item.require("value")).intValueExact();
            result.put(itemName, itemValue);
        }
        return result;
    }

    /**
     * Extracts string enumeration values by declared member name.
     *
     * @param model selected model
     * @param name enumeration name
     * @return insertion-ordered name-to-string map
     */
    @NotNull
    private static Map<String, String> enumerationStrings(@NotNull final MetaModel model,
            @NotNull final String name) {
        final JsonObject enumeration = java.util.Objects.requireNonNull(model.enumeration(name), name);
        final JsonArray values = (JsonArray) enumeration.require("values");
        final Map<String, String> result = new LinkedHashMap<>();
        for (final JsonValue value : values.elements()) {
            final JsonObject item = (JsonObject) value;
            final String itemName = ((de.splatgames.aether.nodes.json.JsonString) item.require("name")).value();
            final String itemValue = ((de.splatgames.aether.nodes.json.JsonString) item.require("value")).value();
            result.put(itemName, itemValue);
        }
        return result;
    }
}
