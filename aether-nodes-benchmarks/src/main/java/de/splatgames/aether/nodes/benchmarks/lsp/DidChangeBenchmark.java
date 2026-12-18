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
package de.splatgames.aether.nodes.benchmarks.lsp;

import de.splatgames.aether.nodes.Language;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.ParsedFile;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.LexCodes;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lsp.LanguageServer;
import de.splatgames.aether.nodes.lsp.protocol.document.LspContentChange;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import de.splatgames.aether.nodes.parse.Parser;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;

import java.util.List;
import java.util.Objects;

/**
 * Measures ordered incremental synchronization of one thousand fixed-length single-character edits.
 *
 * <p>Each operation alternates insertion and deletion at a rotating position, preserving the configured document
 * length. A typed barrier request after the notifications includes dispatcher and snapshot handoff cost in the
 * measurement.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class DidChangeBenchmark {

    /**
     * Stable benchmark document URI.
     */
    private static final String URI = "file:///benchmark.tiny";

    /**
     * Complete kind mapping for the lossless benchmark language.
     */
    @NotNull
    private static final EnumKinds<BenchmarkKind> KINDS = EnumKinds.of(BenchmarkKind.class);

    /**
     * Translation-local lexer for identifiers and malformed characters.
     */
    @NotNull
    private static final Lexer LEXER = context -> {
        if (context.eatIf(CharClass.ASCII_IDENT_START)) {
            context.eatWhile(CharClass.ASCII_IDENT_PART);
            return kind(BenchmarkKind.IDENT);
        }
        context.advanceCodePoint();
        context.error(LexCodes.UNEXPECTED_CHARACTER,
                LexCodes.UNEXPECTED_CHARACTER.template().bind(Arg.code("char", context.lexeme())));
        return kind(BenchmarkKind.UNKNOWN);
    };

    /**
     * Reusable lossless benchmark language.
     */
    @NotNull
    private static final Language LANGUAGE = Language.builder("lsp-benchmark", KINDS, LEXER)
            .tree(kind(BenchmarkKind.ROOT), Grammar::new, Grammar::file)
            .build();

    /**
     * Document length retained by every measured edit sequence.
     */
    @Param({"102400"})
    public int length = 102_400;

    /**
     * Trial-local in-memory client and server session.
     */
    @Nullable
    private LspTestClient client;

    /**
     * Creates benchmark state for JMH.
     */
    public DidChangeBenchmark() {
        // JMH creates state through the public no-argument constructor.
    }

    /**
     * Starts and initializes one server and opens the fixed-length document.
     *
     * @throws IllegalArgumentException if {@link #length} is not positive
     */
    @Setup(Level.Trial)
    public void setUp() {
        if (this.length <= 0) {
            throw new IllegalArgumentException("length must be positive: " + this.length);
        }
        final LanguageFeatures features = LanguageFeatures.builder("tiny")
                .fileExtensions("tiny")
                .syntax((text, sources, unit, diagnostics, cancellation) ->
                        new ParsedFile(text, LANGUAGE.parse(unit, diagnostics, cancellation)))
                .build();
        final LanguageServer.Builder server = LanguageServer.builder(features)
                .request("tiny/barrier", JsonCodecs.RAW, JsonCodecs.RAW,
                        (params, context) -> null);
        final LspTestClient started = LspTestClient.start(server);
        try {
            started.initialize(ClientCapabilityPresets.minimal());
            started.open(URI, "tiny", "a".repeat(this.length));
            started.request("tiny/barrier", JsonObject.empty());
            this.client = started;
        } catch (final RuntimeException | Error failure) {
            started.close();
            throw failure;
        }
    }

    /**
     * Sends one thousand alternating insertion/deletion changes and waits at a typed barrier.
     *
     * @return JSON null from the barrier route
     */
    @NotNull
    @Benchmark
    public JsonValue didChange() {
        final LspTestClient current = this.client();
        for (int operation = 0; operation < 1_000; operation++) {
            final int position = operation / 2 % this.length;
            final boolean insert = (operation & 1) == 0;
            final LspPosition start = new LspPosition(0, position);
            final LspPosition end = new LspPosition(0, insert ? position : position + 1);
            current.change(URI, List.of(new LspContentChange(
                    new LspRange(start, end), insert ? "x" : "")));
        }
        return current.request("tiny/barrier", JsonObject.empty());
    }

    /**
     * Stops the trial-local in-memory session.
     */
    @TearDown(Level.Trial)
    public void tearDown() {
        final LspTestClient current = this.client;
        this.client = null;
        if (current != null) {
            if (current.exitCode() == null) {
                current.shutdownAndExit();
            }
            current.close();
        }
    }

    /**
     * Returns initialized state or rejects a benchmark call before setup.
     *
     * @return initialized trial client
     */
    @NotNull
    private LspTestClient client() {
        return Objects.requireNonNull(this.client, "benchmark is not set up");
    }

    /**
     * Resolves one declaration to its registered kind.
     *
     * @param declaration benchmark declaration
     * @return interned syntax kind
     */
    @NotNull
    private static SyntaxKind kind(@NotNull final BenchmarkKind declaration) {
        return KINDS.kind(declaration);
    }

    /**
     * Declares the complete lossless benchmark vocabulary.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum BenchmarkKind implements KindDeclaration {
        /**
         * Identifier token.
         */
        IDENT(KindSpec.token()),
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
        BenchmarkKind(@NotNull final KindSpec spec) {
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
    private static final class Grammar {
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
        private Grammar(@NotNull final Parser parser) {
            this.parser = parser;
        }

        /**
         * Consumes all source tokens.
         */
        private void file() {
            while (!this.parser.atEof()) {
                this.parser.bump();
            }
        }
    }
}
