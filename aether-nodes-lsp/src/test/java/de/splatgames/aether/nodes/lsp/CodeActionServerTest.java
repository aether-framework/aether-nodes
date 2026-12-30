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
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.LoadedFile;
import de.splatgames.aether.nodes.ide.ParsedFile;
import de.splatgames.aether.nodes.ide.SyntaxProvider;
import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.WorkspaceEdit;
import de.splatgames.aether.nodes.ide.assist.CodeAction;
import de.splatgames.aether.nodes.ide.assist.CodeActionKind;
import de.splatgames.aether.nodes.ide.assist.CodeActionProvider;
import de.splatgames.aether.nodes.ide.assist.CodeActionRequest;
import de.splatgames.aether.nodes.ide.assist.QuickFix;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.rpc.RpcResponse;
import de.splatgames.aether.nodes.json.rpc.endpoint.OutgoingRequest;
import de.splatgames.aether.nodes.lsp.protocol.action.LspCodeAction;
import de.splatgames.aether.nodes.lsp.protocol.action.LspTextDocumentEdit;
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspDiagnostic;
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspPublishDiagnosticsParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspContentChange;
import de.splatgames.aether.nodes.lsp.protocol.formatting.LspTextEdit;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies code actions and their late edits through in-memory language-server sessions.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
class CodeActionServerTest {

    /**
     * Primary document.
     */
    @NotNull
    private static final String URI = "file:///ws/a.tiny";

    /**
     * Second document.
     */
    @NotNull
    private static final String OTHER_URI = "file:///ws/b.tiny";

    /**
     * Client that reads action literals and nothing else.
     */
    @NotNull
    private static final JsonObject LITERALS_ONLY = object("""
            {"textDocument":{"codeAction":{"codeActionLiteralSupport":{"codeActionKind":{"valueSet":[""]}}}}}""");

    /**
     * Context without diagnostics and filter.
     */
    @NotNull
    private static final String PLAIN = "{\"diagnostics\":[]}";

