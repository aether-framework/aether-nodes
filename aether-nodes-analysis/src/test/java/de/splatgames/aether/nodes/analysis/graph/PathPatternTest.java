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

package de.splatgames.aether.nodes.analysis.graph;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static de.splatgames.aether.nodes.analysis.graph.TestLabels.Ab.A;
import static de.splatgames.aether.nodes.analysis.graph.TestLabels.Ab.B;
import static de.splatgames.aether.nodes.analysis.graph.TestLabels.Label.NAMED_IMPORT;
import static de.splatgames.aether.nodes.analysis.graph.TestLabels.Label.PARENT;
import static de.splatgames.aether.nodes.analysis.graph.TestLabels.Label.STAR_IMPORT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies path-pattern construction, value semantics, limits and iterative operations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PathPatternTest {

    /**
     * Stack size used to prove that pattern operations do not recurse over input shape.
     */
    private static final long SMALL_STACK_BYTES = 256L * 1_024L;

    /**
     * Maximum wait for a bounded small-stack operation.
     */
    private static final long JOIN_MILLIS = 60_000L;

    @Test
    @DisplayName("the empty path pattern is shared, size one and rendered as parentheses")
    void emptyIsSharedAndHasSizeOne() {
        final PathPattern<TestLabels.Ab> first = PathPattern.empty();
        final PathPattern<TestLabels.Ab> second = PathPattern.empty();

        assertAll(
                () -> assertThat(first).isSameAs(second),
                () -> assertThat(first.size()).isEqualTo(1),
                () -> assertThat(first).hasToString("()"));
    }

    @Test
    @DisplayName("a label equals every singleton any-of construction")
    void labelEqualsSingletonAnyOf() {
        final PathPattern<TestLabels.Ab> label = PathPattern.label(A);
        final PathPattern<TestLabels.Ab> singleton = PathPattern.anyOf(A);
        final PathPattern<TestLabels.Ab> duplicate = PathPattern.anyOf(A, A);

        assertAll(
                () -> assertThat(label).isEqualTo(singleton).isEqualTo(duplicate),
                () -> assertThat(label.hashCode()).isEqualTo(singleton.hashCode()).isEqualTo(duplicate.hashCode()),
                () -> assertThat(label).hasToString("A"));
    }

    @Test
    @DisplayName("a single-label pattern rejects a null label with the parameter name")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void labelRejectsNullLabel() {
        assertThatNullPointerException()
                .isThrownBy(() -> PathPattern.label((TestLabels.Ab) null))
                .withMessage("label");
    }

    @Test
    @DisplayName("any-of sorts by ordinal and removes duplicates")
    void anyOfSortsAndDeduplicates() {
        final PathPattern<TestLabels.Ab> pattern = PathPattern.anyOf(B, A, B);

        assertAll(
                () -> assertThat(pattern).hasToString("(A | B)"),
                () -> assertThat(pattern).isEqualTo(PathPattern.anyOf(A, B)));
    }

    @Test
    @DisplayName("any-of rejects an empty label array")
    void anyOfRejectsNoLabels() {
        assertThatIllegalArgumentException()
                .isThrownBy(PathPattern::<TestLabels.Ab>anyOf)
                .withMessage("anyOf needs at least one label");
    }

    @Test
    @DisplayName("any-of rejects a null label array")
    void anyOfRejectsNullArray() {
        assertThatNullPointerException()
                .isThrownBy(() -> PathPattern.anyOf((TestLabels.Ab[]) null))
                .withMessage("labels");
    }

    @Test
    @DisplayName("any-of reports the index of a null label")
    void anyOfRejectsNullElement() {
        assertThatNullPointerException()
                .isThrownBy(() -> PathPattern.anyOf(A, null))
                .withMessage("labels[1]");
    }

    @Test
    @DisplayName("any-of snapshots the caller's array before storing labels")
    void anyOfCopiesTheCallerArray() {
        final TestLabels.Ab[] labels = {B, A};
        final PathPattern<TestLabels.Ab> pattern = PathPattern.anyOf(labels);

        labels[0] = A;
        labels[1] = A;

        assertThat(pattern).hasToString("(A | B)");
    }

    @Test
    @DisplayName("binary combinators reject null operands with their parameter names")
    void combinatorsRejectNull() {
        final PathPattern<TestLabels.Ab> pattern = PathPattern.label(A);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> pattern.then(null))
                        .withMessage("next"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> pattern.or(null))
                        .withMessage("alternative"));
    }

    @Test
    @DisplayName("regex rendering applies the documented precedence and postfix rules")
    void rendersRegexForms() {
        assertAll(
                () -> assertThat(PathPattern.label(PARENT).star()
                        .then(PathPattern.anyOf(NAMED_IMPORT, STAR_IMPORT).optional()))
                        .hasToString("PARENT* (NAMED_IMPORT | STAR_IMPORT)?"),
                () -> assertThat(PathPattern.label(A).or(PathPattern.label(B)).then(PathPattern.label(A)))
                        .hasToString("(A | B) A"),
                () -> assertThat(PathPattern.label(A).then(PathPattern.label(B)).star())
                        .hasToString("(A B)*"),
                () -> assertThat(PathPattern.label(A).or(PathPattern.label(B)).plus())
                        .hasToString("(A | B)+"),
                () -> assertThat(PathPattern.<TestLabels.Ab>empty().star()).hasToString("()*"),
                () -> assertThat(PathPattern.label(A).or(PathPattern.label(B).then(PathPattern.label(A))))
                        .hasToString("A | B A"),
                () -> assertThat(PathPattern.label(A).star().optional()).hasToString("A*?"));
    }

    @Test
    @DisplayName("expanded sizes count a shared operand once per occurrence")
    void sizesCountSharedOperandsPerOccurrence() {
        final PathPattern<TestLabels.Ab> pair = PathPattern.label(A).then(PathPattern.label(A));
        final PathPattern<TestLabels.Ab> doubled = pair.then(pair);

        assertAll(
                () -> assertThat(pair.size()).isEqualTo(3),
                () -> assertThat(doubled.size()).isEqualTo(7),
                () -> assertThat(doubled.star().size()).isEqualTo(8));
    }

    @Test
    @DisplayName("the pattern-size limit accepts 4096 nodes and rejects one or more above it")
    void sizeLimitAtAndOverTheBound() {
        PathPattern<TestLabels.Ab> pattern = PathPattern.label(A);
        for (int iteration = 0; iteration < 11; iteration++) {
            pattern = pattern.then(pattern);
        }
        final PathPattern<TestLabels.Ab> size4095 = pattern;
        final PathPattern<TestLabels.Ab> size4096 = size4095.star();

        assertAll(
                () -> assertThat(size4095.size()).isEqualTo(4_095),
                () -> assertThat(size4096.size()).isEqualTo(4_096),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(size4096::star)
                        .withMessage("path pattern too large: 4097 nodes, at most 4096"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> size4095.then(size4095))
                        .withMessage("path pattern too large: 8191 nodes, at most 4096"));
    }

    @Test
    @DisplayName("pattern equality follows construction structure rather than language equivalence")
    void equalityIsStructural() {
        final PathPattern<TestLabels.Ab> union = PathPattern.label(A).or(PathPattern.label(B));
        final PathPattern<TestLabels.Ab> set = PathPattern.anyOf(A, B);
        final PathPattern<TestLabels.Ab> ab = PathPattern.label(A).then(PathPattern.label(B));
        final PathPattern<TestLabels.Ab> ba = PathPattern.label(B).then(PathPattern.label(A));
        final PathPattern<TestLabels.Ab> leftGrouped = ab.then(PathPattern.label(A));
        final PathPattern<TestLabels.Ab> rightGrouped = PathPattern.label(A).then(
                PathPattern.label(B).then(PathPattern.label(A)));

        assertAll(
                () -> assertThat(union).isNotEqualTo(set),
                () -> assertThat(ab).isNotEqualTo(ba),
                () -> assertThat(leftGrouped).hasToString("A B A"),
                () -> assertThat(rightGrouped).hasToString("A B A"),
                () -> assertThat(leftGrouped).isNotEqualTo(rightGrouped),
                () -> assertThat(union).isNotEqualTo("A | B").isNotEqualTo(null));
    }

    @Test
    @DisplayName("patterns with equal ordinal hashes reject labels from different enum classes")
    void equalityRejectsDifferentEnumClassesWithMatchingHashes() {
        final PathPattern<TestLabels.Ab> abbreviation = PathPattern.label(A).star();
        final PathPattern<TestLabels.Label> lexical = PathPattern.label(PARENT).star();

        assertAll(
                () -> assertThat(abbreviation.hashCode()).isEqualTo(lexical.hashCode()),
                () -> assertThat(abbreviation).isNotEqualTo(lexical));
    }

    @Test
    @DisplayName("equality handles independently built shared subpatterns on a small stack")
    void equalityHandlesSharedSubpatterns() throws InterruptedException {
        final PathPattern<TestLabels.Ab> first = doubledPattern();
        final PathPattern<TestLabels.Ab> second = doubledPattern();

        runOnSmallStack(() -> assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first.hashCode()).isEqualTo(second.hashCode())));
    }

    @Test
    @DisplayName("deep left and right chains compare, hash and render without recursion")
    void deepChainOperationsAreIterative() throws InterruptedException {
        final PathPattern<TestLabels.Ab> left = leftChain(1_024);
        final PathPattern<TestLabels.Ab> equalLeft = leftChain(1_024);
        final PathPattern<TestLabels.Ab> right = rightChain(1_024);

        runOnSmallStack(() -> assertAll(
                () -> assertThat(left).isEqualTo(equalLeft),
                () -> assertThat(left.hashCode()).isEqualTo(equalLeft.hashCode()),
                () -> assertThat(left.toString()).hasSize(259).endsWith("..."),
                () -> assertThat(right.toString()).hasSize(259).endsWith("...")));
    }

    @Test
    @DisplayName("bounded rendering backs off before a surrogate pair")
    void boundedRenderingDoesNotSplitSurrogatePair() {
        final String prefix = "x".repeat(255);
        final String supplementary = new String(Character.toChars(0x1F600));
        final StringBuilder text = new StringBuilder(prefix).append(supplementary).append("tail");

        final String rendered = PathPattern.finishBounded(text, true);

        assertAll(
                () -> assertThat(rendered).isEqualTo(prefix + "..."),
                () -> assertThat(rendered).hasSize(258));
    }

    @Test
    @DisplayName("pattern hashes are deterministic literal values")
    void hashesAreDeterministic() {
        final PathPattern<TestLabels.Label> lexical = PathPattern.label(PARENT).star()
                .then(PathPattern.anyOf(NAMED_IMPORT, STAR_IMPORT).optional());

        assertAll(
                () -> assertThat(PathPattern.empty().hashCode()).isEqualTo(0),
                () -> assertThat(lexical.hashCode()).isEqualTo(548_196_977));
    }

    @Test
    @DisplayName("structurally distinct patterns hash apart when cheap fields coincide")
    void hashesApartWhereCheapFieldsCoincide() {
        final List<PathPattern<TestLabels.Ab>> atoms = List.of(
                PathPattern.empty(),
                PathPattern.label(A),
                PathPattern.label(B),
                PathPattern.anyOf(A, B));
        final Set<PathPattern<TestLabels.Ab>> patterns = new LinkedHashSet<>(atoms);
        for (final PathPattern<TestLabels.Ab> first : atoms) {
            patterns.add(first.star());
            patterns.add(first.plus());
            patterns.add(first.optional());
            for (final PathPattern<TestLabels.Ab> second : atoms) {
                patterns.add(first.then(second));
                patterns.add(first.or(second));
            }
        }
        PathPattern<TestLabels.Ab> left = PathPattern.empty();
        PathPattern<TestLabels.Ab> right = PathPattern.empty();
        for (int depth = 1; depth <= 200; depth++) {
            left = left.then(PathPattern.empty());
            right = PathPattern.<TestLabels.Ab>empty().then(right);
            patterns.add(left);
            patterns.add(right);
        }
        final Set<Integer> hashes = new HashSet<>();
        for (final PathPattern<TestLabels.Ab> pattern : patterns) {
            hashes.add(pattern.hashCode());
        }

        assertThat(hashes).hasSameSizeAs(patterns);
    }

    @Test
    @DisplayName("raw-type calls cannot combine labels from different enum classes")
    @SuppressWarnings({"unchecked", "rawtypes"})
    void rejectsMixedEnumClassesThroughRawTypes() {
        final PathPattern first = PathPattern.label(A);
        final PathPattern second = PathPattern.label(PARENT);
        final Enum[] mixed = {A, PARENT};

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> first.then(second))
                        .withMessageContaining(TestLabels.Ab.class.getName())
                        .withMessageContaining(TestLabels.Label.class.getName()),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> PathPattern.anyOf(mixed))
                        .withMessageContaining(TestLabels.Ab.class.getName())
                        .withMessageContaining(TestLabels.Label.class.getName()));
    }

    @Test
    @DisplayName("constant-specific enum subclasses use their declaring enum as the label class")
    void bodiedEnumConstantsAreLabels() {
        assertThat(PathPattern.anyOf(TestLabels.Bodied.X, TestLabels.Bodied.Y))
                .hasToString("(X | Y)");
    }

    /**
     * Builds the maximum doubling DAG that remains below the size limit.
     *
     * @return a pattern with 4095 expanded nodes
     */
    @NotNull
    private static PathPattern<TestLabels.Ab> doubledPattern() {
        PathPattern<TestLabels.Ab> pattern = PathPattern.label(A);
        for (int iteration = 0; iteration < 11; iteration++) {
            pattern = pattern.then(pattern);
        }
        return pattern;
    }

    /**
     * Builds a left-deep concatenation with the requested number of labels.
     *
     * @param labels the number of label leaves
     * @return the left-deep pattern
     */
    @NotNull
    private static PathPattern<TestLabels.Ab> leftChain(final int labels) {
        PathPattern<TestLabels.Ab> pattern = PathPattern.label(A);
        for (int index = 1; index < labels; index++) {
            pattern = pattern.then(PathPattern.label(A));
        }
        return pattern;
    }

    /**
     * Builds a right-deep concatenation with the requested number of labels.
     *
     * @param labels the number of label leaves
     * @return the right-deep pattern
     */
    @NotNull
    private static PathPattern<TestLabels.Ab> rightChain(final int labels) {
        PathPattern<TestLabels.Ab> pattern = PathPattern.label(A);
        for (int index = 1; index < labels; index++) {
            pattern = PathPattern.label(A).then(pattern);
        }
        return pattern;
    }

    /**
     * Executes an assertion on a small-stack daemon and propagates any failure.
     *
     * @param assertion the assertion body
     * @throws InterruptedException if the test thread is interrupted while waiting
     */
    static void runOnSmallStack(@NotNull final Runnable assertion) throws InterruptedException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                assertion.run();
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        }, "path-pattern-small-stack", SMALL_STACK_BYTES);
        thread.setDaemon(true);
        thread.start();
        thread.join(JOIN_MILLIS);
        assertThat(thread.isAlive()).as("small-stack operation completed within two seconds").isFalse();
        assertThat(failure.get()).isNull();
    }
}
