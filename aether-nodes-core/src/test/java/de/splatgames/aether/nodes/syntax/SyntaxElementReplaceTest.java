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
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies persistent single-element replacement and source detachment.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SyntaxElementReplaceTest {

    @Test
    @DisplayName("token replacement rebuilds only its ancestor path and leaves the old tree unchanged")
    void replacesTokenPersistently() {
        final SyntaxTree oldTree = SyntaxFixtures.config();
        final SyntaxToken integer = oldTree.root().children().getFirst()
                .child(SyntaxFixtures.VALUE).token(SyntaxFixtures.INT);
        final SyntaxTree replaced = integer.replaceWith(integer.green().withTokenText("9"));

        assertAll(
                () -> assertThat(replaced.text()).isEqualTo("a = 9 # c\nb = 2\n"),
                () -> assertThat(oldTree.text()).isEqualTo("a = 1 # c\nb = 2\n"),
                () -> assertThat(replaced.unit()).isNull(),
                () -> assertThat(replaced.green().child(1)).isSameAs(oldTree.green().child(1)));
    }

    @Test
    @DisplayName("node and root replacement produce detached trees")
    void replacesNestedNodeAndRoot() {
        final SyntaxTree tree = SyntaxFixtures.config().withUnit(SourceId.of(4));
        final SyntaxNode value = tree.root().children().getFirst().child(SyntaxFixtures.VALUE);
        final GreenNode replacement = GreenNode.of(
                SyntaxFixtures.VALUE,
                List.of(GreenToken.of(SyntaxFixtures.INT, "8")));
        final SyntaxTree nested = value.replaceWith(replacement);
        final GreenNode rootReplacement = GreenNode.of(SyntaxFixtures.LIST, List.of());
        final SyntaxTree root = tree.root().replaceWith(rootReplacement);

        assertAll(
                () -> assertThat(nested.text()).startsWith("a = 8"),
                () -> assertThat(nested.unit()).isNull(),
                () -> assertThat(root.green()).isSameAs(rootReplacement),
                () -> assertThat(root.unit()).isNull(),
                () -> assertThat(nested.withUnit(SourceId.of(4)).unit()).isEqualTo(SourceId.of(4)));
    }

    @Test
    @DisplayName("a tree root cannot be replaced by a token")
    void rootRejectsTokenReplacement() {
        final SyntaxNode root = SyntaxFixtures.config().root();

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> root.replaceWith(GreenToken.of(SyntaxFixtures.IDENT, "x")))
                        .withMessageContaining("FILE").withMessageContaining("IDENT"),
                () -> assertThatNullPointerException().isThrownBy(() -> root.replaceWith(null))
                        .withMessageContaining("replacement"));
    }
}
