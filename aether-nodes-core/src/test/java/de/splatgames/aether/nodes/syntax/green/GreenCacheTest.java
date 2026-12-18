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

package de.splatgames.aether.nodes.syntax.green;

import de.splatgames.aether.nodes.kind.KindRegistry;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.BINARY;
import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.ERROR_NODE;
import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.LIST;
import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.NUMBER;
import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.WHITESPACE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies green interning rules, cache clearing, validation and table growth.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GreenCacheTest {

    @Test
    @DisplayName("eligible three-child nodes and their tokens are interned")
    void internsSmallShareableNodes() {
        final GreenCache cache = GreenCache.create();
        final GreenNode first = cachedNode(cache, 3);
        final GreenNode second = cachedNode(cache, 3);

        assertAll(
                () -> assertThat(first).isSameAs(second),
                () -> assertThat(first.child(0)).isSameAs(second.child(0)),
                () -> assertThat(first.text()).isEqualTo("012"));
    }

    @Test
    @DisplayName("four-child nodes remain distinct but structurally equivalent")
    void doesNotInternWideNodes() {
        final GreenCache cache = GreenCache.create();
        final GreenNode first = cachedNode(cache, 4);
        final GreenNode second = cachedNode(cache, 4);

        assertAll(
                () -> assertThat(first).isNotSameAs(second),
                () -> assertThat(first.isEquivalentTo(second)).isTrue(),
                () -> assertThat(first.text()).isEqualTo("0123"));
    }

    @Test
    @DisplayName("a non-shareable child prevents otherwise eligible node interning")
    void doesNotInternAboveFactoryToken() {
        final GreenCache cache = GreenCache.create();
        final GreenToken plain = GreenToken.of(NUMBER, "1");
        final GreenNode first = cache.node(BINARY, List.of(plain));
        final GreenNode second = cache.node(BINARY, List.of(plain));

        assertAll(
                () -> assertThat(first).isNotSameAs(second),
                () -> assertThat(first.isEquivalentTo(second)).isTrue());
    }

    @Test
    @DisplayName("equivalent tokens share canonical trivia records and list identities")
    void internsTokensAndTrivia() {
        final GreenCache cache = GreenCache.create();
        final GreenToken first = cache.token(
                NUMBER, "1", List.of(new GreenTrivia(WHITESPACE, " ")), List.of());
        final GreenToken second = cache.token(
                NUMBER, "1", List.of(new GreenTrivia(WHITESPACE, " ")), List.of());

        assertAll(
                () -> assertThat(first).isSameAs(second),
                () -> assertThat(first.leadingTrivia()).isSameAs(second.leadingTrivia()),
                () -> assertThat(first.leadingTrivia().getFirst()).isSameAs(second.leadingTrivia().getFirst()),
                () -> assertThat(first.text()).isEqualTo(" 1"));
    }

    @Test
    @DisplayName("zero-arity nodes are interned vacuously")
    void internsEmptyNodes() {
        final GreenCache cache = GreenCache.create();

        assertThat(cache.node(ERROR_NODE, List.of()))
                .isSameAs(cache.node(ERROR_NODE, List.of()));
    }

    @Test
    @DisplayName("entry count is the literal sum of all four table sizes")
    void countsAllEntryKinds() {
        final GreenCache cache = GreenCache.create();
        final GreenTrivia space = new GreenTrivia(WHITESPACE, " ");
        final GreenToken token = cache.token(NUMBER, "1", List.of(space), List.of(space));
        final GreenNode node = cache.node(BINARY, List.of(token));

        assertAll(
                () -> assertThat(node.kind()).isSameAs(BINARY),
                () -> assertThat(cache.entryCount()).isEqualTo(4),
                () -> assertThat(cache).hasToString("GreenCache entries=4 max=unlimited"));
    }

    @Test
    @DisplayName("bounded cache clears all tables before the first call at or above its limit")
    void clearsAtConfiguredLimit() {
        final GreenCache cache = GreenCache.withMaxEntries(16);
        final KindRegistry registry = KindRegistry.create();
        for (int index = 0; index < 16; index++) {
            final SyntaxKind kind = registry.register("nodes", "N" + index, KindSpec.node());
            final GreenNode inserted = cache.node(kind, List.of());
            assertThat(inserted.kind()).isSameAs(kind);
        }
        final int atLimit = cache.entryCount();
        final SyntaxKind seventeenth = registry.register("nodes", "N16", KindSpec.node());
        final GreenNode node = cache.node(seventeenth, List.of());

        assertAll(
                () -> assertThat(atLimit).isEqualTo(16),
                () -> assertThat(cache.entryCount()).isEqualTo(1),
                () -> assertThat(node.kind()).isSameAs(seventeenth),
                () -> assertThat(cache).hasToString("GreenCache entries=1 max=16"));
    }

    @Test
    @DisplayName("bounded cache validates the inclusive allowed range")
    void validatesEntryLimit() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> GreenCache.withMaxEntries(15))
                        .withMessage("max must be between 16 and 268435456, got 15"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> GreenCache.withMaxEntries((1 << 28) + 1))
                        .withMessage("max must be between 16 and 268435456, got 268435457"));
    }

    @Test
    @DisplayName("cache factories repeat direct-factory kind and null validation")
    void validatesInputs() {
        final GreenCache cache = GreenCache.create();
        final List<GreenTrivia> withNull = Arrays.asList(new GreenTrivia(WHITESPACE, " "), null);
        final List<GreenElement> childWithNull = Arrays.asList(GreenToken.of(NUMBER, "1"), null);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> cache.token(BINARY, "x", List.of(), List.of()))
                        .withMessage("token kind required, got calc:BINARY"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> cache.token(NUMBER, "x", withNull, List.of()))
                        .withMessage("leading[1]"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> cache.node(NUMBER, List.of()))
                        .withMessage("node kind required, got calc:NUMBER"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> cache.node(BINARY, childWithNull))
                        .withMessage("children[1]"));
    }

    @Test
    @DisplayName("a non-interned cache node agrees with the direct factory in every value property")
    void preservesObservableNodeValue() {
        final GreenCache cache = GreenCache.create();
        final List<GreenToken> children = List.of(
                GreenToken.of(NUMBER, "0"), GreenToken.of(NUMBER, "1"),
                GreenToken.of(NUMBER, "2"), GreenToken.of(NUMBER, "3"));
        final GreenNode cached = cache.node(LIST, children);
        final GreenNode direct = GreenNode.of(LIST, children);

        assertAll(
                () -> assertThat(cached.kind()).isSameAs(direct.kind()),
                () -> assertThat(cached.textLength()).isEqualTo(direct.textLength()),
                () -> assertThat(cached.text()).isEqualTo(direct.text()),
                () -> assertThat(cached.containsError()).isEqualTo(direct.containsError()),
                () -> assertThat(cached.isEquivalentTo(direct)).isTrue(),
                () -> assertThat(cached.toString()).isEqualTo(direct.toString()));
    }

    @Test
    @DisplayName("ten thousand distinct tokens survive repeated table resizing and remain findable")
    void resizesWithoutLosingEntries() {
        final GreenCache cache = GreenCache.create();
        final GreenToken[] tokens = new GreenToken[10_000];
        for (int index = 0; index < tokens.length; index++) {
            tokens[index] = cache.token(NUMBER, Integer.toString(index), List.of(), List.of());
        }
        for (int index = 0; index < tokens.length; index++) {
            assertThat(cache.token(NUMBER, Integer.toString(index), List.of(), List.of()))
                    .isSameAs(tokens[index]);
        }
        assertThat(cache.entryCount()).isEqualTo(10_000);
    }

    /**
     * Builds one node from canonical one-unit tokens.
     *
     * @param cache the cache shared across calls
     * @param arity the direct child count
     * @return the resulting node
     */
    @NotNull
    private static GreenNode cachedNode(@NotNull final GreenCache cache, final int arity) {
        final GreenToken[] children = new GreenToken[arity];
        for (int index = 0; index < arity; index++) {
            children[index] = cache.token(NUMBER, Integer.toString(index), List.of(), List.of());
        }
        return cache.node(BINARY, List.of(children));
    }
}
