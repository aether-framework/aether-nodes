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

package de.splatgames.aether.nodes.ide.highlight;

import de.splatgames.aether.nodes.ide.StructureTestLanguage;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies reusable exact-kind classifier construction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TokenClassifierTest {

    /**
     * Independent registry used to prove identity-based kind lookup.
     */
    @NotNull
    private static final EnumKinds<ForeignKind> FOREIGN = EnumKinds.of(ForeignKind.class);

    @Test
    @DisplayName("maps sets and individual kinds with later mappings winning")
    void mapsKinds() {
        final SyntaxKind word = StructureTestLanguage.kind(StructureTestLanguage.TestKind.WORD);
        final SyntaxKind comment = StructureTestLanguage.kind(StructureTestLanguage.TestKind.COMMENT);
        final TokenClassifier classifier = TokenClassifier.builder()
                .map(KindSet.of(word, comment), HighlightKind.VARIABLE)
                .map(comment, HighlightKind.COMMENT)
                .build();

        assertThat(classifier.classify(word)).isSameAs(HighlightKind.VARIABLE);
        assertThat(classifier.classify(comment)).isSameAs(HighlightKind.COMMENT);
        assertThat(classifier.classify(
                StructureTestLanguage.kind(StructureTestLanguage.TestKind.LBRACE))).isNull();
        assertThat(classifier.toString()).isEqualTo("TokenClassifier[2 kinds]");
        assertThatNullPointerException().isThrownBy(() -> classifier.classify(null)).withMessage("kind");
    }

    @Test
    @DisplayName("snapshots each build and treats foreign kinds as absent")
    void snapshotsBuilder() {
        final SyntaxKind word = StructureTestLanguage.kind(StructureTestLanguage.TestKind.WORD);
        final SyntaxKind brace = StructureTestLanguage.kind(StructureTestLanguage.TestKind.LBRACE);
        final TokenClassifier.Builder builder = TokenClassifier.builder().map(word, HighlightKind.VARIABLE);
        final TokenClassifier first = builder.build();
        final TokenClassifier second = builder.map(brace, HighlightKind.OPERATOR).build();
        final TokenClassifier foreign = TokenClassifier.builder()
                .map(KindSet.of(FOREIGN.kind(ForeignKind.TOKEN)), HighlightKind.TYPE)
                .build();

        assertThat(first.classify(brace)).isNull();
        assertThat(second.classify(brace)).isSameAs(HighlightKind.OPERATOR);
        assertThat(second.classify(word)).isSameAs(HighlightKind.VARIABLE);
        assertThat(foreign.classify(word)).isNull();
        assertThatNullPointerException().isThrownBy(() -> builder.map((SyntaxKind) null, HighlightKind.TYPE))
                .withMessage("kind");
        assertThatNullPointerException().isThrownBy(() -> builder.map(word, null)).withMessage("highlight");
        assertThatNullPointerException().isThrownBy(() -> builder.map((KindSet) null, HighlightKind.TYPE))
                .withMessage("kinds");
    }

    /**
     * Declares one token in an unrelated registry.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum ForeignKind implements KindDeclaration {
        /**
         * Foreign token kind with the same numeric id as the fixture word.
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
