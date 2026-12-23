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

import de.splatgames.aether.nodes.testkit.dump.Dumps;
import de.splatgames.aether.nodes.testkit.fuzz.FuzzChecks;
import de.splatgames.aether.nodes.testkit.fuzz.FuzzDictionary;
import de.splatgames.aether.nodes.testkit.generate.EditGenerator;
import de.splatgames.aether.nodes.testkit.generate.FragmentVocabulary;
import de.splatgames.aether.nodes.testkit.generate.Seed;
import de.splatgames.aether.nodes.testkit.generate.TokenSequenceGenerator;
import de.splatgames.aether.nodes.testkit.growth.CpuGrowth;
import de.splatgames.aether.nodes.testkit.invariant.IncrementalCase;
import de.splatgames.aether.nodes.testkit.invariant.Invariant;
import de.splatgames.aether.nodes.testkit.invariant.Invariants;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * Supplies compiled invariant, generator and fuzz-helper examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class PropertySnippets {

    /**
     * Prevents example-container instantiation.
     */
    private PropertySnippets() {
    }

    /**
     * Runs the beginner invariant set over one malformed but recoverable input.
     */
    public static void invariantsCheck() {
        // @formatter:off
        // @start region="invariantsCheck"
        final List<Invariant<String>> invariants = List.of(
                Invariants.lossless(text -> DumpSnippets.parseTiny(text).value()),
                Invariants.rangeConsistency(text -> DumpSnippets.parseTiny(text).value()),
                Invariants.total(DumpSnippets::parseTiny));
        FuzzChecks.check("a + ?", invariants);
        // @end region="invariantsCheck"
        // @formatter:on
    }

    /**
     * Runs the dependency-free body called by a fuzz-engine adapter.
     *
     * @param raw arbitrary text supplied by the adapter
     * @throws NullPointerException if {@code raw} is {@code null}
     */
    public static void fuzzOne(@NotNull final String raw) {
        // @formatter:off
        // @start region="fuzzBody"
        final List<Invariant<String>> invariants = List.of(
                Invariants.lossless(text -> DumpSnippets.parseTiny(text).value()),
                Invariants.rangeConsistency(text -> DumpSnippets.parseTiny(text).value()),
                Invariants.total(DumpSnippets::parseTiny));
        FuzzChecks.check(FuzzChecks.cap(raw, 4_096), invariants);
        // @end region="fuzzBody"
        // @formatter:on
    }

    /**
     * Runs a fixed number of reproducible token-sequence checks.
     */
    public static void tokenSequences() {
        // @formatter:off
        // @start region="tokenSequences"
        final FragmentVocabulary vocabulary = FragmentVocabulary.of(List.of("+", "let", "x"));
        final long seed = Seed.forTest("PropertySnippets.tokenSequences");
        final TokenSequenceGenerator generator = TokenSequenceGenerator.of(vocabulary, seed);
        final List<Invariant<String>> invariants = List.of(
                Invariants.lossless(text -> DumpSnippets.parseTiny(text).value()),
                Invariants.rangeConsistency(text -> DumpSnippets.parseTiny(text).value()),
                Invariants.total(DumpSnippets::parseTiny));
        for (int index = 0; index < 8; index++) {
            FuzzChecks.check(generator.next(12), invariants, seed);
        }
        // @end region="tokenSequences"
        // @formatter:on
    }

    /**
     * Runs independently reproducible edit cases against full reparsing.
     */
    public static void seededEdits() {
        // @formatter:off
        // @start region="seededEdits"
        final FragmentVocabulary vocabulary = FragmentVocabulary.of(List.of("+", "let", "x"));
        final long seed = Seed.forTest("PropertySnippets.seededEdits");
        final Invariant<IncrementalCase> invariant = Invariants.incrementalEqualsFull(
                DumpSnippets::parseTiny,
                (tree, testCase) -> DumpSnippets.parseTiny(testCase.after()),
                result -> Dumps.tree(Objects.requireNonNull(result.value(), "tree")));
        try (Stream<IncrementalCase> cases = EditGenerator.of(vocabulary, seed).cases("a + ?", 8)) {
            cases.forEach(testCase -> FuzzChecks.check(
                    testCase.after(),
                    List.of(input -> invariant.check(testCase)),
                    seed));
        }
        // @end region="seededEdits"
        // @formatter:on
    }

    /**
     * Checks that parsing does not take quadratic time.
     *
     * @since 0.2.0
     */
    public static void cpuGrowth() {
        // @formatter:off
        // @start region="cpuGrowth"
        final String smaller = "x + ".repeat(1_000) + "x";
        final String larger = "x + ".repeat(16_000) + "x";
        final CpuGrowth growth = CpuGrowth.measure(
                () -> DumpSnippets.parseTiny(smaller),
                () -> DumpSnippets.parseTiny(larger));
        if (growth.ratio() >= 64.0) {
            throw new AssertionError("parsing sixteen times as much text: " + growth);
        }
        // @end region="cpuGrowth"
        // @formatter:on
    }

    /**
     * Renders a small sorted libFuzzer dictionary.
     *
     * @return ASCII dictionary text with one quoted fragment per line
     */
    @NotNull
    public static String fuzzDictionary() {
        // @formatter:off
        // @start region="fuzzDictionary"
        final FragmentVocabulary vocabulary = FragmentVocabulary.of(List.of("let", "=", "+"));
        return FuzzDictionary.render(vocabulary);
        // @end region="fuzzDictionary"
        // @formatter:on
    }
}
