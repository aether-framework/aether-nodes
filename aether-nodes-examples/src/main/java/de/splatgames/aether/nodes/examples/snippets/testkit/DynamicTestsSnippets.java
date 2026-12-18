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

import de.splatgames.aether.nodes.testkit.TestGroup;
import de.splatgames.aether.nodes.testkit.corpus.Corpus;
import de.splatgames.aether.nodes.testkit.corpus.GoldenDirectory;
import de.splatgames.aether.nodes.testkit.junit.AetherDynamicTests;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DynamicNode;

import java.nio.file.Path;
import java.util.stream.Stream;

/**
 * Contains compiled examples for adapting testkit trees to JUnit dynamic tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DynamicTestsSnippets {

    /**
     * Prevents example-container instantiation.
     */
    private DynamicTestsSnippets() {
    }

    /**
     * Converts a golden-directory builder for return from a JUnit test factory.
     *
     * @return generated dynamic nodes
     */
    @NotNull
    public static Stream<DynamicNode> dynamicGolden() {
        // @formatter:off
        // @start region="dynamicGolden"
        final GoldenDirectory cases = GoldenDirectory.of(Path.of("src/test/resources/parser"), ".tiny")
                .snapshot("tree", input -> parseAndDump(input))
                .check((name, input) -> requireNonEmpty(name, input));
        final Stream<DynamicNode> tests = AetherDynamicTests.golden(cases);
        // @end region="dynamicGolden"
        // @formatter:on
        return tests;
    }

    /**
     * Converts a corpus builder for return from a JUnit test factory.
     *
     * @return generated dynamic nodes
     */
    @NotNull
    public static Stream<DynamicNode> dynamicCorpus() {
        // @formatter:off
        // @start region="dynamicCorpus"
        final Corpus corpus = Corpus.of(Path.of("src/test/resources/parser/cases.corpus"))
                .expected(input -> parseAndDump(input))
                .check((name, input) -> requireNonEmpty(name, input));
        final Stream<DynamicNode> tests = AetherDynamicTests.corpus(corpus);
        // @end region="dynamicCorpus"
        // @formatter:on
        return tests;
    }

    /**
     * Converts a group's children for return from a JUnit test factory.
     *
     * @param group runner-agnostic group whose wrapper is omitted
     * @return generated dynamic nodes
     */
    @NotNull
    public static Stream<DynamicNode> dynamicNodes(@NotNull final TestGroup group) {
        // @formatter:off
        // @start region="dynamicNodes"
        final Stream<DynamicNode> tests = AetherDynamicTests.toDynamicNodes(group);
        // @end region="dynamicNodes"
        // @formatter:on
        return tests;
    }

    /**
     * Stands in for a language-specific parser dump while keeping the example independently compilable.
     *
     * @param input source text
     * @return deterministic illustrative dump
     */
    @NotNull
    private static String parseAndDump(@NotNull final String input) {
        return "INPUT " + input.length();
    }

    /**
     * Demonstrates an additional check without depending on a language implementation.
     *
     * @param name case name
     * @param input source text
     * @throws IllegalArgumentException if the example input is empty
     */
    private static void requireNonEmpty(@NotNull final String name, @NotNull final String input) {
        if (input.isEmpty()) {
            throw new IllegalArgumentException("empty input for " + name);
        }
    }
}
