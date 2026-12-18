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

package de.splatgames.aether.nodes.benchmarks.ide;

import de.splatgames.aether.nodes.benchmarks.inputs.BenchmarkInputs;
import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.relex.IncrementalRelexer;
import de.splatgames.aether.nodes.ide.relex.RelexResult;
import de.splatgames.aether.nodes.ide.relex.TextDelta;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.LexContext;
import de.splatgames.aether.nodes.lex.LexMode;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.ModeStack;
import de.splatgames.aether.nodes.lex.ModeTable;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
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
import org.openjdk.jmh.annotations.Warmup;

import java.util.Objects;

/**
 * Compares incremental relexing with full tokenization after representative single-character edits.
 *
 * <p>The benchmark lexer recognizes configuration-like input and has a non-restartable string mode. Start and middle
 * edits exercise synchronization, while end insertion and the unclosed-quote edit exercise no-synchronization paths.
 * Trial setup, including initial tokenization, is excluded from measurements.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class RelexBenchmark {

    /**
     * Enum mapping and complete benchmark vocabulary.
     */
    @NotNull
    private static final EnumKinds<BenchmarkKind> KINDS = EnumKinds.of(BenchmarkKind.class);

    /**
     * Stateless benchmark lexer with a non-restartable string mode.
     */
    @NotNull
    private static final Lexer LEXER = new BenchmarkLexer();

    /**
     * Requested minimum source length in UTF-16 code units.
     */
    @Param({"102400", "1048576"})
    public int size = 102_400;

    /**
     * Edit location or behavior selected for this trial.
     */
    @NotNull
    @Param({"START", "MIDDLE", "END", "UNCLOSED_QUOTE"})
    public String edit = "START";

    /**
     * Relexer configured with the trial's private mode table.
     */
    @NotNull
    private IncrementalRelexer relexer = createRelexer();

    /**
     * Tokenization of the unedited source.
     */
    @NotNull
    private TokenBuffer previous = this.relexer.tokenize(unit("original.cfg", ""));

    /**
     * Edited source prepared for both measured operations.
     */
    @NotNull
    private SourceUnit changed = unit("changed.cfg", "");

    /**
     * Delta describing the prepared edit.
     */
    @NotNull
    private TextDelta delta = new TextDelta(0, 0, 0);

    /**
     * Creates state for the JMH harness.
     */
    public RelexBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Generates and tokenizes the original source, then prepares one edited source and its delta.
     *
     * @throws IllegalArgumentException if {@link #edit} is unknown or the unclosed-quote input has no closing quote
     */
    @Setup(Level.Trial)
    public void setUp() {
        final String original = BenchmarkInputs.config(this.size);
        final TextReplacement replacement = switch (this.edit) {
            case "START" -> insertion(0);
            case "MIDDLE" -> insertion(original.length() / 2);
            case "END" -> insertion(original.length());
            case "UNCLOSED_QUOTE" -> {
                final int offset = closingQuoteAtOrAfter(original, original.length() / 2);
                yield new TextReplacement(TextRange.of(offset, offset + 1), "");
            }
            default -> throw new IllegalArgumentException("unknown edit " + this.edit);
        };

        this.relexer = createRelexer();
        this.previous = this.relexer.tokenize(unit("original.cfg", original));
        this.changed = unit("changed.cfg", replacement.applyTo(original));
        this.delta = TextDelta.of(replacement);
    }

    /**
     * Incrementally relexes the prepared edit.
     *
     * @return the complete result, including whether relexing ran incrementally and reused a suffix
     */
    @NotNull
    @Benchmark
    public RelexResult incremental() {
        return this.relexer.relex(this.previous, this.changed, this.delta);
    }

    /**
     * Fully tokenizes the prepared edited source.
     *
     * @return the fully tokenized buffer
     */
    @NotNull
    @Benchmark
    public TokenBuffer full() {
        return this.relexer.tokenize(this.changed);
    }

    /**
     * Creates an insertion of one identifier character at an offset.
     *
     * @param offset the insertion offset
     * @return the insertion replacement
     */
    @NotNull
    private static TextReplacement insertion(final int offset) {
        return new TextReplacement(TextRange.of(offset, offset), "x");
    }

    /**
     * Finds the first closing quote at or after an offset according to the benchmark lexer's alternating quote mode.
     *
     * @param text the complete original text
     * @param minimum the minimum returned offset
     * @return the offset of the selected closing quote
     * @throws IllegalArgumentException if no closing quote follows {@code minimum}
     */
    private static int closingQuoteAtOrAfter(@NotNull final String text, final int minimum) {
        boolean inString = false;
        boolean inComment = false;
        for (int offset = 0; offset < text.length(); offset++) {
            final char character = text.charAt(offset);
            if (inComment) {
                inComment = character != '\n';
            } else if (inString && character == '"') {
                if (offset >= minimum) {
                    return offset;
                }
                inString = false;
            } else if (!inString && character == '#') {
                inComment = true;
            } else if (!inString && character == '"') {
                inString = true;
            }
        }
        throw new IllegalArgumentException("no closing quote at or after " + minimum);
    }

    /**
     * Creates one relexer with independent mode-state interning.
     *
     * @return a relexer ready for one benchmark trial
     */
    @NotNull
    private static IncrementalRelexer createRelexer() {
        final LexOptions defaults = LexOptions.defaults();
        final ModeTable states = ModeTable.create(defaults.initialModes());
        return IncrementalRelexer.of(LEXER, KINDS.vocabulary(), defaults.withStates(states).withLookahead(true));
    }

    /**
     * Creates one standalone benchmark source unit.
     *
     * @param name the source name
     * @param text the complete source contents
     * @return a standalone source unit
     */
    @NotNull
    private static SourceUnit unit(@NotNull final String name, @NotNull final String text) {
        return SourceUnit.standalone(SourceText.of(name, text));
    }

    /**
     * Resolves one declaration to its interned syntax kind.
     *
     * @param declaration the declaration to resolve
     * @return the interned benchmark kind
     */
    @NotNull
    private static SyntaxKind kind(@NotNull final BenchmarkKind declaration) {
        return KINDS.kind(declaration);
    }

    /**
     * Declares the complete benchmark language vocabulary.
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
         * Decimal number token.
         */
        NUMBER(KindSpec.token()),

        /**
         * Punctuation or operator token.
         */
        SYMBOL(KindSpec.token()),

        /**
         * Opening or closing string quote.
         */
        STRING_QUOTE(KindSpec.token()),

        /**
         * Run of string contents.
         */
        STRING_TEXT(KindSpec.token()),

        /**
         * Horizontal-space trivia.
         */
        WHITESPACE(KindSpec.trivia()),

        /**
         * Newline trivia.
         */
        NEWLINE(KindSpec.trivia()),

        /**
         * Line-comment trivia.
         */
        COMMENT(KindSpec.comment()),

        /**
         * Required error token.
         */
        ERROR_TOKEN(KindSpec.errorToken()),

        /**
         * Required end-of-file token.
         */
        EOF(KindSpec.eof()),

        /**
         * Ordinary root node.
         */
        ROOT(KindSpec.node()),

        /**
         * Required error node.
         */
        ERROR_NODE(KindSpec.errorNode());

        /**
         * Immutable declaration properties.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one declaration.
         *
         * @param spec the immutable declaration properties
         */
        BenchmarkKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns the declaration properties.
         *
         * @return the immutable kind specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }

    /**
     * Marks scanning inside a quoted string.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record StringMode() implements LexMode {
    }

    /**
     * Scans the generated configuration language without source-dependent mutable state.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class BenchmarkLexer implements Lexer {

        /**
         * Creates the stateless benchmark lexer.
         */
        private BenchmarkLexer() {
        }

        /**
         * Scans one token according to the current mode.
         *
         * @param cx the active lexer context
         * @return the consumed token kind
         * @throws NullPointerException if {@code cx} is {@code null}
         */
        @NotNull
        @Override
        public SyntaxKind next(@NotNull final LexContext cx) {
            Objects.requireNonNull(cx, "cx");
            if (cx.mode() instanceof StringMode) {
                return scanString(cx);
            }
            return scanBase(cx);
        }

        /**
         * Allows restart only in the base mode.
         *
         * @param modes the candidate pre-token mode stack
         * @return {@code true} when the stack contains only its base frame
         * @throws NullPointerException if {@code modes} is {@code null}
         */
        @Override
        public boolean isRestartable(@NotNull final ModeStack modes) {
            Objects.requireNonNull(modes, "modes");
            return modes.isBase();
        }

        /**
         * Scans one token in base mode.
         *
         * @param cx the active lexer context
         * @return the consumed token kind
         */
        @NotNull
        private static SyntaxKind scanBase(@NotNull final LexContext cx) {
            if (cx.eat('"')) {
                cx.push(new StringMode());
                return kind(BenchmarkKind.STRING_QUOTE);
            }
            if (cx.eatIf(CharClass.ASCII_IDENT_START)) {
                cx.eatWhile(CharClass.ASCII_IDENT_PART);
                return kind(BenchmarkKind.IDENT);
            }
            if (cx.eatIf(CharClass.ASCII_DIGIT)) {
                cx.eatWhile(CharClass.ASCII_DIGIT);
                return kind(BenchmarkKind.NUMBER);
            }
            if (cx.eatIf(CharClass.HORIZONTAL_SPACE)) {
                cx.eatWhile(CharClass.HORIZONTAL_SPACE);
                return kind(BenchmarkKind.WHITESPACE);
            }
            final int current = cx.peek();
            if (current == '\r' || current == '\n') {
                cx.advance();
                if (current == '\r') {
                    cx.eat('\n');
                }
                return kind(BenchmarkKind.NEWLINE);
            }
            if (cx.eat('#')) {
                cx.eatUntil('\n');
                return kind(BenchmarkKind.COMMENT);
            }
            cx.advanceCodePoint();
            return kind(BenchmarkKind.SYMBOL);
        }

        /**
         * Scans a closing quote or a maximal run of string contents.
         *
         * @param cx the active lexer context
         * @return the consumed string token kind
         */
        @NotNull
        private static SyntaxKind scanString(@NotNull final LexContext cx) {
            if (cx.eat('"')) {
                cx.pop();
                return kind(BenchmarkKind.STRING_QUOTE);
            }
            do {
                cx.advance();
            } while (!cx.atEnd() && cx.peek() != '"');
            return kind(BenchmarkKind.STRING_TEXT);
        }
    }
}
