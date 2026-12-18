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

package de.splatgames.aether.nodes.syntax.edit;

import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies annotation identity and deterministic operation descriptions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EditAnnotationTest {

    @Test
    @DisplayName("annotations use identity equality even within one editor")
    void annotationsUseIdentityEquality() {
        final SyntaxTree tree = EditFixtures.attached();
        final SyntaxEditor editor = SyntaxEditor.on(tree);
        final EditAnnotation first = editor.insertChildren(tree.root(), 0, List.of());
        final EditAnnotation second = editor.insertChildren(tree.root(), 0, List.of());

        assertThat(first).isNotEqualTo(second);
    }

    @Test
    @DisplayName("toString identifies replacement and insertion operations without identity hashes")
    void toStringDescribesOperation() {
        final SyntaxTree tree = EditFixtures.attached();
        final SyntaxElement first = tree.root().element(0);
        final SyntaxEditor editor = SyntaxEditor.on(tree);
        final EditAnnotation replacement = editor.replace(
                first, GreenToken.of(EditFixtures.IDENT, "x"));
        editor.delete(tree.root().element(1));
        final EditAnnotation before = editor.insertBefore(
                tree.root().element(2), List.of(GreenToken.of(EditFixtures.IDENT, "y")));
        final EditAnnotation children = editor.insertChildren(tree.root(), 3, List.of());

        assertAll(
                () -> assertThat(replacement)
                        .hasToString("EditAnnotation[#0 replace of ENTRY@0..10]"),
                () -> assertThat(before)
                        .hasToString("EditAnnotation[#2 insert at gap 2 of FILE@0..16]"),
                () -> assertThat(children)
                        .hasToString("EditAnnotation[#3 insert at gap 3 of FILE@0..16]"));
    }
}
