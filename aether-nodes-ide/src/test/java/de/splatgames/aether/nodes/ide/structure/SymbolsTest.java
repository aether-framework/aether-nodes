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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.AnalysisHost;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.StructureTestLanguage;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.query.CancelReason;
import de.splatgames.aether.nodes.query.QueryCancelledException;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies tree-driven document-symbol derivation and hierarchy promotion.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class SymbolsTest {

    /**
     * Independent registry used for foreign kind-set coverage.
     */
    @NotNull
    private static final EnumKinds<ForeignKind> FOREIGN = EnumKinds.of(ForeignKind.class);

    @Test
    @DisplayName("derives nested symbols from direct name tokens")
    void derivesNestedSymbols() {
        final SymbolProvider provider = Symbols.byNodeKinds(
                Map.of(kind(StructureTestLanguage.TestKind.BLOCK), SymbolKind.NAMESPACE),
                KindSet.of(kind(StructureTestLanguage.TestKind.WORD)));
        final DocumentSymbol child = DocumentSymbol.builder(
                "b", SymbolKind.NAMESPACE, TextRange.of(11, 18), TextRange.of(11, 12)).build();
        final DocumentSymbol parent = DocumentSymbol.builder(
                        "a", SymbolKind.NAMESPACE, TextRange.of(0, 20), TextRange.of(0, 1))
                .child(child)
                .build();

        assertThat(symbols(provider, StructureTestLanguage.TEXT)).containsExactly(parent);
    }

    @Test
    @DisplayName("promotes descendants of a mapped node without a direct name")
    void promotesSkippedSymbols() {
        final SymbolProvider provider = Symbols.byNodeKinds(
                Map.of(
                        kind(StructureTestLanguage.TestKind.ROOT), SymbolKind.FILE,
                        kind(StructureTestLanguage.TestKind.BLOCK), SymbolKind.NAMESPACE),
                KindSet.of(kind(StructureTestLanguage.TestKind.WORD)));

        assertThat(symbols(provider, StructureTestLanguage.TEXT))
                .extracting(DocumentSymbol::name)
                .containsExactly("a");
        assertThat(symbols(provider, StructureTestLanguage.TEXT).getFirst().children())
                .extracting(DocumentSymbol::name)
                .containsExactly("b");
    }

    @Test
    @DisplayName("treats name kinds from another registry as non-matching")
    void ignoresForeignNameKinds() {
        final SymbolProvider provider = Symbols.byNodeKinds(
                Map.of(kind(StructureTestLanguage.TestKind.BLOCK), SymbolKind.NAMESPACE),
                KindSet.of(FOREIGN.kind(ForeignKind.TOKEN)));

        assertThat(symbols(provider, StructureTestLanguage.TEXT)).isEmpty();
        assertThatNullPointerException().isThrownBy(() ->
                Symbols.byNodeKinds(null, KindSet.of(FOREIGN.kind(ForeignKind.TOKEN))))
                .withMessage("kinds");
        assertThatNullPointerException().isThrownBy(() -> Symbols.byNodeKinds(Map.of(), null))
                .withMessage("nameTokens");
    }

    @Test
    @DisplayName("observes request cancellation during a symbol walk")
    void observesCancellationDuringWalk() {
        final int depth = 2_000;
        final String text = "a{".repeat(depth) + "}".repeat(depth);
        final SymbolProvider generated = Symbols.byNodeKinds(
                Map.of(kind(StructureTestLanguage.TestKind.BLOCK), SymbolKind.NAMESPACE),
                KindSet.of(kind(StructureTestLanguage.TestKind.WORD)));
        final AtomicBoolean armed = new AtomicBoolean();
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> armed.get() && polls.incrementAndGet() > 2;
        final SymbolProvider provider = context -> {
            armed.set(true);
            return generated.symbols(context);
        };
        final LanguageFeatures features = LanguageFeatures.builder("deep-symbols")
                .syntax(StructureTestLanguage.deepSyntax())
                .symbols(provider)
                .build();
        try (AnalysisHost host = StructureTestLanguage.host(features)) {
            final VfsPath path = VfsPath.of("mem:///cancel-symbols.st");
            final FileId file = StructureTestLanguage.open(host, path, text);

            assertThatThrownBy(() -> host.snapshot().symbols(file, cancellation))
                    .isInstanceOfSatisfying(QueryCancelledException.class,
                            exception -> assertThat(exception.reason()).isEqualTo(CancelReason.REQUESTED));
            assertThat(polls).hasValueGreaterThan(2);
        }
    }

    /**
     * Runs one symbol provider against a fixture text.
     *
     * @param provider the symbol provider
     * @param text the fixture text
     * @return top-level symbols in document order
     */
    @NotNull
    private static List<DocumentSymbol> symbols(@NotNull final SymbolProvider provider,
                                                @NotNull final String text) {
        final LanguageFeatures features = LanguageFeatures.builder("symbols")
                .syntax(StructureTestLanguage.SYNTAX)
                .symbols(provider)
                .build();
        try (AnalysisHost host = StructureTestLanguage.host(features)) {
            final VfsPath path = VfsPath.of("mem:///symbols.st");
            final FileId file = StructureTestLanguage.open(host, path, text);
            return host.snapshot().symbols(file, Cancellation.NONE);
        }
    }

    /**
     * Resolves one block-language declaration.
     *
     * @param declaration the declaration
     * @return its interned syntax kind
     */
    @NotNull
    private static SyntaxKind kind(@NotNull final StructureTestLanguage.TestKind declaration) {
        return StructureTestLanguage.kind(declaration);
    }

    /**
     * Declares a token kind in an unrelated registry.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum ForeignKind implements KindDeclaration {
        /**
         * Foreign token kind.
         */
        TOKEN(KindSpec.token());

        /**
         * Immutable declaration properties.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Captures declaration properties.
         *
         * @param spec the declaration properties
         */
        ForeignKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns declaration properties.
         *
         * @return the immutable specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }
}
