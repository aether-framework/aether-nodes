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
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;

/**
 * Contains compiled golden-directory and corpus documentation examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CorpusSnippets {

    /**
     * Prevents example-container instantiation.
     */
    private CorpusSnippets() {
    }

    /**
     * Builds cases from an input directory and sibling expectations.
     *
     * @return generated runner-agnostic test tree
     */
    @NotNull
    public static TestGroup goldenDirectory() {
        // @formatter:off
        // @start region="goldenDirectory"
        final GoldenDirectory cases = GoldenDirectory.of(Path.of("src/test/resources/parser"), ".tiny")
                .snapshot("tree", input -> parseAndDump(input))
                .check((name, input) -> requireNonEmpty(name, input));
        final TestGroup tests = cases.toTests();
        // @end region="goldenDirectory"
        // @formatter:on
        return tests;
    }

    /**
     * Builds cases from one corpus file.
     *
     * @return generated runner-agnostic test tree
     */
    @NotNull
    public static TestGroup corpusFile() {
        // @formatter:off
        // @start region="corpusFile"
        final Corpus corpus = Corpus.of(Path.of("src/test/resources/parser/cases.corpus"))
                .expected(input -> parseAndDump(input))
                .check((name, input) -> requireNonEmpty(name, input));
        final TestGroup tests = corpus.toTests();
        // @end region="corpusFile"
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
