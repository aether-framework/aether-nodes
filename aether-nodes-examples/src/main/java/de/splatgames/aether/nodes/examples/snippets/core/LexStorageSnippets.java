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

package de.splatgames.aether.nodes.examples.snippets.core;

import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.LexMode;
import de.splatgames.aether.nodes.lex.ModeStack;
import de.splatgames.aether.nodes.lex.ModeTable;
import de.splatgames.aether.nodes.lex.TextChecks;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Supplies complete token-storage examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LexStorageSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private LexStorageSnippets() {
    }

    /**
     * Builds and queries a lossless token buffer.
     *
     * @return token count, first spelling and first flags
     */
    @NotNull
    public static List<Object> buildTokenBuffer() {
        // @formatter:off
        // @start region="buildTokenBuffer"
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("example.expr", "sum + 1"));
        final TokenBuffer tokens = TokenBuffer.builder(unit, ExampleKind.KINDS.vocabulary())
                .add(ExampleKind.KINDS.kind(ExampleKind.IDENT), 0, 0)
                .add(ExampleKind.KINDS.kind(ExampleKind.WHITESPACE), 3, 0)
                .add(ExampleKind.KINDS.kind(ExampleKind.PLUS), 4, 0)
                .add(ExampleKind.KINDS.kind(ExampleKind.WHITESPACE), 5, 0)
                .add(ExampleKind.KINDS.kind(ExampleKind.NUMBER), 6, 0)
                .build(7);
        return List.of(tokens.size(), tokens.text(0), tokens.flags(0));
        // @end
        // @formatter:on
    }

    /**
     * Produces and verifies the exact dump of a tiny sub-range buffer.
     *
     * @return the dump and whether it equals the literal golden
     */
    @NotNull
    public static List<Object> tokenBufferDump() {
        // @formatter:off
        // @start region="tokenBufferDump"
        final TokenBuffer tokens = tinyBuffer();
        final String dump = tokens.dump();
        return List.of(dump, "IDENT@1..2 \"x\" [JOINT_WITH_NEXT]\nEOF@2..2 \"\"\n".equals(dump));
        // @end
        // @formatter:on
    }

    /**
     * Creates a two-token view followed by synthetic EOF.
     *
     * @return slice size, first spelling and contiguity
     */
    @NotNull
    public static List<Object> tokenBufferSlice() {
        // @formatter:off
        // @start region="tokenBufferSlice"
        final TokenInput slice = sampleBuffer().slice(1, 3);
        final int tokensIncludingSyntheticEof = slice.size();
        final String firstText = slice.text(0);
        return List.of(tokensIncludingSyntheticEof, firstText, slice.isContiguous());
        // @end
        // @formatter:on
    }

    /**
     * Reuses a shifted token tail after relexing an edited prefix.
     *
     * @return token count, widened prefix spelling and copied final spelling
     */
    @NotNull
    public static List<Object> appendShiftedTail() {
        // @formatter:off
        // @start region="appendShiftedTail"
        final TokenBuffer previous = sampleBuffer();
        final SourceUnit edited = SourceUnit.standalone(SourceText.of("slice.expr", "ab+b"));
        final TokenBuffer tokens = TokenBuffer.builder(edited, ExampleKind.KINDS.vocabulary())
                .add(ExampleKind.KINDS.kind(ExampleKind.IDENT), 0, 0)
                .appendShifted(previous, 1, previous.size(), 1)
                .build(4);
        return List.of(tokens.size(), tokens.text(0), tokens.text(2));
        // @end
        // @formatter:on
    }

    /**
     * Composes an ASCII identifier-start class with one sigil.
     *
     * @return letter, sigil and EOF membership
     */
    @NotNull
    public static List<Object> charClassCompose() {
        // @formatter:off
        // @start region="charClassCompose"
        final CharClass sigilStart = CharClass.ASCII_IDENT_START.or(CharClass.of("$"));
        final boolean letter = sigilStart.contains('A');
        final boolean sigil = sigilStart.contains('$');
        final boolean endOfInput = sigilStart.contains(-1);
        return List.of(letter, sigil, endOfInput);
        // @end
        // @formatter:on
    }

    /**
     * Finds a bidi override in the comment portion of a string.
     *
     * @return control offset and code point
     */
    @NotNull
    public static List<Object> textFlowCheck() {
        // @formatter:off
        // @start region="textFlowCheck"
        final String comment = "safe " + Character.toString(0x202E) + "hidden";
        final int controlOffset = TextChecks.findTextFlowControl(comment, 5, comment.length());
        final String spelling = comment.substring(controlOffset, controlOffset + 1);
        return List.of(controlOffset, spelling.codePointAt(0));
        // @end
        // @formatter:on
    }

    /**
     * Pushes, pops and interns structural lexer-mode frames.
     *
     * @return restored equality, nested state and restored top frame
     */
    @NotNull
    public static List<Object> lexModes() {
        // @formatter:off
        // @start region="lexModes"
        record Interpolation(int braceDepth) implements LexMode { }
        final ModeStack base = ModeStack.of(new Interpolation(0));
        final ModeStack nested = base.push(new Interpolation(1));
        final ModeStack restored = nested.pop();
        final ModeTable modes = ModeTable.create(base);
        final int state = modes.intern(nested);
        return List.of(restored.equals(base), state, modes.stack(state).top());
        // @end
        // @formatter:on
    }

    /**
     * Builds a buffer whose selected slice contains two real tokens.
     *
     * @return a three-token buffer plus EOF
     */
    @NotNull
    private static TokenBuffer sampleBuffer() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("slice.expr", "a+b"));
        return TokenBuffer.builder(unit, ExampleKind.KINDS.vocabulary())
                .add(ExampleKind.KINDS.kind(ExampleKind.IDENT), 0, 0)
                .add(ExampleKind.KINDS.kind(ExampleKind.PLUS), 1, 0)
                .add(ExampleKind.KINDS.kind(ExampleKind.IDENT), 2, 0)
                .build(3);
    }

    /**
     * Builds a sub-range buffer whose first token is not at line start.
     *
     * @return a single-token buffer plus EOF
     */
    @NotNull
    private static TokenBuffer tinyBuffer() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("tiny.expr", " x"));
        return TokenBuffer.builder(unit, ExampleKind.KINDS.vocabulary(), 1)
                .add(ExampleKind.KINDS.kind(ExampleKind.IDENT), 1, 0)
                .build(2);
    }

    /**
     * Declares the compact language used by token-storage snippets.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum ExampleKind implements KindDeclaration {

        /**
         * Identifier token.
         */
        IDENT(KindSpec.token()),

        /**
         * Number token.
         */
        NUMBER(KindSpec.token()),

        /**
         * Addition token.
         */
        PLUS(KindSpec.fixed("+")),

        /**
         * Whitespace trivia.
         */
        WHITESPACE(KindSpec.trivia()),

        /**
         * Required error token.
         */
        ERROR_TOKEN(KindSpec.errorToken()),

        /**
         * Required EOF token.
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
         * Enum-to-kind mapping and vocabulary.
         */
        private static final EnumKinds<ExampleKind> KINDS = EnumKinds.of(ExampleKind.class);

        /**
         * Immutable properties copied into the registry.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one declaration.
         *
         * @param spec the immutable properties
         */
        ExampleKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns the properties copied into the registry.
         *
         * @return the immutable specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }
}
