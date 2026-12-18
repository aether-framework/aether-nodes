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

package de.splatgames.aether.nodes.syntax.anchor;

import de.splatgames.aether.nodes.kind.KindRegistry;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies structural anchor-id values, renderings and deep-path iteration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AnchorIdTest {

    /**
     * Depth that exposes recursive equality and rendering on a deliberately small thread stack.
     */
    private static final int DEEP_DEPTH = 100_000;

    /**
     * Worker stack size used to prove path operations are iterative.
     */
    private static final long STACK_SIZE = 256L * 1_024;

    @ParameterizedTest(name = "{3}")
    @MethodSource("renderings")
    @DisplayName("toString quotes ambiguous names and omits zero disambiguators")
    void rendersPath(@Nullable final AnchorId parent, @Nullable final String name, final int disambiguator,
                     @NotNull final String expected) {
        final AnchorId id = new AnchorId(parent, AnchorFixtures.ENTRY, name, disambiguator);

        assertThat(id.toString()).isEqualTo(expected);
    }

    /**
     * Supplies literal path-rendering cases including unsafe UTF-16 units.
     *
     * @return rendering arguments
     */
    @NotNull
    private static Stream<Arguments> renderings() {
        final AnchorId section = new AnchorId(null, AnchorFixtures.SECTION, "main", 0);
        return Stream.of(
                Arguments.of(null, "main", 0, "ENTRY:main"),
                Arguments.of(section, "port", 0, "SECTION:main/ENTRY:port"),
                Arguments.of(section, "port", 1, "SECTION:main/ENTRY:port#1"),
                Arguments.of(null, null, 0, "ENTRY"),
                Arguments.of(null, null, 2, "ENTRY#2"),
                Arguments.of(null, "", 0, "ENTRY:\"\""),
                Arguments.of(null, "a/b", 0, "ENTRY:\"a/b\""),
                Arguments.of(null, "a#1", 0, "ENTRY:\"a#1\""),
                Arguments.of(null, "a:b", 0, "ENTRY:\"a:b\""),
                Arguments.of(null, "a\"b", 0, "ENTRY:\"a\\\"b\""),
                Arguments.of(null, "a\\b", 0, "ENTRY:\"a\\\\b\""),
                Arguments.of(null, "a\nb", 0, "ENTRY:\"a\\nb\""),
                Arguments.of(null, "\uD800", 0, "ENTRY:\"\\u{D800}\""),
                Arguments.of(null, "a.b-c_d", 0, "ENTRY:a.b-c_d"));
    }

    @Test
    @DisplayName("constructor rejects a null kind and a negative disambiguator")
    void constructorRejectsInvalidStep() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new AnchorId(null, null, null, 0))
                        .withMessage("kind"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new AnchorId(null, AnchorFixtures.ENTRY, null, -1))
                        .withMessage("disambiguator must be non-negative: -1"));
    }

    @Test
    @DisplayName("equals and hashCode compare every path step structurally")
    void equalityUsesWholePath() {
        final AnchorId parentA = new AnchorId(null, AnchorFixtures.SECTION, "a", 0);
        final AnchorId parentACopy = new AnchorId(null, AnchorFixtures.SECTION, "a", 0);
        final AnchorId parentB = new AnchorId(null, AnchorFixtures.SECTION, "b", 0);
        final AnchorId first = new AnchorId(parentA, AnchorFixtures.ENTRY, "x", 0);
        final AnchorId second = new AnchorId(parentACopy, AnchorFixtures.ENTRY, "x", 0);
        final AnchorId third = new AnchorId(
                new AnchorId(null, AnchorFixtures.SECTION, "a", 0), AnchorFixtures.ENTRY, "x", 0);
        final KindRegistry foreignRegistry = KindRegistry.create();
        foreignRegistry.register("other", "FILE", KindSpec.node());
        foreignRegistry.register("other", "SECTION", KindSpec.node());
        final SyntaxKind foreignEntry = foreignRegistry.register("other", "ENTRY", KindSpec.node());
        final AnchorId foreignFirst = new AnchorId(parentA, foreignEntry, "x", 0);

        assertAll(
                () -> assertThat(first.equals(first)).isTrue(),
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(second).isEqualTo(first),
                () -> assertThat(second).isEqualTo(third),
                () -> assertThat(first).isEqualTo(third),
                () -> assertThat(first.hashCode()).isEqualTo(second.hashCode()),
                () -> assertThat(first).isNotEqualTo(parentA),
                () -> assertThat(parentA).isNotEqualTo(first),
                () -> assertThat(first).isNotEqualTo(new AnchorId(parentB, AnchorFixtures.ENTRY, "x", 0)),
                () -> assertThat(first).isNotEqualTo(new AnchorId(parentA, AnchorFixtures.SECTION, "x", 0)),
                () -> assertThat(first).isNotEqualTo(new AnchorId(parentA, AnchorFixtures.ENTRY, "y", 0)),
                () -> assertThat(first).isNotEqualTo(new AnchorId(parentA, AnchorFixtures.ENTRY, "x", 1)),
                () -> assertThat(first).isNotEqualTo(new AnchorId(parentA, AnchorFixtures.ENTRY, null, 0)),
                () -> assertThat(new AnchorId(null, AnchorFixtures.ENTRY, null, 0))
                        .isNotEqualTo(new AnchorId(null, AnchorFixtures.ENTRY, "", 0)),
                () -> assertThat(foreignEntry.id()).isEqualTo(AnchorFixtures.ENTRY.id()),
                () -> assertThat(foreignFirst.hashCode()).isEqualTo(first.hashCode()),
                () -> assertThat(first).isNotEqualTo(foreignFirst),
                () -> assertThat(first).isNotEqualTo(null),
                () -> assertThat(first).isNotEqualTo("string"));
    }

    @Test
    @DisplayName("prefix ids with colliding hashes remain unequal in both directions")
    void prefixIdsWithCollidingHashesRemainUnequal() {
        final AnchorId parent = new AnchorId(null, AnchorFixtures.SECTION,
                "\u0004\u001A\u0000\u0013\u001D\u0017\u0004", 0);
        final AnchorId child = new AnchorId(parent, AnchorFixtures.ENTRY,
                "\u0004\u001A\u0000\u0013\u001D\u0016\u0004", 0);

        assertAll(
                () -> assertThat(parent.hashCode()).isZero(),
                () -> assertThat(child.hashCode()).isZero(),
                () -> assertThat(child).isNotEqualTo(parent),
                () -> assertThat(parent).isNotEqualTo(child));
    }

    @Test
    @DisplayName("equal ids are produced by independent maps over identical trees")
    void mapsProduceEqualIds() {
        final AnchorPolicy policy = AnchorPolicy.named(
                KindSet.of(AnchorFixtures.SECTION, AnchorFixtures.ENTRY), AnchorFixtures.IDENT);
        final List<AnchorId> first = AnchorMap.build(AnchorFixtures.config(), policy).ids();
        final List<AnchorId> second = AnchorMap.build(AnchorFixtures.config(), policy).ids();

        assertAll(
                () -> assertThat(first).containsExactlyElementsOf(second),
                () -> assertThat(first).zipSatisfy(second,
                        (left, right) -> assertThat(left.hashCode()).isEqualTo(right.hashCode())));
    }

    @Test
    @DisplayName("accessors describe the final step and its enclosing item")
    void accessorsDescribeFinalStep() {
        final AnchorId parent = new AnchorId(null, AnchorFixtures.SECTION, "main", 0);
        final AnchorId child = new AnchorId(parent, AnchorFixtures.ENTRY, "port", 2);

        assertAll(
                () -> assertThat(parent.parent()).isNull(),
                () -> assertThat(child.parent()).isSameAs(parent),
                () -> assertThat(child.kind()).isSameAs(AnchorFixtures.ENTRY),
                () -> assertThat(child.name()).isEqualTo("port"),
                () -> assertThat(child.disambiguator()).isEqualTo(2));
    }

    @Test
    @DisplayName("ids differing only in an enclosing step remain distinct hash-map keys")
    void parentStepsDistinguishMapKeys() {
        final AnchorId first = new AnchorId(
                new AnchorId(null, AnchorFixtures.SECTION, "a", 0), AnchorFixtures.ENTRY, "x", 0);
        final AnchorId second = new AnchorId(
                new AnchorId(null, AnchorFixtures.SECTION, "b", 0), AnchorFixtures.ENTRY, "x", 0);
        final Map<AnchorId, String> values = new HashMap<>();
        values.put(first, "first");
        values.put(second, "second");

        assertThat(values).containsOnlyKeys(first, second)
                .containsEntry(first, "first")
                .containsEntry(second, "second");
    }

    @Test
    @Tag("deep-nesting")
    @DisplayName("100000-step equality, hashing and rendering complete on a 256 KiB stack")
    void deepOperationsRemainIterative() throws InterruptedException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread worker = new Thread(null, () -> {
            try {
                final AnchorPolicy policy = AnchorPolicy.of(KindSet.of(AnchorFixtures.LIST), node -> null);
                final AnchorMap first = AnchorMap.build(AnchorFixtures.deepItems(DEEP_DEPTH), policy);
                final AnchorMap second = AnchorMap.build(AnchorFixtures.deepItems(DEEP_DEPTH), policy);
                final AnchorId firstDeepest = first.ids().get(DEEP_DEPTH - 1);
                final AnchorId secondDeepest = second.ids().get(DEEP_DEPTH - 1);
                final String rendering = firstDeepest.toString();

                assertAll(
                        () -> assertThat(firstDeepest).isEqualTo(secondDeepest),
                        () -> assertThat(firstDeepest.hashCode()).isEqualTo(secondDeepest.hashCode()),
                        () -> assertThat(rendering).startsWith("LIST/LIST/LIST"),
                        () -> assertThat(rendering).endsWith("LIST/LIST/LIST"),
                        () -> assertThat(rendering).hasSize(DEEP_DEPTH * 5 - 1),
                        () -> assertThat(first.resolve(firstDeepest)).isNotNull(),
                        () -> assertThat(first.idOf(first.resolve(firstDeepest))).isEqualTo(firstDeepest));
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        }, "anchor-id-deep", STACK_SIZE);

        worker.start();
        worker.join();

        assertThat(failure.get()).isNull();
    }
}
