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

package de.splatgames.aether.nodes.examples.snippets.testkit;

import de.splatgames.aether.nodes.kind.KindRegistry;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies every executable dump example used by public API documentation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DumpSnippetsTest {

    @Test
    @DisplayName("dump examples produce their documented snapshots")
    void dumpExamplesProduceDocumentedSnapshots() {
        final KindRegistry registry = KindRegistry.create();
        final SyntaxKind root = registry.register("snippet", "ROOT", KindSpec.node());
        final SyntaxKind ident = registry.register("snippet", "IDENT", KindSpec.token());
        final SyntaxTree tree = SyntaxTree.detached(GreenNode.of(root, List.of(GreenToken.of(ident, "x"))));

        assertAll(
                DumpSnippets::parseSnapshot,
                () -> assertEquals("""
                        ROOT
                          IDENT "x"
                        """, DumpSnippets.treeWithoutRanges(tree)),
                () -> assertEquals("a\\u{200B}b", DumpSnippets.escapeInvisible()),
                () -> assertEquals("""
                        open
                          bump IDENT "a"
                          bump PLUS "+"
                          open
                            error[AN0201]: stray token
                            bump UNKNOWN "?"
                          complete ERROR
                        complete ROOT
                        """, DumpSnippets.traceRecovery()));
    }
}
