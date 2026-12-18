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

package de.splatgames.aether.nodes.preprocess.token;

import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.KindSpec;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable token-directive syntax configuration and validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenDirectiveSyntaxTest {

    /**
     * Foreign registry fixture.
     */
    @NotNull
    private static final EnumKinds<ForeignKind> FOREIGN = EnumKinds.of(ForeignKind.class);

    @Test
    @DisplayName("line-start syntax defaults to an empty splice set")
    void createsLineStartSyntax() {
        final TokenDirectiveSyntax syntax = TokenDirectiveSyntax.lineStart(MiniCpp.KINDS.kind(MiniCpp.Kind.HASH));

        assertAll(
                () -> assertThat(syntax.introducer()).isSameAs(MiniCpp.KINDS.kind(MiniCpp.Kind.HASH)),
                () -> assertThat(syntax.spliceTrivia().isEmpty()).isTrue(),
                () -> assertThat(syntax.toString()).isEqualTo(
                        "TokenDirectiveSyntax[lineStart `#`, splice 0 kinds]"));
    }

    @Test
    @DisplayName("syntax values compare and hash from stable kind ids")
    void comparesAndHashesDeterministically() {
        final KindSet trivia = KindSet.of(
                MiniCpp.KINDS.kind(MiniCpp.Kind.WHITESPACE),
                MiniCpp.KINDS.kind(MiniCpp.Kind.NEWLINE));
        final TokenDirectiveSyntax left = TokenDirectiveSyntax.lineStart(MiniCpp.KINDS.kind(MiniCpp.Kind.HASH))
                .withSpliceTrivia(trivia);
        final TokenDirectiveSyntax right = TokenDirectiveSyntax.lineStart(MiniCpp.KINDS.kind(MiniCpp.Kind.HASH))
                .withSpliceTrivia(trivia);

        assertAll(
                () -> assertThat(left).isEqualTo(right),
                () -> assertThat(left.hashCode()).isEqualTo(
                        31 * MiniCpp.KINDS.kind(MiniCpp.Kind.HASH).id() + trivia.hashCode()),
                () -> assertThat(left.toString()).isEqualTo(
                        "TokenDirectiveSyntax[lineStart `#`, splice 2 kinds]"));
    }

    @Test
    @DisplayName("directive introducers reject null, trivia, and EOF kinds")
    void rejectsInvalidIntroducers() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> TokenDirectiveSyntax.lineStart(null))
                        .withMessage("introducer"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> TokenDirectiveSyntax.lineStart(
                                MiniCpp.KINDS.kind(MiniCpp.Kind.WHITESPACE))),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> TokenDirectiveSyntax.lineStart(
                                MiniCpp.KINDS.kind(MiniCpp.Kind.EOF))));
    }

    @Test
    @DisplayName("splice sets reject significant and foreign kinds")
    void rejectsInvalidSpliceSets() {
        final TokenDirectiveSyntax syntax = TokenDirectiveSyntax.lineStart(MiniCpp.KINDS.kind(MiniCpp.Kind.HASH));

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> syntax.withSpliceTrivia(null))
                        .withMessage("kinds"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> syntax.withSpliceTrivia(
                                KindSet.of(MiniCpp.KINDS.kind(MiniCpp.Kind.IDENT)))),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> syntax.withSpliceTrivia(
                                KindSet.of(FOREIGN.kind(ForeignKind.TRIVIA)))));
    }

    /**
     * Declares one foreign trivia kind and required vocabulary roles.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum ForeignKind implements KindDeclaration {

        /**
         * Foreign trivia.
         */
        TRIVIA(KindSpec.trivia()),
        /**
         * Foreign error token.
         */
        UNKNOWN(KindSpec.errorToken()),
        /**
         * Foreign EOF.
         */
        EOF(KindSpec.eof()),
        /**
         * Foreign error node.
         */
        ERROR(KindSpec.errorNode());

        /**
         * Registration properties.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one declaration.
         *
         * @param spec the registration properties
         */
        ForeignKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns the registration properties.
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
