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

package de.splatgames.aether.nodes.kind;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bracket-pair validation and record value semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BracketPairTest {

    @Test
    @DisplayName("a pair retains distinct token kinds from one registry")
    void createsValidPair() {
        final SyntaxKind open = CalcKind.KINDS.kind(CalcKind.L_PAREN);
        final SyntaxKind close = CalcKind.KINDS.kind(CalcKind.R_PAREN);
        final BracketPair pair = new BracketPair(open, close);
        final BracketPair equal = new BracketPair(open, close);

        assertAll(
                () -> assertThat(pair.open()).isSameAs(open),
                () -> assertThat(pair.close()).isSameAs(close),
                () -> assertThat(pair).isEqualTo(equal),
                () -> assertThat(pair.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(pair).hasToString("BracketPair[open=L_PAREN, close=R_PAREN]"));
    }

    @Test
    @DisplayName("one kind cannot be both sides of a bracket pair")
    void rejectsIdenticalKinds() {
        final SyntaxKind open = CalcKind.KINDS.kind(CalcKind.L_PAREN);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> new BracketPair(open, open))
                .withMessage("bracket pair needs two distinct kinds: calckind:L_PAREN");
    }

    @Test
    @DisplayName("bracket kinds must belong to one registry")
    void rejectsDifferentRegistries() {
        final SyntaxKind open = KindRegistry.create().register("one", "OPEN", KindSpec.fixed("("));
        final SyntaxKind close = KindRegistry.create().register("two", "CLOSE", KindSpec.fixed(")"));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> new BracketPair(open, close))
                .withMessage("bracket kinds one:OPEN and two:CLOSE belong to different registries");
    }

    @Test
    @DisplayName("both bracket roles must be token kinds")
    void rejectsNodeKinds() {
        final KindRegistry registry = KindRegistry.create();
        final SyntaxKind openNode = registry.register("x", "OPEN", KindSpec.node());
        final SyntaxKind closeToken = registry.register("x", "CLOSE", KindSpec.fixed(")"));
        final SyntaxKind openToken = registry.register("x", "L", KindSpec.fixed("("));
        final SyntaxKind closeNode = registry.register("x", "R", KindSpec.node());

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new BracketPair(openNode, closeToken))
                        .withMessage("bracket kind x:OPEN is not a token kind"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new BracketPair(openToken, closeNode))
                        .withMessage("bracket kind x:R is not a token kind"));
    }

    @Test
    @DisplayName("null bracket roles are rejected in component order")
    void rejectsNullKinds() {
        final SyntaxKind open = CalcKind.KINDS.kind(CalcKind.L_PAREN);
        final SyntaxKind close = CalcKind.KINDS.kind(CalcKind.R_PAREN);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new BracketPair(null, close))
                        .withMessage("open"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new BracketPair(open, null))
                        .withMessage("close"));
    }
}
