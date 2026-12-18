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

package de.splatgames.aether.nodes.pipeline.query;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.pipeline.PipelineCodes;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies cycle ordering, normalization, bounded rendering and diagnostics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class QueryCycleTest {

    @Test
    @DisplayName("public factory preserves constructor cycle content and validation")
    void factoryPreservesContentAndValidation() {
        final QueryCycle constructed = threeFrameCycle();
        final QueryCycle created = QueryCycle.of(constructed.frames());

        assertAll(
                () -> assertThat(created.frames()).isEqualTo(constructed.frames()),
                () -> assertThat(created.normalized()).isEqualTo(constructed.normalized()),
                () -> assertThat(created.render()).isEqualTo(constructed.render()),
                () -> assertThatNullPointerException().isThrownBy(() -> QueryCycle.of(null))
                        .withMessage("frames"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> QueryCycle.of(List.of()))
                        .withMessage("a query cycle must contain at least one frame"));
    }

    @Test
    @DisplayName("two-member cycles normalize independently of entry member")
    void normalizesRotations() {
        final QueryDef<Integer, Integer> alpha = QueryDef.of("alpha", (context, key) -> key);
        final QueryDef<Integer, Integer> beta = QueryDef.of("beta", (context, key) -> key);
        final QueryFrame a = new QueryFrame(alpha, 1, "alpha(1)");
        final QueryFrame b = new QueryFrame(beta, 1, "beta(1)");
        final QueryCycle fromA = new QueryCycle(List.of(a, b));
        final QueryCycle fromB = new QueryCycle(List.of(b, a));

        assertAll(
                () -> assertThat(fromA.head()).isEqualTo(a),
                () -> assertThat(fromB.head()).isEqualTo(b),
                () -> assertThat(fromA.normalized()).containsExactly(a, b),
                () -> assertThat(fromB.normalized()).containsExactly(a, b),
                () -> assertThat(fromA.isCanonicalMember(alpha, 1)).isTrue(),
                () -> assertThat(fromA.isCanonicalMember(beta, 1)).isFalse(),
                () -> assertThat(fromA.frames()).isUnmodifiable());
    }

    @Test
    @DisplayName("equal descriptions normalize by the complete key independently of entry member")
    void normalizesEqualDescriptions() {
        final QueryDef<String, Integer> query = QueryDef.of("q", (context, key) -> 1);
        final String firstKey = "x".repeat(200) + "a";
        final String secondKey = "x".repeat(200) + "b";
        final QueryFrame first = new QueryFrame(query, firstKey, "q(" + "x".repeat(200) + ")");
        final QueryFrame second = new QueryFrame(query, secondKey, "q(" + "x".repeat(200) + ")");
        final QueryCycle fromFirst = new QueryCycle(List.of(first, second));
        final QueryCycle fromSecond = new QueryCycle(List.of(second, first));

        assertAll(
                () -> assertThat(fromFirst.normalized().getFirst()).isEqualTo(first),
                () -> assertThat(fromSecond.normalized().getFirst()).isEqualTo(first),
                () -> assertThat(fromFirst.isCanonicalMember(query, firstKey)).isTrue(),
                () -> assertThat(fromSecond.isCanonicalMember(query, firstKey)).isTrue());
    }

    @Test
    @DisplayName("indistinguishable members retain their supplied order without identity hashing")
    void indistinguishableMembersRetainTheirSuppliedOrder() {
        final QueryDef<SameTextKey, Integer> query = QueryDef.of("q", (context, key) -> 1);
        final SameTextKey firstKey = new SameTextKey();
        final SameTextKey secondKey = new SameTextKey();
        final QueryFrame first = new QueryFrame(query, firstKey, "q(same)");
        final QueryFrame second = new QueryFrame(query, secondKey, "q(same)");
        final QueryCycle fromFirst = new QueryCycle(List.of(first, second));
        final QueryCycle fromSecond = new QueryCycle(List.of(second, first));

        assertAll(
                () -> assertThat(fromFirst.normalized()).containsExactly(first, second),
                () -> assertThat(fromSecond.normalized()).containsExactly(second, first),
                () -> assertThat(fromFirst.isCanonicalMember(query, firstKey)).isTrue(),
                () -> assertThat(fromSecond.isCanonicalMember(query, secondKey)).isTrue());
    }

    @Test
    @DisplayName("render closes a cycle without a trailing newline")
    void rendersLiteralChain() {
        final QueryCycle cycle = threeFrameCycle();

        assertThat(cycle.render()).isEqualTo("""
                cycle detected while alpha(1)
                  which requires beta(1)
                  which requires gamma(1)
                  which again requires alpha(1)""");
    }

    @Test
    @DisplayName("one hundred frames render with the documented middle elision")
    void renderElidesLargeCycle() {
        final QueryDef<Integer, Integer> definition = QueryDef.of("q", (context, key) -> key);
        final ArrayList<QueryFrame> frames = new ArrayList<>();
        for (int index = 0; index < 100; index++) {
            frames.add(new QueryFrame(definition, index, "q(" + index + ")"));
        }

        final String rendered = new QueryCycle(frames).render();

        assertAll(
                () -> assertThat(rendered.lines()).hasSize(65),
                () -> assertThat(rendered).contains("\n  ... 37 more\n"),
                () -> assertThat(rendered).startsWith("cycle detected while q(0)\n"),
                () -> assertThat(rendered).endsWith("  which again requires q(0)"));
    }

    @Test
    @DisplayName("cycle diagnostic carries AN0510 and requirement notes")
    void convertsToDiagnostic() {
        final QueryCycle cycle = threeFrameCycle();
        final Diagnostic diagnostic = cycle.toDiagnostic(Span.of(0, 2, 3));

        assertAll(
                () -> assertThat(diagnostic.code()).isSameAs(PipelineCodes.QUERY_CYCLE),
                () -> assertThat(diagnostic.message().toPlainString())
                        .isEqualTo("cycle detected while alpha(1)"),
                () -> assertThat(diagnostic.anchorSpan()).isEqualTo(Span.of(0, 2, 3)),
                () -> assertThat(diagnostic.notes()).extracting(note -> note.message().toPlainString())
                        .containsExactly(
                                "which requires beta(1)",
                                "which requires gamma(1)",
                                "which again requires alpha(1)"));
    }

    @Test
    @DisplayName("cycle construction and membership reject invalid arguments")
    void rejectsInvalidArguments() {
        final QueryCycle cycle = threeFrameCycle();
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> new QueryCycle(null)).withMessage("frames"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new QueryCycle(List.of()))
                        .withMessage("a query cycle must contain at least one frame"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> cycle.isCanonicalMember(null, 1))
                        .withMessage("query"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> cycle.isCanonicalMember(cycle.head().query(), null))
                        .withMessage("key"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> cycle.toDiagnostic(null))
                        .withMessage("primary"));
    }

    /**
     * Supplies identity-distinct keys with the same diagnostic text.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SameTextKey {

        /**
         * Returns the fixed diagnostic text shared by every test key.
         *
         * @return the fixed text
         */
        @NotNull
        @Override
        public String toString() {
            return "same";
        }
    }

    /**
     * Builds a stable three-member cycle used by literal expectations.
     *
     * @return the alpha-beta-gamma cycle
     */
    @NotNull
    private static QueryCycle threeFrameCycle() {
        final QueryDef<Integer, Integer> alpha = QueryDef.of("alpha", (context, key) -> key);
        final QueryDef<Integer, Integer> beta = QueryDef.of("beta", (context, key) -> key);
        final QueryDef<Integer, Integer> gamma = QueryDef.of("gamma", (context, key) -> key);
        return new QueryCycle(List.of(
                new QueryFrame(alpha, 1, "alpha(1)"),
                new QueryFrame(beta, 1, "beta(1)"),
                new QueryFrame(gamma, 1, "gamma(1)")));
    }
}
