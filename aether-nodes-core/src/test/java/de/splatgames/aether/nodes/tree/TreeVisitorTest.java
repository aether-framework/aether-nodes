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

package de.splatgames.aether.nodes.tree;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that the optional departure callback has a no-op default.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TreeVisitorTest {

    @Test
    @DisplayName("a visitor implementing only enter completes a full walk")
    void usesDefaultLeave() {
        final AtomicInteger entries = new AtomicInteger();
        final TreeVisitor<TestTrees.Node> visitor = new EntryOnlyVisitor(entries);

        Traversal.over(TestTrees.SHAPE).walk(TestTrees.canonical(), visitor);

        assertThat(entries).hasValue(7);
    }

    /**
     * Counts entries and inherits the no-op departure implementation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class EntryOnlyVisitor implements TreeVisitor<TestTrees.Node> {

        /**
         * Receives the entry count.
         */
        @NotNull
        private final AtomicInteger entries;

        /**
         * Retains the mutable test counter.
         *
         * @param entries the entry counter
         */
        private EntryOnlyVisitor(@NotNull final AtomicInteger entries) {
            this.entries = entries;
        }

        /**
         * Counts a node and continues.
         *
         * @param node the entered node
         * @param path the current path
         * @return {@link WalkControl#CONTINUE}
         */
        @NotNull
        @Override
        public WalkControl enter(@NotNull final TestTrees.Node node,
                @NotNull final TreePath<TestTrees.Node> path) {
            this.entries.incrementAndGet();
            return WalkControl.CONTINUE;
        }
    }
}