    @Test
    @DisplayName("a capable client gets preferred marks, versions, its own diagnostics and data for late edits")
    void answersCapableClient() {
        try (LspTestClient client = start(LspTestLanguage.codeActionFeatures(), ClientCapabilityPresets.vscodeLike())) {
            client.open(URI, "tiny", "a+b+");
            final JsonObject published = (JsonObject) LspPublishDiagnosticsParams.CODEC.encode(
                    client.awaitDiagnostics(URI));
            final JsonArray shown = (JsonArray) published.require("diagnostics");
            assertThat(shown.elements()).hasSize(2);

            final List<JsonValue> actions = ((JsonArray) client.request("textDocument/codeAction",
                    params(URI, "0,2,0,2", "{\"diagnostics\":" + Json.write(shown) + "}"))).elements();

            assertThat(actions).hasSize(3);
            assertThat(Json.write(actions.get(0))).isEqualTo("""
                    {"title":"remove the plus","kind":"quickfix","diagnostics":[%s],"isPreferred":true,\
                    "edit":{"documentChanges":[{"textDocument":{"uri":"file:///ws/a.tiny","version":1},\
                    "edits":[{"range":{"start":{"line":0,"character":1},"end":{"line":0,"character":2}},\
                    "newText":""}]}]}}""".formatted(Json.write(shown.elements().getFirst())));
            assertThat(Json.write(actions.get(1))).isEqualTo("""
                    {"title":"Shout","kind":"refactor.rewrite",\
                    "edit":{"documentChanges":[{"textDocument":{"uri":"file:///ws/a.tiny","version":1},\
                    "edits":[{"range":{"start":{"line":0,"character":0},"end":{"line":0,"character":4}},\
                    "newText":"A+B+."}]}]}}""");
            assertThat(Json.write(actions.get(2)).replaceFirst("\"revision\":\\d+", "\"revision\":N")
                    .replaceFirst("\"session\":\"[0-9a-f-]{36}\"", "\"session\":\"S\"")).isEqualTo("""
                    {"title":"Measure","kind":"refactor.measure",\
                    "data":{"an":1,"uri":"file:///ws/a.tiny","data":"length","session":"S","revision":N}}""");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a client with literals only gets edits by URI, no preferred mark and no late edit")
    void answersPlainClient() {
        try (LspTestClient client = start(LspTestLanguage.codeActionFeatures(), LITERALS_ONLY)) {
            client.open(URI, "tiny", "a+b+");

            final List<LspCodeAction> actions = ask(client, URI, "0,2,0,2", "");

            assertThat(actions).extracting(LspCodeAction::title).containsExactly("remove the plus", "Shout", "Measure");
            assertThat(actions).allSatisfy(action -> {
                assertThat(action.isPreferred()).isNull();
                assertThat(action.data()).isNull();
                assertThat(action.edit().documentChanges()).isNull();
                assertThat(action.edit().changes()).containsOnlyKeys(URI);
            });
            assertThat(applied("a+b+", actions.getLast().edit().changes().get(URI))).isEqualTo("length=4;a+b+");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a client that knows no action literals sees no capability and gets no actions")
    void ignoresClientWithoutLiterals() {
        try (LspTestClient client = LspTestClient.start(
                LanguageServer.builder(LspTestLanguage.codeActionFeatures()))) {
            final JsonObject result = client.initialize(ClientCapabilityPresets.minimal());
            client.open(URI, "tiny", "a+b+");

            assertThat(((JsonObject) result.require("capabilities")).has("codeActionProvider")).isFalse();
            assertThat(ask(client, URI, "0,2,0,2", "")).isEmpty();
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("fixes reach the editor of a language that registered nothing about them, none of them marked")
    void offersFixesWithoutRegistration() {
        final LanguageFeatures features = LanguageFeatures.builder("tiny").syntax(LspTestLanguage.SYNTAX)
                .diagnostics(LspTestLanguage::reportPlusSigns).build();
        try (LspTestClient client = LspTestClient.start(LanguageServer.builder(features))) {
            final JsonObject result = client.initialize(ClientCapabilityPresets.vscodeLike());
            client.open(URI, "tiny", "a+b+");

            assertThat(Json.write(((JsonObject) result.require("capabilities")).require("codeActionProvider")))
                    .isEqualTo("{\"codeActionKinds\":[\"quickfix\"],\"resolveProvider\":false}");
            assertThat(ask(client, URI, "0,0,0,4", "")).hasSize(2)
                    .allSatisfy(action -> assertThat(action.isPreferred()).isNull());
            assertThat(ask(client, URI, "0,0,0,4", ",\"only\":[\"source.fixAll\"]")).isEmpty();
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("the filter, the trigger and a turned range are read leniently")
    void readsRequestLeniently() {
        final AtomicReference<CodeActionRequest> seen = new AtomicReference<>();
        final LanguageFeatures features = features((context, request, diagnostics) -> {
            seen.set(request);
            return List.of();
        });
        try (LspTestClient client = start(features, ClientCapabilityPresets.vscodeLike())) {
            client.open(URI, "tiny", "a+b+");
            final String plus = "remove the plus";
            final String all = "Apply all safe fixes";

            assertThat(titles(client, "0,2,0,2", "")).containsExactly(plus);
            assertThat(seen.get().trigger()).isEqualTo(CodeActionRequest.Trigger.INVOKED);
            assertThat(titles(client, "0,2,0,2", ",\"only\":[]")).containsExactly(plus);
            assertThat(titles(client, "0,2,0,2", ",\"only\":[\"\"]")).as("the empty kind contains all kinds")
                    .containsExactly(plus);
            assertThat(titles(client, "0,2,0,2", ",\"only\":[\"quickfix\",\"not a kind\"],\"triggerKind\":2"))
                    .containsExactly(plus);
            assertThat(seen.get().trigger()).isEqualTo(CodeActionRequest.Trigger.AUTOMATIC);
            assertThat(seen.get().only()).containsExactly(CodeActionKind.QUICK_FIX);
            assertThat(titles(client, "0,2,0,2", ",\"only\":[\"source\"],\"triggerKind\":77")).containsExactly(all);
            assertThat(seen.get().trigger()).isEqualTo(CodeActionRequest.Trigger.INVOKED);
            assertThat(titles(client, "0,2,0,2", ",\"only\":[\"unknown.kind\"]")).isEmpty();
            assertThat(titles(client, "0,2,0,2", ",\"only\":[\"not a kind\"]"))
                    .as("a filter that names nothing is no missing filter").isEmpty();
            assertThat(titles(client, "0,4,0,1", "")).containsExactly(plus, plus);
            assertThat(seen.get().range()).isEqualTo(TextRange.of(1, 4));
            assertThat(titles(client, "7,0,9,9", "")).as("behind the text, so behind the last plus")
                    .containsExactly(plus);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("unknown and closed documents have no actions, broken parameters are errors, and the server lives on")
    void answersUnusableDocuments() {
        try (LspTestClient client = start(LspTestLanguage.codeActionFeatures(), ClientCapabilityPresets.vscodeLike())) {
            assertThat(ask(client, URI, "0,0,0,0", "")).isEmpty();
            client.open(URI, "tiny", "a+b+");
            client.close(URI);
            assertThat(ask(client, URI, "0,0,0,0", "")).isEmpty();
            assertThat(client.requestRaw("textDocument/codeAction", params("file:///a b", "0,0,0,0", PLAIN))
                    .error().code()).isEqualTo(-32602);
            assertThat(client.requestRaw("textDocument/codeAction", JsonObject.empty()).error().code())
                    .isEqualTo(-32602);
            assertThat(client.requestRaw("codeAction/resolve", JsonArray.empty()).error().code()).isEqualTo(-32602);

            client.open(URI, "tiny", "+");
            assertThat(ask(client, URI, "0,0,0,0", "")).hasSize(3);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("diagnostics of the client decorate the answer and never decide it")
    void ignoresStaleDiagnosticsOfClient() {
        try (LspTestClient client = start(LspTestLanguage.codeActionFeatures(), ClientCapabilityPresets.vscodeLike())) {
            client.open(URI, "tiny", "a+bcd");
            final String range = "\"range\":{\"start\":{\"line\":0,\"character\":1},"
                    + "\"end\":{\"line\":0,\"character\":2}}";
            final String elsewhere = "{\"range\":{\"start\":{\"line\":0,\"character\":4},"
                    + "\"end\":{\"line\":0,\"character\":5}},\"message\":\"stray plus\"}";
            final String marked = "{" + range + ",\"message\":\"stray plus\\nnote: more\",\"own\":{\"x\":1}}";
            final String markup = "{" + range + ",\"message\":{\"kind\":\"markdown\",\"value\":\"stray plus\"}}";
            final String otherCode = "{" + range + ",\"message\":\"stray plus\",\"code\":7}";
            final String otherText = "{" + range + ",\"message\":\"something else\"}";
            final String unreadable = "{\"range\":4},{" + range + "},{" + range + ",\"message\":1}";
            final String onlyFixes = "],\"only\":[\"quickfix\"]}";

            final JsonArray answer = (JsonArray) client.request("textDocument/codeAction", params(URI, "0,1,0,1",
                    "{\"diagnostics\":[" + String.join(",", elsewhere, marked, otherCode, markup, otherText, unreadable)
                            + onlyFixes));

            assertThat(answer.elements()).singleElement().satisfies(action -> assertThat(Json.write(
                    ((JsonObject) action).require("diagnostics"))).isEqualTo("[" + marked + "," + markup + "]"));
            assertThat(client.request("textDocument/codeAction", params(URI, "0,4,0,4",
                    "{\"diagnostics\":[" + elsewhere + onlyFixes))).isEqualTo(JsonArray.empty());
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a fix of an included file is offered in the included document, checked through its includer only")
    void includedFile() {
        final String included = "file:///ws/included.tiny";
        final SyntaxProvider syntax = (text, sources, unit, diagnostics, cancellation) -> {
            if (text.asString().startsWith("include")) {
                final VfsPath path = VfsPath.of(included);
                final SourceUnit part = sources.addIncluded(
                        unit.span(0, 7), SourceText.of(path.value(), "x+y"), path.resource());
                diagnostics.emit(LspTestLanguage.plusSign(part, 1));
            }
            return new ParsedFile(text, LspTestLanguage.LANGUAGE.parse(unit, diagnostics, cancellation));
        };
        final LanguageFeatures features = LanguageFeatures.builder("tiny").syntax(syntax).build();
        try (LspTestClient client = start(features, ClientCapabilityPresets.vscodeLike())) {
            client.open(included, "tiny", "x+y");
            assertThat(ask(client, included, "0,1,0,1", "")).as("nobody includes it").isEmpty();

            client.open(URI, "tiny", "include");
            assertThat(client.awaitDiagnostics(included).diagnostics()).hasSize(1);

            assertThat(ask(client, included, "0,1,0,1", "")).singleElement().satisfies(action ->
                    assertThat(action.edit().documentChanges()).singleElement().satisfies(edit -> {
                        assertThat(edit.textDocument().uri()).isEqualTo(included);
                        assertThat(edit.textDocument().version()).isEqualTo(1);
                        assertThat(applied("x+y", edit.edits())).isEqualTo("xy");
                    }));

            client.change(included, List.of(new LspContentChange(null, "xx+y")));
            assertThat(ask(client, included, "0,0,0,4", ""))
                    .as("the includer read another text, so its fix fits nowhere").isEmpty();
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a provider sees a problem of a shared include once for each set of fixes of its including files")
    void keepsDifferentFixesOfSharedInclude() {
        final VfsPath shared = VfsPath.of("file:///ws/shared.tiny");
        final Map<String, String> replacements = Map.of("file:///ws/r1.tiny", "host", "file:///ws/r2.tiny", "port",
                "file:///ws/r3.tiny", "host");
        final AtomicReference<List<String>> seen = new AtomicReference<>();
        final LanguageFeatures features = LanguageFeatures.builder("tiny").syntax(LspTestLanguage.SYNTAX)
                .diagnostics((context, diagnostics) -> {
                    final String replacement = replacements.get(context.path().value());
                    if (replacement != null) {
                        final SourceUnit part = context.unit().map().addIncluded(context.unit().span(0, 1),
                                SourceText.of(shared.value(), "hst = 1"), shared.resource());
                        diagnostics.emit(Diagnostic.warning(part.span(0, 3), "unknown key").withSuggestions(List.of(
                                Suggestion.replace(part.span(0, 3), replacement, "use a known key"))));
                        diagnostics.emit(Diagnostic.warning(part.span(6, 7), context.path().fileName()));
                    }
                })
                .codeActions((context, request, diagnostics) -> {
                    seen.set(diagnostics.stream().map(diagnostic -> diagnostic.diagnostic().suggestions().getFirst()
                            .edits().getFirst().replacement()).toList());
                    return List.of();
                }, Set.of())
                .build();
        try (LspTestClient client = start(features, ClientCapabilityPresets.vscodeLike())) {
            client.open(shared.value(), "tiny", "hst = 1");
            replacements.keySet().forEach(root -> client.open(root, "tiny", "i"));
            Set<String> published;
            do {
                published = client.awaitDiagnostics(shared.value()).diagnostics().stream()
                        .map(LspDiagnostic::message).collect(Collectors.toSet());
            } while (!published.containsAll(Set.of("r1.tiny", "r2.tiny", "r3.tiny")));

            assertThat(ask(client, shared.value(), "0,0,0,0", "")).as("both fixes are offered").hasSize(2);

            assertThat(seen.get()).containsExactly("host", "port");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("an edit of two files names both, with the version null for the one that is not open")
    void editsTwoFiles() {
        final VfsPath disk = VfsPath.of(OTHER_URI);
        final LanguageFeatures features = features((context, request, diagnostics) -> List.of(CodeAction.of(
                "both", CodeActionKind.REFACTOR, WorkspaceEdit.builder()
                        .replace(context.file(), TextRange.of(0, 1), "A")
                        .replace(Objects.requireNonNull(context.analysis().fileId(disk)), TextRange.of(0, 1), "D")
                        .build())));
        final LanguageServer.Builder server = LanguageServer.builder(features).fileLoader((path, cancellation) ->
                path.equals(disk) ? new LoadedFile(SourceText.of(path.value(), "disk"), List.of()) : null);
        try (LspTestClient client = LspTestClient.start(server)) {
            client.initialize(ClientCapabilityPresets.vscodeLike());
            client.open(OTHER_URI, "tiny", "disk");
            client.close(OTHER_URI);
            client.open(URI, "tiny", "a");

            assertThat(ask(client, URI, "0,0,0,0", "")).singleElement().satisfies(action ->
                    assertThat(action.edit().documentChanges())
                            .extracting(edit -> edit.textDocument().uri() + "@" + edit.textDocument().version())
                            .containsExactly(URI + "@1", OTHER_URI + "@null"));
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("fix-all leaves out only the fix that would split a line break or an emoji")
    void fixAllLeavesOutSplittingFixes() {
        final LanguageFeatures features = LanguageFeatures.builder("tiny").syntax(LspTestLanguage.SYNTAX)
                .diagnostics((context, diagnostics) -> {
                    LspTestLanguage.reportPlusSigns(context, diagnostics);
                    final String text = context.text().asString();
                    diagnostics.emit(LspTestLanguage.plusSign(context.unit(), text.indexOf('\r')));
                    diagnostics.emit(LspTestLanguage.plusSign(context.unit(), text.indexOf('\uDE00')));
                })
                .quickFixes((context, diagnostic, suggestion) -> QuickFix.of(suggestion).withFixAll(true))
                .build();
        try (LspTestClient client = start(features, ClientCapabilityPresets.vscodeLike())) {
            client.open(URI, "tiny", "a+b\r\nc+d\uD83D\uDE00");

            assertThat(ask(client, URI, "0,0,1,5", "")).hasSize(2);
            assertThat(ask(client, URI, "0,0,0,0", ",\"only\":[\"source.fixAll\"]")).singleElement().satisfies(action ->
                    assertThat(action.edit().documentChanges().getFirst().edits())
                            .extracting(edit -> edit.range().start().line() + ":" + edit.range().start().character())
                            .containsExactly("0:1", "1:1"));
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("without a late resolve, a failed edit is dropped and reported, a missing one only dropped")
    void dropsActionWithoutEdit() throws Exception {
        final AtomicBoolean waits = new AtomicBoolean();
        final CountDownLatch entered = new CountDownLatch(1);
        final LanguageFeatures features = features(new CodeActionProvider() {

            @NotNull
            @Override
            public List<CodeAction> actions(@NotNull final FeatureContext context,
                                            @NotNull final CodeActionRequest request,
                                            @NotNull final List<FileDiagnostic> diagnostics) {
                return List.of(CodeAction.lazy("none", CodeActionKind.REFACTOR, "none"),
                        CodeAction.lazy("fails", CodeActionKind.REFACTOR, "fails"),
                        CodeAction.lazy("works", CodeActionKind.REFACTOR, "works").withPreferred(true)
                                .withSolved(diagnostics));
            }

            @Nullable
            @Override
            public WorkspaceEdit resolve(@NotNull final FeatureContext context, @NotNull final String data) {
                if (waits.get()) {
                    entered.countDown();
                    throw waitForCancellation(context);
                }
                return switch (data) {
                    case "none" -> null;
                    case "fails" -> throw new IllegalStateException("provider broke");
                    default -> WorkspaceEdit.of(context.file(),
                            List.of(new TextReplacement(TextRange.of(0, 0), "x")));
                };
            }
        });
        try (LspTestClient client = start(features, LITERALS_ONLY)) {
            client.open(URI, "tiny", "a+");

            assertThat(titles(client, "0,1,0,1", "")).containsExactly("remove the plus", "works");
            assertThat(client.notifications().stream()
                    .filter(notification -> notification.method().equals("window/logMessage"))
                    .map(notification -> Json.write(Objects.requireNonNull(notification.params())))
                    .filter(message -> message.contains("AN0975"))).singleElement()
                    .satisfies(message -> assertThat(message).contains("textDocument/codeAction", "provider broke"));

            waits.set(true);
            final OutgoingRequest request = client.send("textDocument/codeAction", params(URI, "0,1,0,1", PLAIN));
            assertThat(entered.await(30, TimeUnit.SECONDS)).isTrue();
            request.cancel();
            assertThat(request.finalResponse().get(60, TimeUnit.SECONDS).error().code())
                    .as("cancellation is no failure of one action").isEqualTo(-32800);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("while the user types, every answer carries the version of the text its edits fit")
    void versionBelongsToText() throws Exception {
        try (LspTestClient client = start(LspTestLanguage.codeActionFeatures(), ClientCapabilityPresets.vscodeLike())) {
            final List<String> texts = new ArrayList<>(List.of("", "+"));
            client.open(URI, "tiny", "+");
            final List<OutgoingRequest> requests = new ArrayList<>();
            for (int version = 2; version <= 400; version++) {
                final String text = "ab ".repeat(version % 11) + '+' + version;
                texts.add(text);
                client.change(URI, List.of(new LspContentChange(null, text)));
                requests.add(client.send("textDocument/codeAction",
                        params(URI, "0,0,0,99", "{\"diagnostics\":[],\"only\":[\"quickfix\"]}")));
            }

            int answers = 0;
            for (final OutgoingRequest request : requests) {
                final RpcResponse response = request.finalResponse().get(60, TimeUnit.SECONDS);
                if (response.error() != null) {
                    assertThat(response.error().code()).isEqualTo(-32801);
                    continue;
                }
                answers++;
                assertThat(actions(Objects.requireNonNull(response.result()))).singleElement().satisfies(action -> {
                    final LspTextDocumentEdit edit = action.edit().documentChanges().getFirst();
                    final String text = texts.get(edit.textDocument().version());
                    assertThat(applied(text, edit.edits())).isEqualTo(text.replace("+", ""));
                });
            }
            assertThat(answers).as("nothing changes after the last request, so it is answered").isPositive();
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a picked action gets its edit in the revision that offered it, and every other member back")
    void resolve() {
        try (LspTestClient client = start(LspTestLanguage.codeActionFeatures(), ClientCapabilityPresets.vscodeLike())) {
            client.open(URI, "tiny", "abc");
            final JsonValue data = measure(client).require("data");
            final JsonObject sent = JsonObject.builder()
                    .put("title", "Measure").put("own", 5).put("data", data).build();

            assertThat(Json.write(client.request("codeAction/resolve", sent))).isEqualTo("""
                    {"title":"Measure","own":5,"data":%s,\
                    "edit":{"documentChanges":[{"textDocument":{"uri":"file:///ws/a.tiny","version":1},\
                    "edits":[{"range":{"start":{"line":0,"character":0},"end":{"line":0,"character":0}},\
                    "newText":"length=3;"}]}]}}""".formatted(Json.write(data)));
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a picked action that has nothing to change comes back unchanged and is no failure")
    void resolvesNothing() {
        final LanguageFeatures features = features((context, request, diagnostics) ->
                List.of(CodeAction.lazy("Nothing", CodeActionKind.REFACTOR, "none")));
        try (LspTestClient client = start(features, ClientCapabilityPresets.vscodeLike())) {
            client.open(URI, "tiny", "ab");
            final JsonObject offered = (JsonObject) ((JsonArray) client.request(
                    "textDocument/codeAction", params(URI, "0,0,0,0", PLAIN))).elements().getFirst();

            assertThat(client.request("codeAction/resolve", offered)).isEqualTo(offered);
            assertThat(client.notifications()).noneMatch(notification ->
                    notification.method().equals("window/logMessage"));
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("an action of an older or later revision is refused without asking the provider")
    void refusesOtherRevisions() {
        final AtomicInteger resolved = new AtomicInteger();
        final LanguageFeatures features = features(new LateProvider(context -> {
            resolved.incrementAndGet();
            return WorkspaceEdit.of(context.file(), List.of(new TextReplacement(TextRange.of(0, 0), "x")));
        }));
        try (LspTestClient client = start(features, ClientCapabilityPresets.vscodeLike())) {
            client.open(URI, "tiny", "abc");
            final JsonObject first = measure(client);
            assertThat(((JsonObject) client.request("codeAction/resolve", first)).has("edit")).isTrue();
            assertThat(resolved).hasValue(1);

            client.open(OTHER_URI, "tiny", "an unrelated file");
            assertRefused(client, first);
            final JsonObject second = measure(client);
            client.change(URI, List.of(new LspContentChange(null, "abcd")));
            assertRefused(client, second);
            client.change(URI, List.of(new LspContentChange(null, "abc")));
            assertRefused(client, second);
            client.close(URI);
            client.open(URI, "tiny", "abc");
            assertRefused(client, second);

            final JsonObject third = measure(client);
            assertRefused(client, late(third, URI, revision(third) + 1_000, "x"));
            assertThat(resolved).hasValue(1);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("an action of another server process is refused although its revision exists here too")
    void refusesActionsOfOtherSession() {
        final JsonObject offered;
        try (LspTestClient client = start(LspTestLanguage.codeActionFeatures(), ClientCapabilityPresets.vscodeLike())) {
            client.open(URI, "tiny", "foo bar");
            offered = measure(client);
            assertThat(client.shutdownAndExit()).isZero();
        }
        try (LspTestClient client = start(LspTestLanguage.codeActionFeatures(), ClientCapabilityPresets.vscodeLike())) {
            client.open(URI, "tiny", "precious");
            assertThat(revision(measure(client))).isEqualTo(revision(offered));

            assertRefused(client, offered);
            assertThat(((JsonObject) client.request("codeAction/resolve", measure(client))).has("edit")).isTrue();
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("foreign, broken and finished actions come back unchanged")
    void returnsForeignActions() {
        try (LspTestClient client = start(LspTestLanguage.codeActionFeatures(), ClientCapabilityPresets.vscodeLike())) {
            client.open(URI, "tiny", "abc");
            final JsonObject offered = measure(client);
            final long revision = revision(offered);

            for (final String action : List.of(
                    "{}",
                    "{\"title\":\"a\"}",
                    "{\"title\":\"a\",\"data\":null}",
                    "{\"title\":\"a\",\"data\":5}",
                    "{\"data\":{\"session\":\"s\",\"uri\":\"file:///ws/a.tiny\",\"revision\":1,\"data\":\"x\"}}",
                    "{\"data\":{\"session\":\"s\",\"an\":2,\"uri\":\"file:///a\",\"revision\":1,\"data\":\"x\"}}",
                    "{\"data\":{\"session\":\"s\",\"an\":1,\"uri\":\"file:///a\",\"revision\":1.5,\"data\":\"x\"}}",
                    "{\"data\":{\"session\":\"s\",\"an\":1,\"uri\":7,\"revision\":1,\"data\":\"x\"}}",
                    "{\"data\":{\"an\":1,\"uri\":\"file:///ws/a.tiny\",\"revision\":1,\"data\":\"x\"}}",
                    Json.write(late(offered, URI, revision, "x".repeat(4_097))),
                    Json.write(late(offered, "file:///ws/unknown.tiny", revision, "x")),
                    "{\"edit\":{\"changes\":{}},\"data\":" + Json.write(offered.require("data")) + "}")) {
                assertThat(client.request("codeAction/resolve", Json.parse(action))).isEqualTo(Json.parse(action));
            }
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a change that arrives while an edit is computed refuses the action")
    void refusesChangeWhileResolving() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final LanguageFeatures features = features(new LateProvider(context -> {
            entered.countDown();
            throw waitForCancellation(context);
        }));
        try (LspTestClient client = start(features, ClientCapabilityPresets.vscodeLike())) {
            client.open(URI, "tiny", "abc");
            final OutgoingRequest request = client.send("codeAction/resolve", measure(client));
            assertThat(entered.await(30, TimeUnit.SECONDS)).isTrue();

            client.change(URI, List.of(new LspContentChange(null, "abcd")));

            assertThat(request.finalResponse().get(60, TimeUnit.SECONDS).error().code()).isEqualTo(-32801);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @ParameterizedTest(name = "in the policy: {0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("client, new revision and end of the connection each stop a running policy and provider")
    void stopsRunningCallbacks(final boolean inPolicy) throws Exception {
        final Waiting waiting = new Waiting(inPolicy);
        try (LspTestClient client = start(waiting.features(), ClientCapabilityPresets.vscodeLike())) {
            client.open(URI, "tiny", "a+");
            final OutgoingRequest cancelled = waiting.send(client);
            cancelled.cancel();
            assertThat(cancelled.finalResponse().get(60, TimeUnit.SECONDS).error().code()).isEqualTo(-32800);

            final OutgoingRequest outdated = waiting.send(client);
            client.change(URI, List.of(new LspContentChange(null, "ab+")));
            assertThat(outdated.finalResponse().get(60, TimeUnit.SECONDS).error().code()).isEqualTo(-32801);

            waiting.active.set(false);
            assertThat(titles(client, "0,2,0,2", "")).as("the next request works").containsExactly("remove the plus");
            waiting.active.set(true);
            waiting.send(client);
        }
        assertThat(waiting.stopped.await(30, TimeUnit.SECONDS)).as("all three calls saw their end").isTrue();
    }

    @ParameterizedTest(name = "in the policy: {0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("the deadline stops a running policy and provider, and the next request works")
    void obeysDeadline(final boolean inPolicy) {
        final Waiting waiting = new Waiting(inPolicy);
        final LanguageServer.Builder server = LanguageServer.builder(waiting.features())
                .requestDeadline(Duration.ofSeconds(2));
        try (LspTestClient client = LspTestClient.start(server)) {
            client.initialize(ClientCapabilityPresets.vscodeLike());
            client.open(URI, "tiny", "a+");

            assertThat(client.requestRaw("textDocument/codeAction", params(URI, "0,1,0,1", PLAIN)).error().code())
                    .isEqualTo(-32803);
            waiting.active.set(false);
            assertThat(titles(client, "0,1,0,1", "")).containsExactly("remove the plus");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    @Test
    @DisplayName("a failing provider is an internal error, and the next request works")
    void survivesFailingProvider() {
        final AtomicBoolean fails = new AtomicBoolean(true);
        final LanguageFeatures features = features((context, request, diagnostics) -> {
            if (fails.get()) {
                throw new IllegalStateException("provider broke");
            }
            return List.of();
        });
        try (LspTestClient client = start(features, ClientCapabilityPresets.vscodeLike())) {
            client.open(URI, "tiny", "a+");

            final RpcResponse response = client.requestRaw("textDocument/codeAction", params(URI, "0,1,0,1", PLAIN));

            assertThat(response.error().code()).isEqualTo(-32603);
            assertThat(response.error().message()).isEqualTo("request textDocument/codeAction failed");
            fails.set(false);
            assertThat(titles(client, "0,1,0,1", "")).containsExactly("remove the plus");
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    /**
     * Starts a server and initializes it.
     *
     * @param features language features
     * @param client client capabilities
     * @return initialized client owned by the caller
     */
    @NotNull
    private static LspTestClient start(@NotNull final LanguageFeatures features, @NotNull final JsonObject client) {
        final LspTestClient result = LspTestClient.start(LanguageServer.builder(features));
        try {
            result.initialize(client);
            return result;
        } catch (final RuntimeException | AssertionError failure) {
            result.close();
            throw failure;
        }
    }

    /**
     * Creates features with the plus-sign fixes, all of them part of fix-all, and a provider.
     *
     * @param provider code action provider
     * @return language features
     */
    @NotNull
    private static LanguageFeatures features(@NotNull final CodeActionProvider provider) {
        return LanguageFeatures.builder("tiny").syntax(LspTestLanguage.SYNTAX)
                .diagnostics(LspTestLanguage::reportPlusSigns)
                .quickFixes((context, diagnostic, suggestion) -> QuickFix.of(suggestion).withFixAll(true))
                .codeActions(provider, Set.of())
                .build();
    }

    /**
     * Polls the cancellation of a call for at most 30 seconds.
     *
     * @param context context of the call
     * @return an error when nothing cancelled the call
     */
    @NotNull
    private static AssertionError waitForCancellation(@NotNull final FeatureContext context) {
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (System.nanoTime() < deadline) {
            context.cancellation().checkCancelled();
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
        }
        return new AssertionError("cancellation was not observed within 30 seconds");
    }

    /**
     * Requires a picked action to be refused as outdated.
     *
     * @param client initialized client
     * @param action offered action
     */
    static void assertRefused(@NotNull final LspTestClient client, @NotNull final JsonObject action) {
        final RpcResponse response = client.requestRaw("codeAction/resolve", action);
        assertThat(response.error()).isNotNull();
        assertThat(response.error().code()).isEqualTo(-32801);
        assertThat(response.error().message()).isEqualTo("content modified");
    }

    /**
     * Asks for the action with a late edit.
     *
     * @param client initialized client with the primary document open
     * @return the raw action
     */
    @NotNull
    static JsonObject measure(@NotNull final LspTestClient client) {
        final JsonArray answer = (JsonArray) client.request("textDocument/codeAction",
                params(URI, "0,0,0,0", "{\"diagnostics\":[],\"only\":[\"refactor\"]}"));
        final JsonObject action = (JsonObject) answer.elements().getLast();
        assertThat(action.has("data")).isTrue();
        assertThat(action.has("edit")).isFalse();
        return action;
    }

    /**
     * Reads the revision an action was offered for.
     *
     * @param action raw action with data
     * @return the revision
     */
    private static long revision(@NotNull final JsonObject action) {
        return JsonCodecs.LONG.decode(((JsonObject) action.require("data")).require("revision"));
    }

    /**
     * Creates an action with data of the server's shape.
     *
     * @param offered action of the running session
     * @param uri document of the action
     * @param revision claimed revision
     * @param data claimed data of the provider
     * @return raw action
     */
    @NotNull
    private static JsonObject late(@NotNull final JsonObject offered, @NotNull final String uri, final long revision,
                                   @NotNull final String data) {
        return JsonObject.builder().put("title", "forged").put("data", JsonObject.builder()
                .put("an", 1).put("session", ((JsonObject) offered.require("data")).require("session"))
                .put("uri", uri).put("revision", revision, JsonCodecs.LONG).put("data", data)
                .build()).build();
    }

    /**
     * Asks for the actions of a range without diagnostics of the client.
     *
     * @param client initialized client
     * @param uri asked document
     * @param range start line, start character, end line and end character
     * @param more further members of the context, each after a comma
     * @return decoded actions
     */
    @NotNull
    static List<LspCodeAction> ask(@NotNull final LspTestClient client, @NotNull final String uri,
                                   @NotNull final String range, @NotNull final String more) {
        return actions(client.request("textDocument/codeAction",
                params(uri, range, "{\"diagnostics\":[]" + more + "}")));
    }

    /**
     * Asks for the titles of the actions of a range in the primary document.
     *
     * @param client initialized client
     * @param range start line, start character, end line and end character
     * @param more further members of the context, each after a comma
     * @return titles in order
     */
    @NotNull
    private static List<String> titles(@NotNull final LspTestClient client, @NotNull final String range,
                                       @NotNull final String more) {
        return ask(client, URI, range, more).stream().map(LspCodeAction::title).toList();
    }

    /**
     * Decodes an answer.
     *
     * @param answer raw result
     * @return decoded actions
     */
    @NotNull
    private static List<LspCodeAction> actions(@NotNull final JsonValue answer) {
        return JsonCodecs.listOf(LspCodeAction.CODEC).decode(answer);
    }

    /**
     * Creates request parameters.
     *
     * @param uri asked document
     * @param range start line, start character, end line and end character
     * @param context raw context object
     * @return parameters
     */
    @NotNull
    static JsonObject params(@NotNull final String uri, @NotNull final String range,
                             @NotNull final String context) {
        final Object[] numbers = range.split(",", -1);
        return JsonObject.builder()
                .put("textDocument", JsonObject.builder().put("uri", uri).build())
                .put("range", object("{\"start\":{\"line\":%s,\"character\":%s},\"end\":{\"line\":%s,\"character\":%s}}"
                        .formatted(numbers)))
                .put("context", object(context))
                .build();
    }

    /**
     * Parses a JSON object.
     *
     * @param text JSON text
     * @return parsed object
     */
    @NotNull
    private static JsonObject object(@NotNull final String text) {
        return (JsonObject) Json.parse(text);
    }

    /**
     * Applies edits of a one-line text as a client does.
     *
     * @param text text on one line
     * @param edits edits in ascending order
     * @return changed text
     */
    @NotNull
    static String applied(@NotNull final String text, @NotNull final List<LspTextEdit> edits) {
        String result = text;
        for (final LspTextEdit edit : edits.reversed()) {
            assertThat(edit.range().end().line()).isZero();
            result = result.substring(0, edit.range().start().character()) + edit.newText()
                    + result.substring(edit.range().end().character());
        }
        return result;
    }

    /**
     * Computes the edit of an offered action late.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @FunctionalInterface
    private interface LateEdit {

        /**
         * Computes the edit.
         *
         * @param context context of the picked action
         * @return the edit
         */
        @NotNull
        WorkspaceEdit compute(@NotNull final FeatureContext context);
    }

    /**
     * Offers one action whose edit is computed when it is picked.
     *
     * @param edit computes the edit
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record LateProvider(@NotNull LateEdit edit) implements CodeActionProvider {

        /**
         * Offers the action for every range.
         *
         * @param context file context
         * @param request ignored request
         * @param diagnostics ignored diagnostics
         * @return the action
         */
        @NotNull
        @Override
        public List<CodeAction> actions(@NotNull final FeatureContext context,
                                        @NotNull final CodeActionRequest request,
                                        @NotNull final List<FileDiagnostic> diagnostics) {
            return List.of(CodeAction.lazy("Measure", CodeActionKind.REFACTOR, "x"));
        }

        /**
         * Computes the edit of the picked action.
         *
         * @param context file context
         * @param data ignored data
         * @return the edit
         */
        @NotNull
        @Override
        public WorkspaceEdit resolve(@NotNull final FeatureContext context, @NotNull final String data) {
            return this.edit.compute(context);
        }
    }

    /**
     * Lets a policy or a provider wait until its request ends.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Waiting {

        /**
         * Whether the policy waits; otherwise the provider does.
         */
        private final boolean inPolicy;

        /**
         * Whether a call waits at all.
         */
        @NotNull
        private final AtomicBoolean active = new AtomicBoolean(true);

        /**
         * Counted down when a call starts to wait; replaced for every request.
         */
        @NotNull
        private final AtomicReference<CountDownLatch> entered = new AtomicReference<>(new CountDownLatch(1));

        /**
         * Counted down when a waiting call ended; a session with three requests opens it.
         */
        @NotNull
        private final CountDownLatch stopped = new CountDownLatch(3);

        /**
         * Creates the state of one session.
         *
         * @param inPolicy whether the policy waits
         */
        private Waiting(final boolean inPolicy) {
            this.inPolicy = inPolicy;
        }

        /**
         * Creates the features whose policy and provider ask this object.
         *
         * @return language features
         */
        @NotNull
        private LanguageFeatures features() {
            return LanguageFeatures.builder("tiny").syntax(LspTestLanguage.SYNTAX)
                    .diagnostics(LspTestLanguage::reportPlusSigns)
                    .quickFixes((context, diagnostic, suggestion) -> {
                        this.enter(context, true);
                        return QuickFix.of(suggestion);
                    })
                    .codeActions((context, request, diagnostics) -> {
                        this.enter(context, false);
                        return List.of();
                    }, Set.of())
                    .build();
        }

        /**
         * Sends a request and returns once its call waits.
         *
         * @param client initialized client with the primary document open
         * @return the running request
         * @throws InterruptedException if waiting is interrupted
         */
        @NotNull
        private OutgoingRequest send(@NotNull final LspTestClient client) throws InterruptedException {
            final CountDownLatch latch = new CountDownLatch(1);
            this.entered.set(latch);
            final OutgoingRequest request = client.send("textDocument/codeAction", params(URI, "0,2,0,2", PLAIN));
            assertThat(latch.await(30, TimeUnit.SECONDS)).as("the call started").isTrue();
            return request;
        }

        /**
         * Waits in the chosen callback until its request ends.
         *
         * @param context context of the call
         * @param policy whether the policy calls
         */
        private void enter(@NotNull final FeatureContext context, final boolean policy) {
            if (policy != this.inPolicy || !this.active.get()) {
                return;
            }
            this.entered.get().countDown();
            try {
                throw waitForCancellation(context);
            } finally {
                this.stopped.countDown();
            }
        }
    }
}
