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
package de.splatgames.aether.nodes.examples.snippets.lsp;

import de.splatgames.aether.nodes.Language;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.LoadedFile;
import de.splatgames.aether.nodes.ide.ParsedFile;
import de.splatgames.aether.nodes.ide.completion.CompletionItem;
import de.splatgames.aether.nodes.ide.completion.CompletionKind;
import de.splatgames.aether.nodes.ide.completion.CompletionList;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.json.rpc.RpcError;
import de.splatgames.aether.nodes.json.rpc.RpcErrorCodes;
import de.splatgames.aether.nodes.json.rpc.RpcException;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.LexCodes;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lsp.InitializeContext;
import de.splatgames.aether.nodes.lsp.LanguageServer;
import de.splatgames.aether.nodes.lsp.LspLauncher;
import de.splatgames.aether.nodes.lsp.MessageType;
import de.splatgames.aether.nodes.lsp.convert.DocumentUris;
import de.splatgames.aether.nodes.lsp.convert.PositionConverter;
import de.splatgames.aether.nodes.lsp.protocol.completion.LspCompletionItem;
import de.splatgames.aether.nodes.lsp.protocol.completion.LspCompletionList;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentPositionParams;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspDidChangeConfigurationParams;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspInitializeParams;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspMessageParams;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

