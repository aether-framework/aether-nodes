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

package de.splatgames.aether.nodes.ide.relex;

import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.ModeTable;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies incremental-relex result metadata.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RelexResultTest {

    /**
     * Test vocabulary shared with the verifier tests.
     */
    @NotNull
    static final EnumKinds<TestKind> KINDS = EnumKinds.of(TestKind.class);

    @Test
    @DisplayName("accessors expose the validated result metadata")
    void exposesMetadata() {
        final TokenBuffer tokens = buffer("a", true, true, 0, 2);
        final RelexResult result = new RelexResult(tokens, 0, 3, 2, false, true);

        assertThat(result.tokens()).isSameAs(tokens);
        assertThat(result.firstChanged()).isZero();
        assertThat(result.removed()).isEqualTo(3);
        assertThat(result.inserted()).isEqualTo(2);
        assertThat(result.resynchronized()).isFalse();
        assertThat(result.incremental()).isTrue();
        assertThat(result.toString()).isEqualTo(
                "RelexResult[tokens=2, firstChanged=0, removed=3, inserted=2, "
                        + "resynchronized=false, incremental=true]");
    }

    @Test
    @DisplayName("the constructor rejects null tokens and negative counts")
    void rejectsInvalidMetadata() {
        final TokenBuffer tokens = buffer("a", false, false, 0, -1);

        assertThatNullPointerException()
                .isThrownBy(() -> new RelexResult(null, 0, 0, 0, false, false))
                .withMessage("tokens");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new RelexResult(tokens, -1, 0, 0, false, false))
                .withMessage("firstChanged must be non-negative: -1");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new RelexResult(tokens, 0, -1, 0, false, false))
                .withMessage("removed must be non-negative: -1");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new RelexResult(tokens, 0, 0, -1, false, false))
                .withMessage("inserted must be non-negative: -1");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new RelexResult(tokens, 2, 0, 1, false, false))
                .withMessage("changed interval 2 + 1 exceeds token count 2");
    }

    /**
     * Builds a one-token buffer with selectable incremental columns.
     *
     * @param text the source spelling; the first token covers it
     * @param states whether to record states
     * @param lookahead whether to record lookahead
     * @param state the state recorded on the token
     * @param lookaheadEnd the token lookahead end, or {@code -1} for the token end
     * @return the complete test token buffer
     */
    @NotNull
    static TokenBuffer buffer(@NotNull final String text, final boolean states, final boolean lookahead,
                              final int state, final int lookaheadEnd) {
        final SourceUnit unit = unit("result", text);
        final TokenBuffer.Builder builder = TokenBuffer.builder(unit, KINDS.vocabulary());
        if (states) {
            builder.recordStates(ModeTable.create(LexOptions.defaults().initialModes()));
        }
        if (lookahead) {
            builder.recordLookahead();
        }
        builder.add(KINDS.kind(TestKind.IDENT), 0, 0, states ? state : ModeTable.UNINTERNED,
                lookahead ? lookaheadEnd : -1);
        return builder.build(unit.length());
    }

    /**
     * Creates a standalone source unit with a selected display name.
     *
     * @param name the source name
     * @param text the complete source text
     * @return a fresh standalone unit
     */
    @NotNull
    static SourceUnit unit(@NotNull final String name, @NotNull final String text) {
        return SourceUnit.standalone(SourceText.of(name, text));
    }

    /**
     * Declares the minimal vocabulary used by result and verifier tests.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    enum TestKind implements KindDeclaration {

        /**
         * Identifier token.
         */
        IDENT(KindSpec.token()),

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
         * Root node.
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
         * Creates one test declaration.
         *
         * @param spec the immutable properties
         */
        TestKind(@NotNull final KindSpec spec) {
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
}
