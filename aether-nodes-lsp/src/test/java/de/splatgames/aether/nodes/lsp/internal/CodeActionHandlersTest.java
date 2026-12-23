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

import de.splatgames.aether.nodes.ide.AnalysisHost;
import de.splatgames.aether.nodes.ide.FileLoader;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.lsp.ClientCapabilities;
import de.splatgames.aether.nodes.lsp.LspRequestContext;
import de.splatgames.aether.nodes.lsp.LspTestLanguage;
import de.splatgames.aether.nodes.lsp.protocol.action.LspCodeAction;
import de.splatgames.aether.nodes.lsp.protocol.action.LspCodeActionParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspDidCloseParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspDidOpenParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentItem;
import de.splatgames.aether.nodes.query.CancelReason;
import de.splatgames.aether.nodes.query.QueryCancelledException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies that no code action leaves the server for a text that is gone.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class CodeActionHandlersTest {

    /**
     * Fixture document.
     */
    @NotNull
    private static final String URI = "file:///ws/a.tiny";

    /**
     * Client that takes edits without a version, so that it cannot notice an old one.
     */
    @NotNull
    private static final ClientCapabilities PLAIN = capabilities("");

    /**
     * The same client with edits that are computed when the user picks an action.
     */
    @NotNull
    private static final ClientCapabilities RESOLVING = capabilities(
            "\"dataSupport\":true,\"resolveSupport\":{\"properties\":[\"edit\"]},");

    @ParameterizedTest(name = "the document closes: {0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("a document that changes or closes while the edits are converted ends both requests")
    void endsRequestAfterLateChange(final boolean closes) {
        try (AnalysisHost host = AnalysisHost.builder(LspTestLanguage.codeActionFeatures()).build()) {
            final DocumentStore documents = new DocumentStore((code, args) -> {
            });
            open(host, documents, "a+");
            final CodeActionHandlers handlers = new CodeActionHandlers(
                    List::of, new ClosedFileCheck(
                            new RecordingLoader(FileLoader.none()), host::revision, paths -> { }), failure -> { });
            final LspCodeActionParams params = LspCodeActionParams.CODEC.decode(Json.parse("""
                    {"textDocument":{"uri":"%s"},"range":{"start":{"line":0,"character":0},
                    "end":{"line":0,"character":2}},"context":{"diagnostics":[]}}""".formatted(URI)));
            final Runnable change = () -> {
                if (closes && documents.openCount() > 0) {
                    host.apply(Objects.requireNonNull(documents.close(
                            new LspDidCloseParams(new LspTextDocumentIdentifier(URI)))));
                } else if (!closes) {
                    open(host, documents, "longer a+");
                }
            };

            assertThat(handlers.codeActions(params, scope(host, documents, PLAIN))).isNotEmpty();
            assertOutdated(handlers, params, new ChangingContext(scope(host, documents, PLAIN), change));

            open(host, documents, "a+");
            final RequestScope current = scope(host, documents, RESOLVING);
            final JsonObject late = handlers.codeActions(params, current).stream()
                    .filter(action -> action.edit() == null)
                    .map(action -> (JsonObject) LspCodeAction.CODEC.encode(action))
                    .findFirst().orElseThrow();
            assertThat(handlers.resolve(late, current).has("edit")).isTrue();
            assertThatThrownBy(() -> handlers.resolve(late, new ChangingContext(current, change)))
                    .isInstanceOfSatisfying(QueryCancelledException.class, failure ->
                            assertThat(failure.reason()).isEqualTo(CancelReason.NEW_REVISION));
        }
    }

    /**
     * Requires the request for actions to end because a document changed.
     *
     * @param handlers handlers under test
     * @param params request parameters
     * @param context captured request
     */
    private static void assertOutdated(@NotNull final CodeActionHandlers handlers,
                                       @NotNull final LspCodeActionParams params,
                                       @NotNull final LspRequestContext context) {
        assertThatThrownBy(() -> handlers.codeActions(params, context))
                .isInstanceOfSatisfying(QueryCancelledException.class, failure ->
                        assertThat(failure.reason()).isEqualTo(CancelReason.NEW_REVISION));
    }

    /**
     * Opens the document or replaces its text.
     *
     * @param host analysis host
     * @param documents open documents
     * @param text the new text
     */
    private static void open(@NotNull final AnalysisHost host, @NotNull final DocumentStore documents,
                             @NotNull final String text) {
        host.apply(Objects.requireNonNull(documents.open(
                new LspDidOpenParams(new LspTextDocumentItem(URI, "tiny", 1, text)))));
    }

    /**
     * Captures a request.
     *
     * @param host analysis host
     * @param documents open documents
     * @param client abilities of the client
     * @return the request
     */
    @NotNull
    private static RequestScope scope(@NotNull final AnalysisHost host, @NotNull final DocumentStore documents,
                                      @NotNull final ClientCapabilities client) {
        return new RequestScope(host.snapshot(), client, new ClientChannel(new LifecycleGate()), documents, List.of());
    }

    /**
     * Creates a client that reads action literals.
     *
     * @param more further members of its code action abilities, each with a comma behind it
     * @return the abilities
     */
    @NotNull
    private static ClientCapabilities capabilities(@NotNull final String more) {
        return ClientCapabilities.of((JsonObject) Json.parse("{\"textDocument\":{\"codeAction\":{" + more
                + "\"codeActionLiteralSupport\":{\"codeActionKind\":{\"valueSet\":[\"\"]}}}}}"));
    }
}
