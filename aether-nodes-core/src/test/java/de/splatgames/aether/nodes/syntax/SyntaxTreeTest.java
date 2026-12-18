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

package de.splatgames.aether.nodes.syntax;

import de.splatgames.aether.nodes.source.SourceId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies syntax-tree construction, attachment and bounded description contracts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SyntaxTreeTest {

    @Test
    @DisplayName("detached trees expose exact text and an identity-stable root")
    void detachedTreeExposesTextAndRoot() {
        final SyntaxTree tree = SyntaxFixtures.config();

        assertAll(
                () -> assertThat(tree.unit()).isNull(),
                () -> assertThat(tree.text()).isEqualTo("a = 1 # c\nb = 2\n"),
                () -> assertThat(tree.textLength()).isEqualTo(16),
                () -> assertThat(tree.root()).isSameAs(tree.root()),
                () -> assertThat(tree.root().parent()).isNull(),
                () -> assertThat(tree.root().indexInParent()).isEqualTo(-1));
    }

    @Test
    @DisplayName("withUnit creates a distinct tree sharing the green root")
    void withUnitSharesOnlyGreenRoot() {
        final SyntaxTree detached = SyntaxFixtures.config();
        final SourceId unit = SourceId.of(7);
        final SyntaxTree attached = detached.withUnit(unit);

        assertAll(
                () -> assertThat(attached).isNotSameAs(detached),
                () -> assertThat(attached.green()).isSameAs(detached.green()),
                () -> assertThat(attached.unit()).isEqualTo(unit),
                () -> assertThat(detached.unit()).isNull(),
                () -> assertThat(attached.root()).isNotEqualTo(detached.root()));
    }

    @Test
    @DisplayName("of accepts a null unit and rejects a null root")
    void ofValidatesRootOnly() {
        final SyntaxTree fixture = SyntaxFixtures.config();

        assertAll(
                () -> assertThat(SyntaxTree.of(fixture.green(), null).unit()).isNull(),
                () -> assertThatNullPointerException().isThrownBy(() -> SyntaxTree.of(null, SourceId.of(0)))
                        .withMessageContaining("root"),
                () -> assertThatNullPointerException().isThrownBy(() -> SyntaxTree.detached(null))
                        .withMessageContaining("root"));
    }

    @Test
    @DisplayName("tree equality remains identity based and string conversion stays bounded")
    void identityAndStringFormAreBounded() {
        final SyntaxTree first = SyntaxFixtures.config();
        final SyntaxTree second = SyntaxTree.detached(first.green());

        assertAll(
                () -> assertThat(first).isNotEqualTo(second),
                () -> assertThat(first.toString()).isEqualTo("SyntaxTree[unit=detached, root=FILE, length=16]"),
                () -> assertThat(first.toString()).doesNotContain("\n"));
    }
}
