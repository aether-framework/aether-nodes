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

package de.splatgames.aether.nodes;

import de.splatgames.aether.nodes.LanguageBuilderTest.LanguageTestSupport;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.LexCodes;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.SyntaxError;
import de.splatgames.aether.nodes.parse.SyntaxSink;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies caller-owned level-two tokenization, parsing, cancellation and rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LanguageLevelTwoTest {

    @Test
    @DisplayName("tokenize retains the supplied unit and appends EOF")
    void tokenizesCallerUnit() {
        final Language language = LanguageTestSupport.language();
        final SourceUnit unit = LanguageTestSupport.unit("a+b");

        final TokenBuffer tokens = language.tokenize(unit, Cancellation.NONE);

        assertAll(
                () -> assertThat(tokens.unit()).isSameAs(unit),
                () -> assertThat(tokens.kind(tokens.size() - 1))
                        .isSameAs(LanguageTestSupport.kind(LanguageTestSupport.TinyKind.EOF)));
    }

    @Test
    @DisplayName("parse unit returns an attached tree and leaves caller collector open")
    void parsesCallerUnitWithoutFinishingCollector() {
        final Language language = LanguageTestSupport.language();
        final SourceUnit unit = LanguageTestSupport.unit("a + b");
        final Diagnostics diagnostics = language.newDiagnostics();

        final SyntaxTree tree = language.parse(unit, diagnostics, Cancellation.NONE);

        assertAll(
                () -> assertThat(tree.text()).isEqualTo("a + b"),
                () -> assertThat(tree.unit()).isEqualTo(unit.id()),
                () -> assertThat(diagnostics.isFinished()).isFalse());
    }

    @Test
    @DisplayName("parse token buffer rejects a foreign kind registry")
    void rejectsForeignTokenBuffer() {
        final EnumKinds<LanguageTestSupport.TinyKind> foreign =
                EnumKinds.of(LanguageTestSupport.TinyKind.class);
        final Lexer lexer = context -> {
            context.advanceCodePoint();
            return foreign.kind(LanguageTestSupport.TinyKind.IDENT);
        };
        final TokenBuffer tokens = Tokenizer.tokenize(
                LanguageTestSupport.unit("a"), foreign.vocabulary(), lexer);
        final Language language = LanguageTestSupport.language();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> language.parse(tokens, language.newDiagnostics(), Cancellation.NONE))
                .withMessage("token buffer belongs to a foreign kind registry");
    }

    @Test
    @DisplayName("parse token buffer rejects a non-whole-file lexer range")
    void rejectsSlicedTokenBuffer() {
        final SourceUnit unit = LanguageTestSupport.unit("_a_");
        final TokenBuffer tokens = Tokenizer.tokenize(
                unit, LanguageTestSupport.KINDS.vocabulary(), LanguageTestSupport.LEXER,
                LexOptions.defaults().withRange(1, 2));
        final Language language = LanguageTestSupport.language();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> language.parse(tokens, language.newDiagnostics(), Cancellation.NONE))
                .withMessageContaining("starts at offset 0")
                .withMessageContaining("startOffset 1");
    }

    @Test
    @DisplayName("pre-cancelled tokenization aborts before invoking the lexer")
    void observesCancellationBeforeTokenization() {
        final CancellationSource source = CancellationSource.create();
        source.cancel();

        assertThatThrownBy(() -> LanguageTestSupport.language().tokenize(
                LanguageTestSupport.unit("a"), source.token()))
                .isInstanceOf(CancelledException.class);
    }

    @Test
    @DisplayName("mid-parse cancellation propagates and leaves caller collector open")
    void observesCancellationDuringParse() {
        final String text = "a+".repeat(5_000) + "a";
        final SourceUnit unit = LanguageTestSupport.unit(text);
        final Language language = LanguageTestSupport.language();
        final TokenBuffer tokens = language.tokenize(unit, Cancellation.NONE);
        final Diagnostics diagnostics = language.newDiagnostics();
        final AtomicInteger checks = new AtomicInteger();
        final Cancellation cancellation = () -> checks.incrementAndGet() >= 2;

        assertAll(
                () -> assertThatThrownBy(() -> language.parse(tokens, diagnostics, cancellation))
                        .isInstanceOf(CancelledException.class),
                () -> assertThat(diagnostics.isFinished()).isFalse(),
                () -> assertThat(checks).hasValueGreaterThanOrEqualTo(2));
    }

    @Test
    @DisplayName("unit custom-sink parse forwards diagnostics before one factory call and leaves the collector open")
    void parsesUnitIntoCustomSink() {
        final Language language = LanguageTestSupport.language();
        final SourceUnit unit = LanguageTestSupport.unit("?");
        final Diagnostics diagnostics = language.newDiagnostics();
        final AtomicInteger factories = new AtomicInteger();
        final AtomicInteger diagnosticsAtFactory = new AtomicInteger();

        final String summary = language.parse(unit, diagnostics, Cancellation.NONE, tokens -> {
            factories.incrementAndGet();
            diagnosticsAtFactory.set(diagnostics.snapshot().all().size());
            return new CountingSink();
        });

        assertAll(
                () -> assertThat(summary).isEqualTo("nodes=1,tokens=2,trivia=0,errors=0"),
                () -> assertThat(factories).hasValue(1),
                () -> assertThat(diagnosticsAtFactory).hasValue(1),
                () -> assertThat(diagnostics.snapshot().all()).extracting(diagnostic -> diagnostic.code())
                        .containsExactly(LexCodes.UNEXPECTED_CHARACTER),
                () -> assertThat(diagnostics.isFinished()).isFalse());
    }

    @Test
    @DisplayName("token-buffer custom-sink parse replays significant tokens and trivia")
    void parsesTokenBufferIntoCustomSink() {
        final Language language = LanguageTestSupport.language();
        final TokenBuffer tokens = language.tokenize(LanguageTestSupport.unit("a + b"), Cancellation.NONE);
        final Diagnostics diagnostics = language.newDiagnostics();

        final String summary = language.parse(
                tokens, diagnostics, Cancellation.NONE, ignored -> new CountingSink());

        assertAll(
                () -> assertThat(summary).isEqualTo("nodes=1,tokens=4,trivia=2,errors=0"),
                () -> assertThat(diagnostics.snapshot().all()).isEmpty(),
                () -> assertThat(diagnostics.isFinished()).isFalse());
    }

    @Test
    @DisplayName("custom-sink factory receives the parser-relexed effective buffer")
    void sinkFactoryReceivesRelexedBuffer() {
        final Lexer replacement = context -> {
            context.advance();
            return LanguageTestSupport.kind(LanguageTestSupport.TinyKind.IDENT);
        };
        final Language language = Language.builder(
                        "tiny", LanguageTestSupport.KINDS, LanguageTestSupport.LEXER)
                .parseOptions(ParseOptions.tree().withRelexing(true))
                .tree(LanguageTestSupport.TinyKind.ROOT, parser -> parser, parser -> {
                    parser.relexFrom(LexOptions.defaults().initialModes(), replacement);
                    while (!parser.atEof()) {
                        parser.bump();
                    }
                })
                .build();
        final SourceUnit unit = LanguageTestSupport.unit("ab");
        final TokenBuffer original = language.tokenize(unit, Cancellation.NONE);
        final AtomicReference<TokenBuffer> received = new AtomicReference<>();

        final String summary = language.parse(original, language.newDiagnostics(), Cancellation.NONE, effective -> {
            received.set(effective);
            return new CountingSink();
        });

        assertAll(
                () -> assertThat(received.get()).isNotSameAs(original),
                () -> assertThat(received.get().size()).isEqualTo(3),
                () -> assertThat(summary).isEqualTo("nodes=1,tokens=3,trivia=0,errors=0"));
    }

    @Test
    @DisplayName("a null sink factory result fails after parser diagnostics were forwarded")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullSinkFactoryResult() {
        final Language language = LanguageTestSupport.language();
        final Diagnostics diagnostics = language.newDiagnostics();
        final AtomicInteger diagnosticsAtFactory = new AtomicInteger();

        assertThatNullPointerException().isThrownBy(() -> language.parse(
                        LanguageTestSupport.unit("?"), diagnostics, Cancellation.NONE, tokens -> {
                            diagnosticsAtFactory.set(diagnostics.snapshot().all().size());
                            return null;
                        }))
                .withMessage("sink returned null");
        assertAll(
                () -> assertThat(diagnosticsAtFactory).hasValue(1),
                () -> assertThat(diagnostics.isFinished()).isFalse());
    }

    @Test
    @DisplayName("a null custom sink finish result raises the documented NullPointerException")
    @SuppressWarnings("NullMethodReturnViolation")
    void rejectsNullSinkFinishResult() {
        final Language language = LanguageTestSupport.language();

        assertThatNullPointerException().isThrownBy(() -> language.parse(
                        LanguageTestSupport.unit("a"), language.newDiagnostics(), Cancellation.NONE,
                        ignored -> new NullFinishingSink()))
                .withMessage("sink.finish()");
    }

    @Test
    @DisplayName("custom-sink parse requires a configured tree entry for source and buffer forms")
    void sinkParseRequiresTreeEntry() {
        final Language language = LanguageTestSupport.valueLanguage();
        final SourceUnit unit = LanguageTestSupport.unit("a");
        final TokenBuffer tokens = language.tokenize(unit, Cancellation.NONE);
        final Function<TokenBuffer, SyntaxSink<String>> factory = ignored -> new CountingSink();

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(() -> language.parse(
                                unit, language.newDiagnostics(), Cancellation.NONE, factory))
                        .withMessage("this language has no tree entry; use parseValue or Language.Builder.tree"),
                () -> assertThatIllegalStateException().isThrownBy(() -> language.parse(
                                tokens, language.newDiagnostics(), Cancellation.NONE, factory))
                        .withMessage("this language has no tree entry; use parseValue or Language.Builder.tree"));
    }

    @Test
    @DisplayName("custom-sink parse rejects a foreign token buffer")
    void sinkParseRejectsForeignBuffer() {
        final EnumKinds<LanguageTestSupport.TinyKind> foreign =
                EnumKinds.of(LanguageTestSupport.TinyKind.class);
        final Lexer lexer = context -> {
            context.advanceCodePoint();
            return foreign.kind(LanguageTestSupport.TinyKind.IDENT);
        };
        final TokenBuffer tokens = Tokenizer.tokenize(
                LanguageTestSupport.unit("a"), foreign.vocabulary(), lexer);
        final Language language = LanguageTestSupport.language();

        assertThatIllegalArgumentException().isThrownBy(() -> language.parse(
                        tokens, language.newDiagnostics(), Cancellation.NONE, ignored -> new CountingSink()))
                .withMessage("token buffer belongs to a foreign kind registry");
    }

    @Test
    @DisplayName("custom-sink parse rejects null arguments in declaration order")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void sinkParseRejectsNulls() {
        final Language language = LanguageTestSupport.language();
        final SourceUnit unit = LanguageTestSupport.unit("a");
        final Diagnostics diagnostics = language.newDiagnostics();
        final TokenBuffer tokens = language.tokenize(unit, Cancellation.NONE);
        final Function<TokenBuffer, SyntaxSink<String>> factory = ignored -> new CountingSink();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> language.parse(
                        (SourceUnit) null, diagnostics, Cancellation.NONE, factory)).withMessage("unit"),
                () -> assertThatNullPointerException().isThrownBy(() -> language.parse(
                        unit, null, Cancellation.NONE, factory)).withMessage("diagnostics"),
                () -> assertThatNullPointerException().isThrownBy(() -> language.parse(
                        unit, diagnostics, null, factory)).withMessage("cancellation"),
                () -> assertThatNullPointerException().isThrownBy(() -> language.parse(
                        unit, diagnostics, Cancellation.NONE,
                        (Function<TokenBuffer, SyntaxSink<String>>) null)).withMessage("sink"),
                () -> assertThatNullPointerException().isThrownBy(() -> language.parse(
                        (TokenBuffer) null, diagnostics, Cancellation.NONE, factory)).withMessage("tokens"),
                () -> assertThatNullPointerException().isThrownBy(() -> language.parse(
                        tokens, null, Cancellation.NONE, factory)).withMessage("diagnostics"),
                () -> assertThatNullPointerException().isThrownBy(() -> language.parse(
                        tokens, diagnostics, null, factory)).withMessage("cancellation"),
                () -> assertThatNullPointerException().isThrownBy(() -> language.parse(
                        tokens, diagnostics, Cancellation.NONE,
                        (Function<TokenBuffer, SyntaxSink<String>>) null)).withMessage("sink"));
    }

    @Test
    @DisplayName("pre-cancelled custom-sink parse aborts before constructing a sink")
    void sinkParseObservesCancellation() {
        final Language language = LanguageTestSupport.language();
        final CancellationSource source = CancellationSource.create();
        final AtomicInteger factories = new AtomicInteger();
        source.cancel();

        assertThatThrownBy(() -> language.parse(
                        LanguageTestSupport.unit("a"), language.newDiagnostics(), source.token(), tokens -> {
                            factories.incrementAndGet();
                            return new CountingSink();
                        }))
                .isInstanceOf(CancelledException.class);
        assertThat(factories).hasValue(0);
    }

    @Test
    @DisplayName("custom sink exceptions propagate after lexer diagnostics were forwarded")
    void propagatesCustomSinkExceptionsAfterForwardingDiagnostics() {
        final Language language = LanguageTestSupport.language();
        final Function<TokenBuffer, SyntaxSink<String>> throwingFactory = ignored -> {
            throw new IllegalStateException("factory boom");
        };
        final Diagnostics factoryDiagnostics = language.newDiagnostics();
        final Diagnostics sinkDiagnostics = language.newDiagnostics();

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(() -> language.parse(
                                LanguageTestSupport.unit("?"), factoryDiagnostics, Cancellation.NONE, throwingFactory))
                        .withMessage("factory boom"),
                () -> assertThatIllegalStateException().isThrownBy(() -> language.parse(
                                LanguageTestSupport.unit("?"), sinkDiagnostics, Cancellation.NONE,
                                ignored -> new ThrowingSink()))
                        .withMessage("sink boom"),
                () -> assertThat(factoryDiagnostics.snapshot().all()).extracting(diagnostic -> diagnostic.code())
                        .containsExactly(LexCodes.UNEXPECTED_CHARACTER),
                () -> assertThat(sinkDiagnostics.snapshot().all()).extracting(diagnostic -> diagnostic.code())
                        .containsExactly(LexCodes.UNEXPECTED_CHARACTER),
                () -> assertThat(factoryDiagnostics.isFinished()).isFalse(),
                () -> assertThat(sinkDiagnostics.isFinished()).isFalse());
    }

    @Test
    @DisplayName("reporting-policy abort replays a root error node containing every token into a custom sink")
    void replaysReportingPolicyAbortIntoCustomSink() {
        final Language language = Language.builder(
                        "aborting", LanguageTestSupport.KINDS, LanguageTestSupport.LEXER)
                .parseOptions(ParseOptions.defaults().withRepeatedErrorThreshold(2))
                .tree(LanguageTestSupport.TinyKind.ROOT, parser -> parser, parser -> {
                    parser.error("first");
                    parser.error("second");
                    parser.error("third");
                })
                .build();
        final Diagnostics diagnostics = language.newDiagnostics();

        final String replay = language.parse(
                LanguageTestSupport.unit("a+b"), diagnostics, Cancellation.NONE, ignored -> new FailureTreeSink());

        assertAll(
                () -> assertThat(replay).isEqualTo("nodes=tinykind:ROOT,tinykind:ERROR,tokens=4"),
                () -> assertThat(diagnostics.snapshot().all()).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("AN0201", "AN0293"),
                () -> assertThat(diagnostics.isFinished()).isFalse());
    }

    @Test
    @DisplayName("raw value parse has no events and matches caller diagnostic snapshot")
    void returnsRawValueResult() {
        final Language language = LanguageTestSupport.valueLanguage();
        final SourceUnit unit = LanguageTestSupport.unit("1+2");
        final Diagnostics diagnostics = language.newDiagnostics();

        final ParseResult<Long> result = language.parseValue(
                unit, diagnostics, Cancellation.NONE,
                LanguageTestSupport.TinyGrammar::new,
                LanguageTestSupport.TinyGrammar::expression);

        assertAll(
                () -> assertThat(result.valueOrThrow()).isEqualTo(3L),
                () -> assertThat(result.events()).isNull(),
                () -> assertThat(result.diagnostics()).containsExactlyElementsOf(diagnostics.snapshot()),
                () -> assertThat(diagnostics.isFinished()).isFalse());
    }

    @Test
    @DisplayName("newDiagnostics uses the configured reporting policy")
    void createsConfiguredCollector() {
        final DiagnosticPolicy policy = DiagnosticPolicy.builder().errorLimit(3).build();
        final Language language = LanguageTestSupport.builder().diagnosticPolicy(policy).build();

        assertThat(language.newDiagnostics().policy()).isSameAs(policy);
    }

    @Test
    @DisplayName("explicit render matches the producing result render")
    void rendersExplicitArtifacts() {
        final Language language = LanguageTestSupport.language();
        final LanguageResult<SyntaxTree> result = language.parse("?");

        assertThat(language.render(result.diagnostics(), result.sources())).isEqualTo(result.render());
    }

    @Test
    @DisplayName("level-two tree parse requires a configured tree entry")
    void requiresTreeEntry() {
        final Language language = LanguageTestSupport.valueLanguage();
        final SourceUnit unit = LanguageTestSupport.unit("a");

        assertThatIllegalStateException()
                .isThrownBy(() -> language.parse(unit, language.newDiagnostics(), Cancellation.NONE))
                .withMessage("this language has no tree entry; use parseValue or Language.Builder.tree");
    }

    @Test
    @DisplayName("level-two methods reject null caller-owned arguments")
    void rejectsNullArguments() {
        final Language language = LanguageTestSupport.language();
        final SourceUnit unit = LanguageTestSupport.unit("a");
        final Diagnostics diagnostics = language.newDiagnostics();
        final TokenBuffer tokens = language.tokenize(unit, Cancellation.NONE);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> language.tokenize(null, Cancellation.NONE))
                        .withMessage("unit"),
                () -> assertThatNullPointerException().isThrownBy(() -> language.tokenize(unit, null))
                        .withMessage("cancellation"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> language.parse((SourceUnit) null, diagnostics, Cancellation.NONE))
                        .withMessage("unit"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> language.parse(unit, null, Cancellation.NONE))
                        .withMessage("diagnostics"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> language.parse((TokenBuffer) null, diagnostics, Cancellation.NONE))
                        .withMessage("tokens"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> language.parse(tokens, null, Cancellation.NONE))
                        .withMessage("diagnostics"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> language.parse(tokens, diagnostics, null))
                        .withMessage("cancellation"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> language.parseValue(
                                null, diagnostics, Cancellation.NONE,
                                LanguageTestSupport.TinyGrammar::new,
                                LanguageTestSupport.TinyGrammar::number))
                        .withMessage("unit"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> language.render(null, unit.map()))
                        .withMessage("diagnostics"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> language.render(DiagnosticList.empty(), null))
                        .withMessage("sources"));
    }

    /**
     * Counts every event category delivered by one custom-sink replay.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CountingSink implements SyntaxSink<String> {

        /**
         * Number of node starts delivered.
         */
        private int nodes;

        /**
         * Number of significant token callbacks delivered.
         */
        private int tokens;

        /**
         * Number of trivia callbacks delivered.
         */
        private int trivia;

        /**
         * Number of syntax-error callbacks delivered.
         */
        private int errors;

        /**
         * Counts one node start.
         *
         * @param kind the opened node kind
         */
        @Override
        public void startNode(@NotNull final SyntaxKind kind) {
            this.nodes++;
        }

        /**
         * Counts one significant token callback.
         *
         * @param kind the recorded token kind
         * @param firstIndex the first raw token index
         * @param count the represented raw-token count
         */
        @Override
        public void token(@NotNull final SyntaxKind kind, final int firstIndex, final int count) {
            this.tokens++;
        }

        /**
         * Accepts one balanced node finish.
         */
        @Override
        public void finishNode() {
        }

        /**
         * Counts one trivia callback.
         *
         * @param index the raw trivia token index
         */
        @Override
        public void trivia(final int index) {
            this.trivia++;
        }

        /**
         * Counts one parser error callback.
         *
         * @param error the immutable syntax error
         */
        @Override
        public void error(@NotNull final SyntaxError error) {
            this.errors++;
        }

        /**
         * Returns an exact bounded count summary.
         *
         * @return counts in node, token, trivia and error order
         */
        @NotNull
        @Override
        public String finish() {
            return "nodes=" + this.nodes + ",tokens=" + this.tokens
                    + ",trivia=" + this.trivia + ",errors=" + this.errors;
        }
    }

    /**
     * Records the node sequence and token count of a grammar-abort replay.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FailureTreeSink implements SyntaxSink<String> {

        /**
         * Ordered comma-terminated node qualified names.
         */
        @NotNull
        private final StringBuilder nodes = new StringBuilder();

        /**
         * Number of significant token callbacks.
         */
        private int tokens;

        /**
         * Records one opened node.
         *
         * @param kind the opened node kind
         */
        @Override
        public void startNode(@NotNull final SyntaxKind kind) {
            this.nodes.append(kind.qualifiedName()).append(',');
        }

        /**
         * Counts one significant token callback.
         *
         * @param kind the recorded token kind
         * @param firstIndex the first raw token index
         * @param count the represented raw-token count
         */
        @Override
        public void token(@NotNull final SyntaxKind kind, final int firstIndex, final int count) {
            this.tokens++;
        }

        /**
         * Accepts one balanced node finish.
         */
        @Override
        public void finishNode() {
        }

        /**
         * Returns the exact node sequence and significant-token callback count.
         *
         * @return the bounded replay summary
         */
        @NotNull
        @Override
        public String finish() {
            return "nodes=" + this.nodes + "tokens=" + this.tokens;
        }
    }

    /**
     * Throws from the first structural callback to verify direct sink exception propagation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ThrowingSink implements SyntaxSink<String> {

        /**
         * Rejects the first replayed node.
         *
         * @param kind the opened node kind
         * @throws IllegalStateException always with the test sentinel message
         */
        @Override
        public void startNode(@NotNull final SyntaxKind kind) {
            throw new IllegalStateException("sink boom");
        }

        /**
         * Accepts a token if replay reaches one.
         *
         * @param kind the recorded token kind
         * @param firstIndex the first raw token index
         * @param count the represented raw-token count
         */
        @Override
        public void token(@NotNull final SyntaxKind kind, final int firstIndex, final int count) {
        }

        /**
         * Accepts a node finish if replay reaches one.
         */
        @Override
        public void finishNode() {
        }

        /**
         * Returns an unreachable sentinel result.
         *
         * @return the unreachable result
         */
        @NotNull
        @Override
        public String finish() {
            return "unreachable";
        }
    }

    /**
     * Violates the sink result contract to exercise the parser facade's defensive null check.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("NullMethodReturnViolation")
    private static final class NullFinishingSink implements SyntaxSink<String> {

        /**
         * Accepts one node start without retaining it.
         *
         * @param kind the opened node kind
         */
        @Override
        public void startNode(@NotNull final SyntaxKind kind) {
        }

        /**
         * Accepts one significant token without retaining it.
         *
         * @param kind the recorded token kind
         * @param firstIndex the first raw token index
         * @param count the represented raw-token count
         */
        @Override
        public void token(@NotNull final SyntaxKind kind, final int firstIndex, final int count) {
        }

        /**
         * Accepts one node finish without retaining it.
         */
        @Override
        public void finishNode() {
        }

        /**
         * Returns {@code null} deliberately to violate the sink contract.
         *
         * @return {@code null}
         */
        @Nullable
        @Override
        public String finish() {
            return null;
        }
    }
}
