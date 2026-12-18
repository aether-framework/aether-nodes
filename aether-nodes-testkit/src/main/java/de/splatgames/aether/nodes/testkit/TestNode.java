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

package de.splatgames.aether.nodes.testkit;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.net.URI;

/**
 * Describes one node in a runner-agnostic immutable test tree.
 *
 * <p>A node is either a leaf {@link TestCase} or a containing {@link TestGroup}; the permitted set is closed. Runner
 * adapters can preserve names and optional source links while translating the tree to their native test model.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=tree :
 * final TestNode tests = new TestGroup(
 *         "assignment expressions",
 *         URI.create("file:///language/ParserCases.java?line=20"),
 *         List.of(
 *                 new TestCase(
 *                         "accepts a simple assignment",
 *                         URI.create("file:///language/ParserCases.java?line=24"),
 *                         () -> {
 *                         }),
 *                 new TestCase(
 *                         "rejects a missing value",
 *                         URI.create("file:///language/ParserCases.java?line=31"),
 *                         () -> {
 *                         })));
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Source locations</h2>
 * A source is normally a file URI and may carry a query such as {@code ?line=12}. The testkit does not interpret it;
 * adapters pass it to runners or user interfaces that support navigation.
 *
 * <h2>Thread safety</h2>
 * Node structure is immutable and thread-safe. A case's callback controls the safety of its captured execution state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TestCase
 * @see TestGroup
 */
public sealed interface TestNode permits TestCase, TestGroup {

    /**
     * Returns the non-blank display name presented by runner adapters.
     *
     * @return stable non-blank test name
     */
    @NotNull
    String name();

    /**
     * Returns the optional navigable source location associated with the node.
     *
     * @return source URI, possibly with a line query, or {@code null} when unavailable
     */
    @Nullable
    URI source();
}
