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

package de.splatgames.aether.nodes.format.cst;

import de.splatgames.aether.nodes.format.comment.CommentTestLanguage;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies post-order node callback selection.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class NodeFormatterTest {

    @Test
    @DisplayName("callbacks visit children before parents and siblings in document order")
    void visitsInPostOrder() {
        final RecordingFormatter recording = new RecordingFormatter(new TestFormatter());
        final Formatter formatter = Formatter.create(
                recording, FormatOptions.builder(CommentTestLanguage.comments()).build());

        formatter.format(CommentTestLanguage.parse("a = 1 + 2"));

        assertThat(recording.calls().stream().map(node -> node.kind().name()).toList())
                .containsExactly("LITERAL", "LITERAL", "BINARY", "ENTRY", "FILE");
    }

    @Test
    @DisplayName("the root callback runs even when descendants form verbatim error regions")
    void alwaysVisitsRoot() {
        final SyntaxTree tree = CommentTestLanguage.parse("= x");
        final RecordingFormatter recording = new RecordingFormatter(new TestFormatter());
        final Formatter formatter = Formatter.create(
                recording, FormatOptions.builder(CommentTestLanguage.comments()).build());

        formatter.format(tree);

        assertThat(recording.calls()).containsExactly(tree.root());
    }
}
