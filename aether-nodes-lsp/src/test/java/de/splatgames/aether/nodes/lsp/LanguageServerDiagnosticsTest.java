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
package de.splatgames.aether.nodes.lsp;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.json.JsonBoolean;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.lsp.protocol.document.LspContentChange;
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspDiagnostic;
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspPublishDiagnosticsParams;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies diagnostics scheduling, mapping and clearing through an in-memory LSP session.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
class LanguageServerDiagnosticsTest {

    /**
     * Fixture document URI.
     */
    @NotNull
    private static final String URI = "file:///ws/diagnostics.tiny";

    @Test
    @DisplayName("open publishes parse errors and change and close clear them with current versions")
    void publishesAndClearsDocumentDiagnostics() {
        try (LspTestClient client = LspTestClient.start(LanguageServer.builder(LspTestLanguage.features()))) {
            client.initialize(ClientCapabilityPresets.minimal());
            client.open(URI, "tiny", "a !");

            final LspPublishDiagnosticsParams opened = client.awaitDiagnostics(URI);
            client.change(URI, List.of(new LspContentChange(null, "a")));
            final LspPublishDiagnosticsParams changed = client.awaitDiagnostics(URI);
            client.change(URI, List.of(new LspContentChange(null, "!")));
            final LspPublishDiagnosticsParams brokenAgain = client.awaitDiagnostics(URI);
            client.close(URI);
            final LspPublishDiagnosticsParams closed = client.awaitDiagnostics(URI);

            assertAll(
                    () -> assertThat(opened.version()).isEqualTo(1),
                    () -> assertThat(opened.diagnostics()).singleElement().satisfies(diagnostic -> {
                        assertThat(diagnostic.code()).isEqualTo("AN0200");
                        assertThat(diagnostic.severity()).isEqualTo(1);
                        assertThat(diagnostic.range().start().character()).isEqualTo(1);
                        assertThat(diagnostic.range().end().character()).isEqualTo(1);
                    }),
                    () -> assertThat(changed.version()).isEqualTo(2),
                    () -> assertThat(changed.diagnostics()).isEmpty(),
                    () -> assertThat(brokenAgain.version()).isEqualTo(3),
                    () -> assertThat(brokenAgain.diagnostics()).isNotEmpty(),
                    () -> assertThat(closed.version()).isNull(),
                    () -> assertThat(closed.diagnostics()).isEmpty());
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a request about a diverged version brings the messages without a version until the next edit")
    void repeatsDiagnosticsForDivergedVersion() {
        final LanguageServer.Builder server = LanguageServer.builder(LspTestLanguage.features());
        server.request("test/reloaded", JsonCodecs.RAW, JsonCodecs.RAW, (params, context) -> {
            context.documentVersionDiverged(Objects.requireNonNull(context.fileOf(URI)));
            return null;
        });
        try (LspTestClient client = LspTestClient.start(server)) {
            client.initialize(ClientCapabilityPresets.minimal());
            client.open(URI, "tiny", "a !");
            final LspPublishDiagnosticsParams opened = client.awaitDiagnostics(URI);
            client.request("test/reloaded", null);
            final LspPublishDiagnosticsParams repeated = client.awaitDiagnostics(URI);
            client.change(URI, List.of(new LspContentChange(null, "a")));
            final LspPublishDiagnosticsParams changed = client.awaitDiagnostics(URI);
            client.change(URI, List.of(new LspContentChange(null, "b")));
            final LspPublishDiagnosticsParams changedAgain = client.awaitDiagnostics(URI);

            assertAll(
                    () -> assertThat(opened.version()).isEqualTo(1),
                    () -> assertThat(repeated.version()).isNull(),
                    () -> assertThat(repeated.diagnostics()).isEqualTo(opened.diagnostics()).hasSize(1),
                    () -> assertThat(changed.version()).isEqualTo(2),
                    () -> assertThat(changed.diagnostics()).isEmpty(),
                    () -> assertThat(changedAgain.version()).isEqualTo(3),
                    () -> assertThat(changedAgain.diagnostics()).isEmpty());
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("an edit that overtakes the request about a diverged version keeps its version")
    void ignoresDivergedVersionAfterEdit() throws Exception {
        final CountDownLatch started = new CountDownLatch(1);
        final CountDownLatch edited = new CountDownLatch(1);
        final LanguageServer.Builder server = LanguageServer.builder(LspTestLanguage.features());
        server.request("test/reloaded", JsonCodecs.RAW, JsonCodecs.RAW, (params, context) -> {
            started.countDown();
            if (!edited.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("the edit did not arrive");
            }
            context.documentVersionDiverged(Objects.requireNonNull(context.fileOf(URI)));
            return JsonBoolean.TRUE;
        });
        try (LspTestClient client = LspTestClient.start(server)) {
            client.initialize(ClientCapabilityPresets.minimal());
            client.open(URI, "tiny", "a !");
            client.awaitDiagnostics(URI);
            final CompletableFuture<JsonValue> answer = client.send("test/reloaded", null).result();
            assertThat(started.await(10, TimeUnit.SECONDS)).isTrue();
            client.change(URI, List.of(new LspContentChange(null, "a ! !")));
            assertThat(client.awaitDiagnostics(URI).version()).isEqualTo(2);
            edited.countDown();
            assertThat(answer.get(10, TimeUnit.SECONDS)).isEqualTo(JsonBoolean.TRUE);
            assertThat(client.notifications().stream()
                    .filter(notification -> notification.method().equals("textDocument/publishDiagnostics"))
                    .map(notification -> LspPublishDiagnosticsParams.CODEC.decode(
                            Objects.requireNonNull(notification.params(), "diagnostics params")).version()))
                    .containsExactly(1, 2);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("an uncoded provider diagnostic uses the configured source")
    void usesConfiguredDiagnosticSource() {
        final LanguageFeatures features = LanguageFeatures.builder("tiny")
                .syntax(LspTestLanguage.SYNTAX)
                .diagnostics((context, diagnostics) -> diagnostics.emit(
                        Diagnostic.warning(context.unit().span(0, 1), "provider warning")))
                .build();
        try (LspTestClient client = LspTestClient.start(
                LanguageServer.builder(features).diagnosticSource("tiny-custom"))) {
            client.initialize(ClientCapabilityPresets.minimal());
            client.open(URI, "tiny", "a");

            final LspDiagnostic diagnostic = client.awaitDiagnostics(URI).diagnostics().getFirst();

            assertThat(diagnostic.code()).isNull();
            assertThat(diagnostic.source()).isEqualTo("tiny-custom");
            assertThat(diagnostic.message()).isEqualTo("provider warning");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("included-file errors publish at their target and mirror at the include directive")
    void mirrorsAndClearsIncludedFileErrors() {
        final String includedUri = "file:///ws/included.tiny";
        try (LspTestClient client = LspTestClient.start(
                LanguageServer.builder(LspTestLanguage.includeFeatures()))) {
            client.initialize(ClientCapabilityPresets.vscodeLike());
            client.open(URI, "tiny", "include");

            final LspPublishDiagnosticsParams mirrored = client.awaitDiagnostics(URI);
            final LspPublishDiagnosticsParams included = client.awaitDiagnostics(includedUri);

            final String secondUri = "file:///ws/other.tiny";
            client.open(secondUri, "tiny", "include");
            final LspPublishDiagnosticsParams secondMirrored = client.awaitDiagnostics(secondUri);
            client.change(secondUri, List.of(new LspContentChange(null, "a")));
            final LspPublishDiagnosticsParams secondCleared = client.awaitDiagnostics(secondUri);
            final long includedPublications = client.notifications().stream()
                    .filter(notification -> notification.method().equals("textDocument/publishDiagnostics"))
                    .map(notification -> LspPublishDiagnosticsParams.CODEC.decode(
                            Objects.requireNonNull(notification.params(), "diagnostics params")))
                    .filter(params -> params.uri().equals(includedUri))
                    .count();

            client.change(URI, List.of(new LspContentChange(null, "a")));
            final LspPublishDiagnosticsParams rootCleared = client.awaitDiagnostics(URI);
            final LspPublishDiagnosticsParams includedCleared = client.awaitDiagnostics(includedUri);

            assertAll(
                    () -> assertThat(mirrored.version()).isEqualTo(1),
                    () -> assertThat(mirrored.diagnostics()).singleElement().satisfies(diagnostic -> {
                        assertThat(diagnostic.code()).isEqualTo("AN0991");
                        assertThat(diagnostic.message())
                                .isEqualTo("included file file:///ws/included.tiny has 1 error");
                    }),
                    () -> assertThat(included.version()).isNull(),
                    () -> assertThat(included.diagnostics()).singleElement().satisfies(diagnostic -> {
                        assertThat(diagnostic.message()).isEqualTo("included error");
                        assertThat(diagnostic.relatedInformation()).singleElement().satisfies(related ->
                                assertThat(related.message()).isEqualTo("in file included from here"));
                    }),
                    () -> assertThat(secondMirrored.diagnostics()).singleElement()
                            .satisfies(diagnostic -> assertThat(diagnostic.code()).isEqualTo("AN0991")),
                    () -> assertThat(secondCleared.diagnostics()).isEmpty(),
                    () -> assertThat(includedPublications).isOne(),
                    () -> assertThat(rootCleared.version()).isEqualTo(2),
                    () -> assertThat(rootCleared.diagnostics()).isEmpty(),
                    () -> assertThat(includedCleared.version()).isNull(),
                    () -> assertThat(includedCleared.diagnostics()).isEmpty());
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("the per-document limit retains errors and adds AN0990")
    void limitsPublishedDiagnostics() {
        final LanguageFeatures features = LanguageFeatures.builder("tiny")
                .syntax(LspTestLanguage.SYNTAX)
                .diagnostics((context, diagnostics) -> {
                    diagnostics.emit(Diagnostic.error(context.unit().span(0, 1), "first"));
                    diagnostics.emit(Diagnostic.error(context.unit().span(1, 2), "second"));
                    diagnostics.emit(Diagnostic.error(context.unit().span(2, 3), "third"));
                })
                .build();
        try (LspTestClient client = LspTestClient.start(
                LanguageServer.builder(features).maxDiagnosticsPerDocument(2))) {
            client.initialize(ClientCapabilityPresets.minimal());
            client.open(URI, "tiny", "abc");

            final List<LspDiagnostic> diagnostics = client.awaitDiagnostics(URI).diagnostics();

            assertThat(diagnostics).hasSize(3);
            assertThat(diagnostics).extracting(LspDiagnostic::code).contains("AN0990");
            assertThat(diagnostics).extracting(LspDiagnostic::message)
                    .contains("1 more diagnostic not shown in this file (limit 2)", "first", "second");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("provider failures become internal-error AN0950 diagnostics")
    void mapsProviderFailures() {
        final LanguageFeatures features = LanguageFeatures.builder("tiny")
                .syntax(LspTestLanguage.SYNTAX)
                .diagnostics((context, diagnostics) -> {
                    throw new IllegalStateException("provider failed");
                })
                .build();
        try (LspTestClient client = LspTestClient.start(LanguageServer.builder(features))) {
            client.initialize(ClientCapabilityPresets.minimal());
            client.open(URI, "tiny", "a");

            final LspDiagnostic diagnostic = client.awaitDiagnostics(URI).diagnostics().getFirst();

            assertThat(diagnostic.code()).isEqualTo("AN0950");
            assertThat(diagnostic.severity()).isEqualTo(1);
            assertThat(diagnostic.message()).startsWith("internal error: ");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("secondary labels use related information when supported and appended locations otherwise")
    void negotiatesRelatedInformation() {
        final LanguageFeatures features = LanguageFeatures.builder("tiny")
                .syntax(LspTestLanguage.SYNTAX)
                .diagnostics((context, diagnostics) -> diagnostics.emit(Diagnostic.builder(
                                Severity.WARNING, Message.text("warning"))
                        .label(Label.primary(context.unit().span(0, 1)))
                        .label(Label.secondary(context.unit().span(1, 2), "secondary"))
                        .build()))
                .build();
        try (LspTestClient client = LspTestClient.start(LanguageServer.builder(features))) {
            client.initialize(ClientCapabilityPresets.vscodeLike());
            client.open(URI, "tiny", "ab");

            final LspDiagnostic diagnostic = client.awaitDiagnostics(URI).diagnostics().getFirst();

            assertThat(diagnostic.relatedInformation()).singleElement()
                    .satisfies(related -> assertThat(related.message()).isEqualTo("secondary"));
            assertThat(client.shutdownAndExit()).isZero();
        }

        try (LspTestClient client = LspTestClient.start(LanguageServer.builder(features))) {
            client.initialize(ClientCapabilityPresets.minimal());
            client.open(URI, "tiny", "ab");

            final LspDiagnostic diagnostic = client.awaitDiagnostics(URI).diagnostics().getFirst();

            assertThat(diagnostic.relatedInformation()).isEmpty();
            assertThat(diagnostic.message()).isEqualTo("warning\nfile:///ws/diagnostics.tiny:1:2: secondary");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }
}
