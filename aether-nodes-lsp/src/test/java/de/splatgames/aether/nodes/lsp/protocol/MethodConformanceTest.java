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

import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies every protocol method used by the core server against both supported LSP meta models.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MethodConformanceTest {

    /**
     * Literal method-direction and type contract of the core server.
     */
    @NotNull
    private static final List<MethodCase> CASES = List.of(
            MethodCase.request("initialize", "clientToServer", "InitializeParams", "InitializeResult"),
            MethodCase.notification("initialized", "clientToServer", "InitializedParams"),
            MethodCase.request("shutdown", "clientToServer", null, "null"),
            MethodCase.notification("exit", "clientToServer", null),
            MethodCase.notification("textDocument/didOpen", "clientToServer", "DidOpenTextDocumentParams"),
            MethodCase.notification("textDocument/didChange", "clientToServer", "DidChangeTextDocumentParams"),
            MethodCase.notification("textDocument/didClose", "clientToServer", "DidCloseTextDocumentParams"),
            MethodCase.request("textDocument/semanticTokens/full", "clientToServer",
                    "SemanticTokensParams", "SemanticTokens | null"),
            MethodCase.request("textDocument/semanticTokens/range", "clientToServer",
                    "SemanticTokensRangeParams", "SemanticTokens | null"),
            MethodCase.request("textDocument/documentSymbol", "clientToServer",
                    "DocumentSymbolParams", "SymbolInformation[] | DocumentSymbol[] | null"),
            MethodCase.request("textDocument/foldingRange", "clientToServer",
                    "FoldingRangeParams", "FoldingRange[] | null"),
            MethodCase.request("textDocument/selectionRange", "clientToServer",
                    "SelectionRangeParams", "SelectionRange[] | null"),
            MethodCase.request("textDocument/documentLink", "clientToServer",
                    "DocumentLinkParams", "DocumentLink[] | null"),
            MethodCase.request("textDocument/completion", "clientToServer",
                    "CompletionParams", "CompletionItem[] | CompletionList | null"),
            MethodCase.request("completionItem/resolve", "clientToServer", "CompletionItem", "CompletionItem"),
            MethodCase.request("textDocument/hover", "clientToServer", "HoverParams", "Hover | null"),
            MethodCase.request("textDocument/signatureHelp", "clientToServer",
                    "SignatureHelpParams", "SignatureHelp | null"),
            MethodCase.request("textDocument/definition", "clientToServer",
                    "DefinitionParams", "Definition | DefinitionLink[] | null"),
            MethodCase.request("textDocument/references", "clientToServer",
                    "ReferenceParams", "Location[] | null"),
            MethodCase.request("textDocument/documentHighlight", "clientToServer",
                    "DocumentHighlightParams", "DocumentHighlight[] | null"),
            MethodCase.request("textDocument/formatting", "clientToServer",
                    "DocumentFormattingParams", "TextEdit[] | null"),
            MethodCase.request("textDocument/rangeFormatting", "clientToServer",
                    "DocumentRangeFormattingParams", "TextEdit[] | null"),
            MethodCase.request("textDocument/prepareRename", "clientToServer",
                    "PrepareRenameParams", "PrepareRenameResult | null"),
            MethodCase.request("textDocument/rename", "clientToServer", "RenameParams", "WorkspaceEdit | null"),
            MethodCase.request("textDocument/inlayHint", "clientToServer", "InlayHintParams", "InlayHint[] | null"),
            MethodCase.request("inlayHint/resolve", "clientToServer", "InlayHint", "InlayHint"),
            MethodCase.notification("workspace/didChangeConfiguration", "clientToServer",
                    "DidChangeConfigurationParams"),
            MethodCase.notification("workspace/didChangeWatchedFiles", "clientToServer",
                    "DidChangeWatchedFilesParams"),
            MethodCase.notification("workspace/didChangeWorkspaceFolders", "clientToServer",
                    "DidChangeWorkspaceFoldersParams"),
            MethodCase.notification("$/setTrace", "clientToServer", "SetTraceParams"),
            MethodCase.notification("$/logTrace", "serverToClient", "LogTraceParams"),
            MethodCase.notification("window/logMessage", "serverToClient", "LogMessageParams"),
            MethodCase.notification("window/showMessage", "serverToClient", "ShowMessageParams"),
            MethodCase.request("client/registerCapability", "serverToClient", "RegistrationParams", "null"),
            MethodCase.request("workspace/semanticTokens/refresh", "serverToClient", null, "null"),
            MethodCase.gatedRequest("workspace/foldingRange/refresh", "serverToClient", null, "null"),
            MethodCase.request("workspace/inlayHint/refresh", "serverToClient", null, "null"),
            MethodCase.notification("$/cancelRequest", "both", "CancelParams"),
            MethodCase.notification("textDocument/publishDiagnostics", "serverToClient",
                    "PublishDiagnosticsParams"));

    @Test
    @DisplayName("core methods retain their direction, parameter, result and version gates in both meta models")
    void matchesMethodDeclarations() {
        for (final MetaModel model : List.of(MetaModel.v317(), MetaModel.v318())) {
            for (final MethodCase expected : CASES) {
                final JsonObject declaration = expected.request()
                        ? model.request(expected.method()) : model.notification(expected.method());
                assertAll(model.version() + " " + expected.method(),
                        () -> assertThat(text(declaration, "messageDirection"))
                                .isEqualTo(expected.direction()),
                        () -> assertThat(typeName(declaration.find("params"))).isEqualTo(expected.params()),
                        () -> assertThat(typeName(declaration.find("result"))).isEqualTo(expected.result()),
                        () -> assertThat(isAtMostBaseline(textOrNull(declaration, "since")))
                                .isEqualTo(!expected.gated()));
            }
        }
    }

    @Test
    @DisplayName("VS Code-like preset conforms to the LSP 3.18 ClientCapabilities structure")
    void validatesCapabilityPreset() {
        final JsonObject type = JsonObject.builder()
                .put("kind", "reference")
                .put("name", "ClientCapabilities")
                .build();

        assertThat(MetaModel.v318().check(ClientCapabilityPresets.vscodeLike(), type, "")).isEmpty();
    }

    @Test
    @DisplayName("method lookup rejects null and unknown names")
    void rejectsInvalidLookup() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> MetaModel.v317().request(null))
                        .withMessage("method"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> MetaModel.v317().request("missing/request"))
                        .withMessage("unknown requests method: missing/request"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> MetaModel.v317().notification("missing/notification"))
                        .withMessage("unknown notifications method: missing/notification"));
    }

    /**
     * Reads one required string member.
     *
     * @param object declaration object
     * @param member member name
     * @return exact string value
     */
    @NotNull
    private static String text(@NotNull final JsonObject object, @NotNull final String member) {
        return ((JsonString) object.require(member)).value();
    }

    /**
     * Reads one optional string member.
     *
     * @param object declaration object
     * @param member member name
     * @return exact string value, or {@code null}
     */
    @Nullable
    private static String textOrNull(@NotNull final JsonObject object, @NotNull final String member) {
        final JsonValue value = object.find(member);
        return value instanceof JsonString string ? string.value() : null;
    }

    /**
     * Renders one named type or an ordered union of named item types.
     *
     * @param value type descriptor, or {@code null}
     * @return declared type name, ordered union spelling, or {@code null}
     */
    @Nullable
    private static String typeName(@Nullable final JsonValue value) {
        if (!(value instanceof JsonObject type)) {
            return null;
        }
        final JsonValue name = type.find("name");
        if (name instanceof JsonString string) {
            return string.value();
        }
        final JsonValue kind = type.find("kind");
        if (!(kind instanceof JsonString string)) {
            return null;
        }
        if (string.value().equals("array")) {
            return Objects.requireNonNull(typeName(type.find("element")), "unnamed array element") + "[]";
        }
        final JsonValue items = type.find("items");
        if (!string.value().equals("or") || !(items instanceof JsonArray array)) {
            return null;
        }
        final List<String> names = new ArrayList<>(array.size());
        for (final JsonValue item : array.elements()) {
            names.add(Objects.requireNonNull(typeName(item), "unnamed union item"));
        }
        return String.join(" | ", names);
    }

    /**
     * Checks that an optional method introduction does not exceed LSP 3.17.
     *
     * @param since optional prose-bearing version text
     * @return whether the method is available in the baseline
     */
    private static boolean isAtMostBaseline(@Nullable final String since) {
        if (since == null) {
            return true;
        }
        final int[] version = MetaModel.version(since);
        return version[0] < 3 || version[0] == 3 && version[1] <= 17;
    }

    /**
     * Stores one literal request or notification declaration.
     *
     * @param request whether this is a request
     * @param method protocol method
     * @param direction protocol message direction
     * @param params optional parameter type
     * @param result optional result type
     * @param gated whether the method was introduced after the 3.17 baseline
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record MethodCase(boolean request, @NotNull String method, @NotNull String direction,
                              @Nullable String params, @Nullable String result, boolean gated) {

        /**
         * Rejects missing required declaration text.
         */
        @SuppressWarnings("RequireJavadocComplete")
        private MethodCase {
            Objects.requireNonNull(method, "method");
            Objects.requireNonNull(direction, "direction");
        }

        /**
         * Creates one request declaration.
         *
         * @param method method name
         * @param direction message direction
         * @param params optional parameter type
         * @param result result type
         * @return request case
         */
        @NotNull
        private static MethodCase request(@NotNull final String method, @NotNull final String direction,
                                          @Nullable final String params, @NotNull final String result) {
            return new MethodCase(true, method, direction, params, result, false);
        }

        /**
         * Creates one post-baseline request declaration.
         *
         * @param method method name
         * @param direction message direction
         * @param params optional parameter type
         * @param result result type
         * @return gated request case
         */
        @NotNull
        private static MethodCase gatedRequest(@NotNull final String method, @NotNull final String direction,
                                               @Nullable final String params, @NotNull final String result) {
            return new MethodCase(true, method, direction, params, result, true);
        }

        /**
         * Creates one notification declaration.
         *
         * @param method method name
         * @param direction message direction
         * @param params optional parameter type
         * @return notification case
         */
        @NotNull
        private static MethodCase notification(@NotNull final String method, @NotNull final String direction,
                                               @Nullable final String params) {
            return new MethodCase(false, method, direction, params, null, false);
        }
    }
}
