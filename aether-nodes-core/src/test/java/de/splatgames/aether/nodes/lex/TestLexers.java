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

package de.splatgames.aether.nodes.lex;

import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

/**
 * Provides deterministic hand-written and deliberately broken lexers shared by driver tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TestLexers {

    /**
     * Basic lossless lexer for identifiers, numbers, plus signs, trivia and unknown code points.
     */
    @NotNull
    static final Lexer SIMPLE = cx -> {
        final int current = cx.peekCodePoint();
        if (CharClass.ASCII_IDENT_START.contains(current)) {
            cx.eatWhile(CharClass.ASCII_IDENT_PART);
            return kind(LexKind.IDENT);
        }
        if (CharClass.ASCII_DIGIT.contains(current)) {
            cx.eatWhile(CharClass.ASCII_DIGIT);
            return kind(LexKind.NUMBER);
        }
        if (current == '+') {
            cx.advance();
            return kind(LexKind.PLUS);
        }
        if (current == '\r' || current == '\n') {
            cx.advance();
            if (current == '\r') {
                cx.eat('\n');
            }
            return kind(LexKind.NEWLINE);
        }
        if (CharClass.HORIZONTAL_SPACE.contains(current)) {
            cx.eatWhile(CharClass.HORIZONTAL_SPACE);
            return kind(LexKind.WHITESPACE);
        }
        cx.advanceCodePoint();
        return kind(LexKind.ERROR_TOKEN);
    };

    /**
     * Mode-aware lexer that pushes at an opening brace and pops at a closing brace.
     */
    @NotNull
    static final Lexer MODES = cx -> {
        final int current = cx.advance();
        if (current == '{') {
            cx.push(new Interpolation(cx.modes().depth()));
            return kind(LexKind.PLUS);
        }
        if (current == '}' && !cx.modes().isBase()) {
            cx.pop();
            return kind(LexKind.PLUS);
        }
        return kind(LexKind.IDENT);
    };

    /**
     * Lexer that emits one virtual token before every real source token.
     */
    @NotNull
    static final Lexer VIRTUALS = cx -> {
        cx.emitVirtual(kind(LexKind.INDENT));
        cx.advanceCodePoint();
        return kind(LexKind.IDENT);
    };

    /**
     * Prevents construction of the fixture holder.
     */
    private TestLexers() {
        throw new AssertionError("no instances");
    }

    /**
     * Resolves one shared declaration through the fixture registry.
     *
     * @param declaration the declaration to resolve
     * @return the registered syntax kind
     */
    @NotNull
    static SyntaxKind kind(@NotNull final LexKind declaration) {
        return LexKind.KINDS.kind(declaration);
    }

    /**
     * Creates an ad-hoc source unit for lexer tests.
     *
     * @param text the complete source contents
     * @return a new source unit named {@code test.lex}
     */
    @NotNull
    static SourceUnit unit(@NotNull final String text) {
        return SourceUnit.standalone(SourceText.of("test.lex", text));
    }

    /**
     * Returns a lexer that emits selected virtuals during finish.
     *
     * @param count the number of virtual tokens to emit
     * @return a stateless lexer with a finish callback
     */
    @NotNull
    static Lexer finishVirtuals(final int count) {
        return new FinishVirtualLexer(count);
    }

    /**
     * Returns a lexer whose callback runs a test action before returning an identifier kind.
     *
     * @param action the context action
     * @return a new stateless lexer wrapper
     */
    @NotNull
    static Lexer acting(@NotNull final ContextAction action) {
        return cx -> {
            action.run(cx);
            return kind(LexKind.IDENT);
        };
    }

    /**
     * Supplies the initial base mode used by mode-aware tests.
     *
     * @return a new base stack
     */
    @NotNull
    static ModeStack baseModes() {
        return ModeStack.of(new BaseMode());
    }

    /**
     * Emits a configured number of final virtual tokens.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FinishVirtualLexer implements Lexer {

        /**
         * Number of virtual tokens emitted during finish.
         */
        private final int count;

        /**
         * Creates the configured finish lexer.
         *
         * @param count the virtual-token count
         */
        private FinishVirtualLexer(final int count) {
            this.count = count;
        }

        /**
         * Delegates ordinary source scanning to {@link #SIMPLE}.
         *
         * @param cx the active context
         * @return the scanned kind
         */
        @NotNull
        @Override
        public SyntaxKind next(@NotNull final LexContext cx) {
            return SIMPLE.next(cx);
        }

        /**
         * Emits the configured number of indentation virtuals.
         *
         * @param cx the context at the range end
         */
        @Override
        public void finish(@NotNull final LexContext cx) {
            for (int index = 0; index < this.count; index++) {
                cx.emitVirtual(kind(LexKind.INDENT));
            }
        }
    }

    /**
     * Runs one test-specific context action.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface ContextAction {

        /**
         * Mutates or inspects one active callback context.
         *
         * @param context the active lexer context
         */
        void run(@NotNull final LexContext context);
    }

    /**
     * Supplies the ordinary fixture base mode.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record BaseMode() implements LexMode {
    }

    /**
     * Tracks nested interpolation depth structurally.
     *
     * @param depth the nesting depth captured at entry
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Interpolation(int depth) implements LexMode {
    }

    /**
     * Declares a second registry used to test foreign-kind rejection.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    enum ForeignKind implements KindDeclaration {

        /**
         * Foreign ordinary token.
         */
        TOKEN(KindSpec.token()),

        /**
         * Foreign error token.
         */
        ERROR_TOKEN(KindSpec.errorToken()),

        /**
         * Foreign EOF token.
         */
        EOF(KindSpec.eof()),

        /**
         * Foreign ordinary node.
         */
        ROOT(KindSpec.node()),

        /**
         * Foreign error node.
         */
        ERROR_NODE(KindSpec.errorNode());

        /**
         * Foreign enum mapping.
         */
        static final EnumKinds<ForeignKind> KINDS = EnumKinds.of(ForeignKind.class);

        /**
         * Immutable declaration properties.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one foreign declaration.
         *
         * @param spec the immutable properties
         */
        ForeignKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns the properties copied during registration.
         *
         * @return the immutable kind specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }
}