/**
 * Supplies compiled language-server, typed-route, test-client and conversion examples for public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ServerSnippets {

    /**
     * Complete kind mapping for the snippet language.
     */
    @NotNull
    private static final EnumKinds<TinyKind> KINDS = EnumKinds.of(TinyKind.class);

    /**
     * Translation-local lossless lexer.
     */
    @NotNull
    private static final Lexer LEXER = context -> {
        if (context.eatIf(CharClass.ASCII_IDENT_START)) {
            context.eatWhile(CharClass.ASCII_IDENT_PART);
            return kind(TinyKind.IDENT);
        }
        if (context.eatIf(CharClass.HORIZONTAL_SPACE)) {
            context.eatWhile(CharClass.HORIZONTAL_SPACE);
            return kind(TinyKind.SPACE);
        }
        if (context.eat('\r')) {
            context.eat('\n');
            return kind(TinyKind.NEWLINE);
        }
        if (context.eat('\n')) {
            return kind(TinyKind.NEWLINE);
        }
        context.advanceCodePoint();
        context.error(LexCodes.UNEXPECTED_CHARACTER,
                LexCodes.UNEXPECTED_CHARACTER.template().bind(Arg.code("char", context.lexeme())));
        return kind(TinyKind.UNKNOWN);
    };

    /**
     * Reusable tiny lossless language.
     */
    @NotNull
    private static final Language TINY = Language.builder("tiny", KINDS, LEXER)
            .tree(kind(TinyKind.ROOT), TinyGrammar::new, TinyGrammar::file)
            .build();

    /**
     * Prevents construction of the snippet container.
     */
    private ServerSnippets() {
    }

    /**
     * Builds and launches a minimal executable language server.
     *
     * @param args launcher arguments
     * @return process-style launcher status
     */
    public static int languageServerMain(@NotNull final String @NotNull [] args) {
        // @formatter:off
        // @start region="languageServerMain"
        final LanguageFeatures features = LanguageFeatures.builder("tiny")
                .fileExtensions("tiny")
                .syntax((text, sources, unit, diagnostics, cancellation) ->
                        new ParsedFile(text, TINY.parse(unit, diagnostics, cancellation)))
                .build();
        final LanguageServer server = LanguageServer.builder(features).serverInfo("tiny-ls", "1.0.0").build();
        return LspLauncher.launch(args, server);
        // @end
        // @formatter:on
    }

    /**
     * Builds a server with a typed line-count request.
     *
     * @return reusable configured server builder
     */
    @NotNull
    public static LanguageServer.Builder lineCountServer() {
        final LanguageFeatures features = LanguageFeatures.builder("tiny")
                .fileExtensions("tiny")
                .syntax((text, sources, unit, diagnostics, cancellation) ->
                        new ParsedFile(text, TINY.parse(unit, diagnostics, cancellation)))
                .build();
        final LanguageServer.Builder server = LanguageServer.builder(features);
        // @formatter:off
        // @start region="typedRequest"
        server.request("tiny/lineCount", LineCountParams.CODEC, JsonCodecs.INT, (params, context) -> {
            final FileId file = context.fileOf(params.uri());
            final PositionConverter positions = file == null ? null : context.positions(file);
            return positions == null ? 0 : positions.text().lines().lineCount();
        });
        // @end
        // @formatter:on
        return server;
    }

    /**
     * Runs one complete in-memory server session.
     *
     * @return literal line count and exit status
     */
    @NotNull
    public static String lspTestClientSession() {
        // @formatter:off
        // @start region="lspTestClientSession"
        try (LspTestClient client = LspTestClient.start(lineCountServer())) {
            client.initialize(ClientCapabilityPresets.minimal());
            client.open("file:///example.tiny", "tiny", "a\nb\nc");
            final JsonValue lines = client.request("tiny/lineCount",
                    LineCountParams.CODEC.encode(new LineCountParams("file:///example.tiny")));
            final int status = client.shutdownAndExit();
            return lines + ":" + status;
        }
        // @end
        // @formatter:on
    }

    /**
     * Answers a typed request from the syntax tree of one open file.
     *
     * @return the first word of the opened file as JSON text
     * @since 0.2.0
     */
    @NotNull
    public static String typedFileRequest() {
        final LanguageServer.Builder server = lineCountServer();
        // @formatter:off
        // @start region="typedFileRequest"
        server.request("tiny/firstWord", LineCountParams.CODEC, JsonCodecs.STRING, (params, context) -> {
            final FileId file = context.fileOf(params.uri());
            return file == null ? null : context.inFile(file, features -> {
                final SyntaxToken first = features.syntax().tree().root().firstToken();
                return first == null ? null : first.text();
            });
        });
        // @end
        // @formatter:on
        try (LspTestClient client = LspTestClient.start(server, LspTestClient.TIMEOUT)) {
            client.initialize(ClientCapabilityPresets.minimal());
            client.open("file:///example.tiny", "tiny", "alpha beta");
            final JsonValue word = client.request("tiny/firstWord",
                    LineCountParams.CODEC.encode(new LineCountParams("file:///example.tiny")));
            final int _ = client.shutdownAndExit();
            return Json.write(word);
        }
    }

    /**
     * Asks a server for completion the way an editor does.
     *
     * @return {@code "alpha, alphabet"}
     * @since 0.2.0
     */
    @NotNull
    public static String completionRequest() {
        // @formatter:off
        // @start region="completionRequest"
        final LanguageFeatures features = LanguageFeatures.builder("tiny")
                .fileExtensions("tiny")
                .syntax((text, sources, unit, diagnostics, cancellation) ->
                        new ParsedFile(text, TINY.parse(unit, diagnostics, cancellation)))
                .completion((context, offset, trigger) -> CompletionList.of(
                        CompletionList.wordRange(context.text(), offset, Character::isLetter),
                        List.of(CompletionItem.of("alpha", CompletionKind.VARIABLE),
                                CompletionItem.of("alphabet", CompletionKind.VARIABLE))))
                .build();
        try (LspTestClient client = LspTestClient.start(LanguageServer.builder(features))) {
            client.initialize(ClientCapabilityPresets.vscodeLike());
            client.open("file:///example.tiny", "tiny", "al");
            final LspCompletionList list = LspCompletionList.CODEC.decode(client.request(
                    "textDocument/completion", LspTextDocumentPositionParams.CODEC.encode(
                            new LspTextDocumentPositionParams(
                                    new LspTextDocumentIdentifier("file:///example.tiny"),
                                    new LspPosition(0, 2)))));
            final int _ = client.shutdownAndExit();
            return list.items().stream().map(LspCompletionItem::label).collect(Collectors.joining(", "));
        }
        // @end
        // @formatter:on
    }

    /**
     * Observes flattened editor settings before and after a configuration notification.
     *
     * @return setting counts before and after the change
     */
    @NotNull
    public static String editorSettings() {
        // @formatter:off
        // @start region="editorSettings"
        final LanguageServer.Builder server = lineCountServer().request(
                "tiny/settings", JsonCodecs.RAW, JsonCodecs.INT,
                (params, context) -> context.analysis().settings().values().size());
        try (LspTestClient client = LspTestClient.start(server, LspTestClient.TIMEOUT)) {
            client.initialize(ClientCapabilityPresets.minimal());
            final JsonValue before = client.request("tiny/settings", JsonObject.empty());
            final JsonObject settings = JsonObject.builder()
                    .put("tiny", JsonObject.builder().put("lint", true).build())
                    .build();
            client.notify("workspace/didChangeConfiguration",
                    LspDidChangeConfigurationParams.CODEC.encode(
                            new LspDidChangeConfigurationParams(settings)));
            final JsonValue after = client.request("tiny/settings", JsonObject.empty());
            final int _ = client.shutdownAndExit();
            return before + ":" + after;
        }
        // @end
        // @formatter:on
    }

    /**
     * Captures initialization options in the server's initialize hook.
     *
     * @return the advertised options as compact JSON
     */
    @NotNull
    public static String initializeHook() {
        // @formatter:off
        // @start region="initializeHook"
        final AtomicReference<InitializeContext> initialized = new AtomicReference<>();
        final JsonObject advertised = JsonObject.builder().put("lint", "strict").build();
        final LspInitializeParams params = new LspInitializeParams(
                null, null, null, null, ClientCapabilityPresets.minimal(), advertised, null, null);
        try (LspTestClient client = LspTestClient.start(
                lineCountServer().onInitialize(initialized::set), LspTestClient.TIMEOUT)) {
            client.initialize(params);
            final int _ = client.shutdownAndExit();
        }
        return Json.write(Objects.requireNonNull(initialized.get()).initializationOptions());
        // @end
        // @formatter:on
    }

    /**
     * Sends one server-to-client log message from a typed request.
     *
     * @return the logged message text
     */
    @NotNull
    public static String clientLogMessage() {
        // @formatter:off
        // @start region="clientLogMessage"
        final LanguageServer.Builder server = lineCountServer().request(
                "tiny/log", JsonCodecs.RAW, JsonCodecs.BOOLEAN, (params, context) -> {
                    context.clientChannel().logMessage(MessageType.INFO, "index ready");
                    return true;
                });
        try (LspTestClient client = LspTestClient.start(server, LspTestClient.TIMEOUT)) {
            client.initialize(ClientCapabilityPresets.minimal());
            final JsonValue _ = client.request("tiny/log", JsonObject.empty());
            final LspMessageParams logged = LspMessageParams.CODEC.decode(
                    client.awaitNotification("window/logMessage").params());
            final int _ = client.shutdownAndExit();
            return logged.message();
        }
        // @end
        // @formatter:on
    }

    /**
     * Converts between UTF-16 offsets and LSP positions around an astral character.
     *
     * @return literal offset, line and character tuple
     */
    @NotNull
    public static String positionConversion() {
        // @formatter:off
        // @start region="positionConversion"
        final PositionConverter positions = PositionConverter.of(SourceText.of("example", "a𐐀b"));
        final int offset = positions.toOffset(new LspPosition(0, 2));
        final LspPosition position = positions.toPosition(3);
        return offset + ":" + position.line() + ":" + position.character();
        // @end
        // @formatter:on
    }

    /**
     * Canonicalizes and renders one percent-encoded file URI.
     *
     * @return literal canonical path and rendered URI pair
     */
    @NotNull
    public static String documentUriCanonicalization() {
        // @formatter:off
        // @start region="documentUriCanonicalization"
        final de.splatgames.aether.nodes.ide.VfsPath path =
                DocumentUris.toPath("file:///ws/c%C3%A4.tiny");
        return path.value() + ":" + DocumentUris.toUri(path);
        // @end
        // @formatter:on
    }

    /**
     * Resolves one enum declaration to its registered syntax kind.
     *
     * @param declaration tiny declaration
     * @return interned syntax kind
     */
    @NotNull
    private static SyntaxKind kind(@NotNull final TinyKind declaration) {
        return KINDS.kind(declaration);
    }

    // @formatter:off
    // @start region="lineCountParams"
    /**
     * Typed request parameters for a document URI.
     *
     * @param uri document URI
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record LineCountParams(@NotNull String uri) {
        /**
         * Typed JSON codec.
         */
        @NotNull
        private static final JsonCodec<LineCountParams> CODEC = new JsonCodec<>() {
            @NotNull
            @Override
            public JsonValue encode(@NotNull final LineCountParams value) {
                return JsonObject.builder().put("uri", value.uri()).build();
            }

            @NotNull
            @Override
            public LineCountParams decode(@NotNull final JsonValue json) {
                final JsonObject object = JsonFields.requireObject(json);
                return new LineCountParams(JsonFields.require(object, "uri", JsonCodecs.STRING));
            }
        };

        /**
         * Rejects a missing URI.
         *
         * @throws NullPointerException if {@code uri} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private LineCountParams {
            Objects.requireNonNull(uri, "uri");
        }
    }
    // @end
    // @formatter:on

    /**
     * Declares the complete tiny token and tree vocabulary.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum TinyKind implements KindDeclaration {
        /**
         * Identifier token.
         */
        IDENT(KindSpec.token()),
        /**
         * Horizontal whitespace trivia.
         */
        SPACE(KindSpec.trivia()),
        /**
         * Line-break trivia.
         */
        NEWLINE(KindSpec.trivia()),
        /**
         * Required malformed-input token.
         */
        UNKNOWN(KindSpec.errorToken()),
        /**
         * Required EOF token.
         */
        EOF(KindSpec.eof()),
        /**
         * Document root node.
         */
        ROOT(KindSpec.node()),
        /**
         * Required parser-recovery node.
         */
        ERROR(KindSpec.errorNode());

        /**
         * Immutable declaration properties.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one declaration.
         *
         * @param spec immutable kind properties
         */
        TinyKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns immutable declaration properties.
         *
         * @return kind specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }

    /**
     * Retains every token in one document root.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TinyGrammar {
        /**
         * Active parser cursor.
         */
        @NotNull
        private final Parser parser;

        /**
         * Captures one active parser.
         *
         * @param parser active parser cursor
         */
        private TinyGrammar(@NotNull final Parser parser) {
            this.parser = parser;
        }

        /**
         * Consumes all tokens without discarding any source text.
         */
        private void file() {
            while (!this.parser.atEof()) {
                this.parser.bump();
            }
        }
    }

    /**
     * Reports a reloaded document to a server and receives its diagnostics again.
     *
     * @return versions named by the first and by the repeated list
     * @since 0.2.0
     */
    @NotNull
    public static String reloadedDocumentRequest() {
        final LanguageServer.Builder server = lineCountServer();
        // @formatter:off
        // @start region="reloadedDocumentRequest"
        server.request("tiny/documentReloaded", LineCountParams.CODEC, JsonCodecs.RAW, (params, context) -> {
            final FileId file = context.fileOf(params.uri());
            if (file != null) {
                context.documentVersionDiverged(file);
            }
            return null;
        });
        // @end
        // @formatter:on
        final String uri = "file:///example.tiny";
        try (LspTestClient client = LspTestClient.start(server, LspTestClient.TIMEOUT)) {
            client.initialize(ClientCapabilityPresets.minimal());
            client.open(uri, "tiny", "a !");
            final Integer first = client.awaitDiagnostics(uri).version();
            client.request("tiny/documentReloaded", LineCountParams.CODEC.encode(new LineCountParams(uri)));
            final Integer repeated = client.awaitDiagnostics(uri).version();
            final int _ = client.shutdownAndExit();
            return first + ":" + repeated;
        }
    }

    /**
     * Answers about a closed file that changes on disk while nobody reports it.
     *
     * @return the answer for the old text, the error code after the change, and the answer for the new text
     * @since 0.2.0
     */
    @NotNull
    public static String closedFileRequest() {
        final AtomicReference<String> disk = new AtomicReference<>("one");
        final LanguageServer.Builder server = lineCountServer().fileLoader((path, cancellation) ->
                new LoadedFile(SourceText.of(path.value(), disk.get()), List.of()));
        // @formatter:off
        // @start region="closedFileRequest"
        server.request("tiny/lastLine", LineCountParams.CODEC, JsonCodecs.INT, (params, context) -> {
            final FileId file = context.fileOf(params.uri());
            final PositionConverter positions = file == null ? null : context.positions(file);
            if (positions == null) {
                return null;
            }
            final int line = positions.toPosition(positions.text().length()).line();
            if (!context.changedOnDisk(List.of(file)).isEmpty()) {
                throw new RpcException(RpcErrorCodes.CONTENT_MODIFIED, "content modified");
            }
            return line;
        });
        // @end
        // @formatter:on
        final String uri = "file:///example.tiny";
        final JsonValue params = LineCountParams.CODEC.encode(new LineCountParams(uri));
        try (LspTestClient client = LspTestClient.start(server, LspTestClient.TIMEOUT)) {
            client.initialize(ClientCapabilityPresets.minimal());
            client.open(uri, "tiny", "unsaved");
            client.close(uri);
            final JsonValue before = client.request("tiny/lastLine", params);
            disk.set("one\ntwo");
            final RpcError changed = client.requestRaw("tiny/lastLine", params).error();
            final JsonValue after = client.request("tiny/lastLine", params);
            final int _ = client.shutdownAndExit();
            return before + ":" + (changed == null ? "none" : changed.code()) + ":" + after;
        }
    }
}
