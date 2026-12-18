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
import de.splatgames.aether.nodes.ide.Analysis;
import de.splatgames.aether.nodes.ide.AnalysisHost;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.StructureTestLanguage;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.query.CancelReason;
import de.splatgames.aether.nodes.query.QueryCancelledException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies tree- and token-driven folding providers through the analysis boundary.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class FoldingTest {

    /**
     * Independent registry used to prove registry-safe set membership.
     */
    @NotNull
    private static final EnumKinds<ForeignKind> FOREIGN = EnumKinds.of(ForeignKind.class);

    @Test
    @DisplayName("folds selected blocks before their closing tokens")
    void foldsNodeKinds() {
        final FoldingProvider provider = Folding.byNodeKinds(
                KindSet.of(kind(StructureTestLanguage.TestKind.BLOCK)),
                KindSet.of(kind(StructureTestLanguage.TestKind.RBRACE)));

        assertThat(folding(provider, StructureTestLanguage.TEXT)).containsExactly(
                range(0, 19, FoldingKind.OTHER),
                range(11, 17, FoldingKind.OTHER));
        assertThat(folding(provider, "a {\n b")).containsExactly(
                range(0, 6, FoldingKind.OTHER),
                range(5, 6, FoldingKind.OTHER));
    }

    @Test
    @DisplayName("folds multi-line comment trivia including EOF-owned trivia")
    void foldsMultiLineTrivia() {
        final FoldingProvider provider = Folding.multiLineTokens(
                KindSet.of(kind(StructureTestLanguage.TestKind.COMMENT)), FoldingKind.COMMENT);

        assertThat(folding(provider, StructureTestLanguage.TEXT)).containsExactly(
                range(21, 31, FoldingKind.COMMENT));
    }

    @Test
    @DisplayName("combines providers in argument order before host sorting")
    void combinesProviders() {
        final FoldingProvider blocks = Folding.byNodeKinds(
                KindSet.of(kind(StructureTestLanguage.TestKind.BLOCK)),
                KindSet.of(kind(StructureTestLanguage.TestKind.RBRACE)));
        final FoldingProvider comments = Folding.multiLineTokens(
                KindSet.of(kind(StructureTestLanguage.TestKind.COMMENT)), FoldingKind.COMMENT);
        final FoldingProvider combined = Folding.combine(blocks, comments);

        assertThat(folding(combined, StructureTestLanguage.TEXT)).containsExactly(
                range(0, 19, FoldingKind.OTHER),
                range(11, 17, FoldingKind.OTHER),
                range(21, 31, FoldingKind.COMMENT));
        assertThatNullPointerException().isThrownBy(() -> Folding.combine(blocks, null))
                .withMessage("providers[1]");
    }

    @Test
    @DisplayName("treats kinds from another registry as non-matching")
    void ignoresForeignKinds() {
        final FoldingProvider nodes = Folding.byNodeKinds(
                KindSet.of(FOREIGN.kind(ForeignKind.NODE)),
                KindSet.of(FOREIGN.kind(ForeignKind.TOKEN)));
        final FoldingProvider tokens = Folding.multiLineTokens(
                KindSet.of(FOREIGN.kind(ForeignKind.TOKEN)), FoldingKind.REGION);

        assertThat(folding(Folding.combine(nodes, tokens), StructureTestLanguage.TEXT)).isEmpty();
    }

    @Test
    @DisplayName("observes request cancellation during a node walk")
    void observesCancellationDuringWalk() {
        final int depth = 2_000;
        final String text = "a{".repeat(depth) + "}".repeat(depth);
        final FoldingProvider generated = Folding.byNodeKinds(
                KindSet.of(kind(StructureTestLanguage.TestKind.BLOCK)),
                KindSet.of(kind(StructureTestLanguage.TestKind.RBRACE)));
        final AtomicBoolean armed = new AtomicBoolean();
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> armed.get() && polls.incrementAndGet() > 2;
        final FoldingProvider provider = context -> {
            armed.set(true);
            return generated.folding(context);
        };
        final LanguageFeatures features = LanguageFeatures.builder("deep-folding")
                .syntax(StructureTestLanguage.deepSyntax())
                .folding(provider)
                .build();
        try (AnalysisHost host = StructureTestLanguage.host(features)) {
            final VfsPath path = VfsPath.of("mem:///cancel-folding.st");
            final FileId file = StructureTestLanguage.open(host, path, text);

            assertThatThrownBy(() -> host.snapshot().folding(file, cancellation))
                    .isInstanceOfSatisfying(QueryCancelledException.class,
                            exception -> assertThat(exception.reason()).isEqualTo(CancelReason.REQUESTED));
            assertThat(polls).hasValueGreaterThan(2);
        }
    }

    /**
     * Runs one folding provider against a text fixture.
     *
     * @param provider the folding provider
     * @param text the fixture text
     * @return normalized folding ranges
     */
    @NotNull
    private static List<FoldingRange> folding(@NotNull final FoldingProvider provider,
                                              @NotNull final String text) {
        final LanguageFeatures features = LanguageFeatures.builder("folding")
                .syntax(StructureTestLanguage.SYNTAX)
                .folding(provider)
                .build();
        try (AnalysisHost host = StructureTestLanguage.host(features)) {
            final VfsPath path = VfsPath.of("mem:///folding.st");
            final FileId file = StructureTestLanguage.open(host, path, text);
            final Analysis analysis = host.snapshot();
            return analysis.folding(file, Cancellation.NONE);
        }
    }

    /**
     * Resolves one block-language declaration.
     *
     * @param declaration the declaration
     * @return its interned syntax kind
     */
    @NotNull
    private static de.splatgames.aether.nodes.kind.SyntaxKind kind(
            @NotNull final StructureTestLanguage.TestKind declaration) {
        return StructureTestLanguage.kind(declaration);
    }

    /**
     * Creates one expected range without collapsed text.
     *
     * @param start the inclusive start
     * @param end the exclusive end
     * @param kind the fold category
     * @return the expected folding range
     */
    @NotNull
    private static FoldingRange range(final int start, final int end, @NotNull final FoldingKind kind) {
        return new FoldingRange(start, end, kind, null);
    }

    /**
     * Declares kinds in an unrelated registry.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum ForeignKind implements KindDeclaration {
        /**
         * Foreign token kind.
         */
        TOKEN(KindSpec.token()),
        /**
         * Foreign node kind.
         */
        NODE(KindSpec.node());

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
