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

package de.splatgames.aether.nodes.examples.snippets.core;

import de.splatgames.aether.nodes.tree.NodeMap;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the values stated beside compiled tree traversal snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TreeSnippetsTest {

    @Test
    @DisplayName("tree snippet comments match their returned values")
    void commentsMatchReturnedValues() {
        final NodeMap<TreeSnippets.Entry, Integer> depths = TreeSnippets.nodeSideTable();
        final List<String> keys = depths.keys().stream().map(TreeSnippets.Entry::name).toList();
        final List<Integer> values = depths.keys().stream().map(depths::get).toList();

        assertAll(
                () -> assertEquals(500L, TreeSnippets.treeShapeFold()),
                () -> assertEquals(
                        List.of("", "src", "Main.java", "Util.java", "docs"),
                        TreeSnippets.walkWithControl()),
                () -> assertEquals(5, depths.size()),
                () -> assertTrue(depths.isFrozen()),
                () -> assertEquals(List.of("src", "Main.java", "Util.java", "docs", "guide.md"), keys),
                () -> assertEquals(List.of(1, 2, 2, 1, 2), values),
                () -> assertEquals(List.of("docs", ""), TreeSnippets.ancestorChain()),
                () -> assertEquals(List.of("", "src", "docs"), TreeSnippets.cursorNavigation()),
                () -> assertEquals(1_023, TreeSnippets.cancellableTraversal()));
    }
}
