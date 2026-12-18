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

import de.splatgames.aether.nodes.testkit.TestCase;
import de.splatgames.aether.nodes.testkit.TestGroup;
import de.splatgames.aether.nodes.testkit.TestNode;
import org.jetbrains.annotations.NotNull;

import java.net.URI;
import java.util.List;

/**
 * Contains the compiled runner-agnostic test-tree documentation example.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TestTreeSnippets {

    /**
     * Prevents example-container instantiation.
     */
    private TestTreeSnippets() {
    }

    /**
     * Builds a group whose leaves carry navigable source links.
     *
     * @return immutable runner-agnostic test tree
     */
    @NotNull
    public static TestNode parserCases() {
        // @formatter:off
        // @start region="tree"
        final TestNode tests = new TestGroup(
                "assignment expressions",
                URI.create("file:///language/ParserCases.java?line=20"),
                List.of(
                        new TestCase(
                                "accepts a simple assignment",
                                URI.create("file:///language/ParserCases.java?line=24"),
                                () -> {
                                }),
                        new TestCase(
                                "rejects a missing value",
                                URI.create("file:///language/ParserCases.java?line=31"),
                                () -> {
                                })));
        // @end region="tree"
        // @formatter:on
        return tests;
    }
}
