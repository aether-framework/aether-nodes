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

import de.splatgames.aether.nodes.kind.SyntaxKind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies token value validation and structural semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenTest {

    @Test
    @DisplayName("ordinary token exposes components and half-open length")
    void exposesComponentsAndLength() {
        final SyntaxKind kind = LexKind.KINDS.kind(LexKind.IDENT);
        final Token token = new Token(kind, 3, 5, 9);

        assertAll(
                () -> assertThat(token.kind()).isSameAs(kind),
                () -> assertThat(token.index()).isEqualTo(3),
                () -> assertThat(token.start()).isEqualTo(5),
                () -> assertThat(token.end()).isEqualTo(9),
                () -> assertThat(token.length()).isEqualTo(4),
                () -> assertThat(token.isMissing()).isFalse());
    }

    @Test
    @DisplayName("index minus one marks a missing zero-width token")
    void marksMissingToken() {
        final Token token = new Token(LexKind.KINDS.kind(LexKind.IDENT), -1, 7, 7);

        assertAll(
                () -> assertThat(token.isMissing()).isTrue(),
                () -> assertThat(token.length()).isZero());
    }

    @Test
    @DisplayName("token rejects null kind and invalid index or range values")
    void rejectsInvalidValues() {
        final SyntaxKind kind = LexKind.KINDS.kind(LexKind.IDENT);
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> new Token(null, 0, 0, 0))
                        .withMessage("kind"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new Token(kind, -2, 0, 0))
                        .withMessageContaining("-2"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new Token(kind, 0, -1, 0))
                        .withMessageContaining("-1"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new Token(kind, 0, 3, 2))
                        .withMessageContaining("3"));
    }

    @Test
    @DisplayName("record equality hash and string include every component")
    void hasStructuralRecordSemantics() {
        final SyntaxKind kind = LexKind.KINDS.kind(LexKind.NUMBER);
        final Token first = new Token(kind, 1, 2, 4);
        final Token equal = new Token(kind, 1, 2, 4);

        assertAll(
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(first).hasToString(
                        "Token[kind=" + kind + ", index=1, start=2, end=4]"));
    }
}
