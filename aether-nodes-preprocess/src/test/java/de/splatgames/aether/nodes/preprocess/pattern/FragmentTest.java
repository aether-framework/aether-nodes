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

package de.splatgames.aether.nodes.preprocess.pattern;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.Parsing;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies built-in token-tree, kind-set, and parser-backed fragments.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FragmentTest {

    @Test
    @DisplayName("token-tree fragments consume one leaf or complete delimiter group")
    void matchesOneTokenTree() {
        final Fragment fragment = Fragment.tokenTree();
        final TokenBuffer tokens = MiniRules.tokens("[a] b (");

        assertAll(
                () -> assertThat(fragment.name()).isEqualTo("tt"),
                () -> assertThat(fragment.match(tokens, 0, tokens.size() - 1, Cancellation.NONE)).isEqualTo(3),
                () -> assertThat(fragment.match(tokens, 4, tokens.size() - 1, Cancellation.NONE)).isEqualTo(5),
                () -> assertThat(fragment.match(tokens, 6, tokens.size() - 1, Cancellation.NONE))
                        .isEqualTo(tokens.size() - 1),
                () -> assertThat(fragment.toString()).isEqualTo("Fragment[tt]"),
                () -> assertThat(Fragment.tokenTree()).isSameAs(fragment));
    }

    @Test
    @DisplayName("kind fragments accept one configured non-delimiter token")
    void matchesKinds() {
        final Fragment ident = Fragment.kinds(
                "ident", KindSet.of(MiniRules.kind(MiniRules.Kind.IDENT)));
        final TokenBuffer tokens = MiniRules.tokens("a + [b]");

        assertAll(
                () -> assertThat(ident.match(tokens, 0, tokens.size() - 1, Cancellation.NONE)).isEqualTo(1),
                () -> assertThat(ident.match(tokens, 2, tokens.size() - 1, Cancellation.NONE))
                        .isEqualTo(Fragment.NO_MATCH),
                () -> assertThat(ident.match(tokens, 4, tokens.size() - 1, Cancellation.NONE))
                        .isEqualTo(Fragment.NO_MATCH),
                () -> assertThat(ident.toString()).isEqualTo("Fragment[ident]"),
                () -> assertThat(ident).isEqualTo(Fragment.kinds(
                        "ident", KindSet.of(MiniRules.kind(MiniRules.Kind.IDENT)))),
                () -> assertThatNullPointerException().isThrownBy(() -> Fragment.kinds(null,
                        KindSet.of(MiniRules.kind(MiniRules.Kind.IDENT)))));
    }

    @Test
    @DisplayName("parser fragments map significant counts through trivia to raw indices")
    void mapsParserCounts() {
        final TokenBuffer tokens = MiniRules.tokens("a + b ; c");
        final Fragment three = Fragment.of("three", (window, cancellation) -> 3);
        final Fragment expression = Fragment.of("expr", (window, cancellation) -> {
            final ParseResult<Integer> parsed = Parsing.parse(
                    window,
                    ParseOptions.defaults().withPartialInput(true).withCancellation(cancellation),
                    Diagnostics.create(),
                    MiniExpr::new,
                    MiniExpr::expression);
            return parsed.hasErrors() ? Fragment.NO_MATCH : parsed.endPosition();
        });

        assertAll(
                () -> assertThat(three.match(tokens, 0, tokens.size() - 1, Cancellation.NONE)).isEqualTo(5),
                () -> assertThat(expression.match(tokens, 0, tokens.size() - 1, Cancellation.NONE)).isEqualTo(5),
                () -> assertThat(Fragment.of("none", (window, cancellation) -> 0)
                        .match(tokens, 0, tokens.size() - 1, Cancellation.NONE)).isEqualTo(Fragment.NO_MATCH),
                () -> assertThat(Fragment.of("none", (window, cancellation) -> Fragment.NO_MATCH)
                        .match(tokens, 0, tokens.size() - 1, Cancellation.NONE)).isEqualTo(Fragment.NO_MATCH),
                () -> assertThatIllegalStateException().isThrownBy(() -> Fragment.of(
                        "bad", (window, cancellation) -> -2)
                        .match(tokens, 0, tokens.size() - 1, Cancellation.NONE)),
                () -> assertThatIllegalStateException().isThrownBy(() -> Fragment.of(
                        "bad", (window, cancellation) -> 99)
                        .match(tokens, 0, tokens.size() - 1, Cancellation.NONE)),
                () -> assertThat(expression.toString()).isEqualTo("Fragment[expr]"));
    }
}
