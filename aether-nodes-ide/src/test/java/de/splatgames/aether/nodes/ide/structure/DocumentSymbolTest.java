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

package de.splatgames.aether.nodes.ide.structure;

import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies immutable document-symbol construction and deep structural equality.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DocumentSymbolTest {

    @Test
    @DisplayName("builds immutable symbols and pins deterministic hashes")
    void buildsSymbols() {
        final DocumentSymbol child = DocumentSymbol.builder(
                "b", SymbolKind.NAMESPACE, TextRange.of(11, 18), TextRange.of(11, 12)).build();
        final DocumentSymbol parent = DocumentSymbol.builder(
                        "a", SymbolKind.NAMESPACE, TextRange.of(0, 20), TextRange.of(0, 1))
                .detail("namespace")
                .deprecated(true)
                .child(child)
                .build();
        final DocumentSymbol plainParent = DocumentSymbol.builder(
                        "a", SymbolKind.NAMESPACE, TextRange.of(0, 20), TextRange.of(0, 1))
                .child(child)
                .build();

        assertThat(parent.name()).isEqualTo("a");
        assertThat(parent.detail()).isEqualTo("namespace");
        assertThat(parent.kind()).isSameAs(SymbolKind.NAMESPACE);
        assertThat(parent.deprecated()).isTrue();
        assertThat(parent.children()).containsExactly(child).isUnmodifiable();
        assertThat(DocumentSymbol.builder(
                        "a", SymbolKind.NAMESPACE, TextRange.of(0, 20), TextRange.of(0, 1))
                .children(List.of(child)).build()).isEqualTo(plainParent).hasSameHashCodeAs(plainParent);
        assertThat(child.hashCode()).isEqualTo(-600546996);
        assertThat(DocumentSymbol.builder(
                "a", SymbolKind.NAMESPACE, TextRange.of(0, 20), TextRange.of(0, 1)).build().hashCode())
                .isEqualTo(-629187008);
        assertThat(plainParent.hashCode()).isEqualTo(1369492236);
    }

    @Test
    @DisplayName("validates names and parent containment at build time")
    void validatesContainment() {
        final DocumentSymbol outside = DocumentSymbol.builder(
                "child", SymbolKind.CLASS, TextRange.of(5, 7), TextRange.of(5, 5)).build();

        assertThatIllegalArgumentException().isThrownBy(() -> DocumentSymbol.builder(
                " ", SymbolKind.CLASS, TextRange.of(0, 1), TextRange.of(0, 1)));
        assertThatNullPointerException().isThrownBy(() -> DocumentSymbol.builder(
                null, SymbolKind.CLASS, TextRange.of(0, 1), TextRange.of(0, 1))).withMessage("name");
        assertThatIllegalArgumentException().isThrownBy(() -> DocumentSymbol.builder(
                "name", SymbolKind.CLASS, TextRange.of(1, 4), TextRange.of(0, 5)).build());
        assertThatIllegalArgumentException().isThrownBy(() -> DocumentSymbol.builder(
                "name", SymbolKind.CLASS, TextRange.of(0, 4), TextRange.of(0, 4)).child(outside).build());
        assertThatNullPointerException().isThrownBy(() -> DocumentSymbol.builder(
                "name", SymbolKind.CLASS, TextRange.of(0, 4), TextRange.of(0, 4)).child(null));
    }

    @Test
    @DisplayName("bounds summaries and distributes range-sensitive hashes")
    void boundsAndDistributesHashes() {
        final String longName = "x".repeat(1_000_000);
        final DocumentSymbol longSymbol = DocumentSymbol.builder(
                longName, SymbolKind.CLASS, TextRange.of(0, 1), TextRange.of(0, 1)).build();
        final Set<Integer> hashes = new HashSet<>();
        for (int index = 0; index < 1_000; index++) {
            hashes.add(DocumentSymbol.builder(
                    "same", SymbolKind.CLASS, TextRange.of(index, index + 1), TextRange.of(index, index + 1))
                    .build().hashCode());
        }

        assertThat(longSymbol.toString()).isEqualTo(
                "DocumentSymbol[name=" + "x".repeat(64) + ", kind=CLASS, range=[0, 1), children=0]");
        assertThat(hashes).hasSizeGreaterThanOrEqualTo(990);
    }

    @Test
    @DisplayName("compares a deep child chain on a small bounded stack")
    void comparesDeepChainsIteratively() throws InterruptedException {
        DocumentSymbol left = leaf();
        DocumentSymbol right = leaf();
        for (int index = 0; index < 50_000; index++) {
            left = parent(left);
            right = parent(right);
        }
        final DocumentSymbol leftRoot = left;
        final DocumentSymbol rightRoot = right;
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = Thread.ofPlatform().daemon(true).stackSize(256 * 1_024).unstarted(() -> {
            try {
                assertThat(leftRoot).isEqualTo(rightRoot).hasSameHashCodeAs(rightRoot);
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        });
        thread.start();
        thread.join(Duration.ofSeconds(60));

        assertThat(thread.isAlive()).isFalse();
        assertThat(failure.get()).isNull();
    }

    /**
     * Creates the common leaf of a deep equality fixture.
     *
     * @return one leaf symbol
     */
    @NotNull
    private static DocumentSymbol leaf() {
        return DocumentSymbol.builder(
                "leaf", SymbolKind.VARIABLE, TextRange.of(0, 1), TextRange.of(0, 1)).build();
    }

    /**
     * Wraps one child in a same-range parent.
     *
     * @param child the nested symbol
     * @return the new parent symbol
     */
    @NotNull
    private static DocumentSymbol parent(@NotNull final DocumentSymbol child) {
        return DocumentSymbol.builder(
                "parent", SymbolKind.OBJECT, TextRange.of(0, 1), TextRange.of(0, 1)).child(child).build();
    }
}
