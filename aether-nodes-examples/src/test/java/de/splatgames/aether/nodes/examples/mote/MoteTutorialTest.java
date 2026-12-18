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

package de.splatgames.aether.nodes.examples.mote;

import de.splatgames.aether.nodes.LanguageResult;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.testkit.Expect;
import de.splatgames.aether.nodes.testkit.corpus.GoldenDirectory;
import de.splatgames.aether.nodes.testkit.diagnostic.CodeSpaceVerifier;
import de.splatgames.aether.nodes.testkit.dump.Dumps;
import de.splatgames.aether.nodes.testkit.fuzz.FuzzChecks;
import de.splatgames.aether.nodes.testkit.invariant.Invariants;
import de.splatgames.aether.nodes.testkit.junit.AetherDynamicTests;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/**
 * Presents the four testkit patterns used in the final tutorial part.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("Mote tutorial tests")
final class MoteTutorialTest {

    // @start region="moteTestSnapshot"
    @Test
    @DisplayName("a parser result matches an inline snapshot")
    void matchesInlineSnapshot() {
        final LanguageResult<SyntaxTree> result = Mote.parse("answer.mote", "let answer = 6 * 7;");

        Expect.expect("""
                FILE@0..19
                  LET_STMT@0..19
                    LET@0..3 "let"
                    WHITESPACE@3..4 " "
                    IDENT@4..10 "answer"
                    WHITESPACE@10..11 " "
                    EQ@11..12 "="
                    WHITESPACE@12..13 " "
                    BINARY@13..18
                      LITERAL@13..15
                        INT@13..14 "6"
                        WHITESPACE@14..15 " "
                      STAR@15..16 "*"
                      WHITESPACE@16..17 " "
                      LITERAL@17..18
                        INT@17..18 "7"
                    SEMI@18..19 ";"
                  EOF@19..19 ""
                """).assertMatches(Dumps.parse(result));
    }
    // @end

    // @start region="moteTestGolden"
    @TestFactory
    @DisplayName("successful programs match their output goldens")
    @NotNull
    Stream<DynamicNode> matchesGoldenDirectory() {
        final GoldenDirectory programs = GoldenDirectory.of(
                        Path.of("src/test/resources/examples/mote/ok"), ".mote")
                .snapshot("out", input -> snapshot(runBounded(input)))
                .check((name, input) -> parseEveryPrefix(input))
                .errorPredicate(input -> !runBounded(input).succeeded());
        return AetherDynamicTests.golden(programs);
    }

    /**
     * Runs one corpus input with a test-level timeout in addition to runtime limits.
     */
    @NotNull
    static MoteRunner.Outcome runBounded(@NotNull final String input) {
        return assertTimeoutPreemptively(
                Duration.ofSeconds(30L),
                () -> MoteRunner.run("<golden>", input, ExecutionLimits.DEFAULTS));
    }

    /**
     * Formats all observable effects of one run into a stable snapshot.
     */
    @NotNull
    static String snapshot(@NotNull final MoteRunner.Outcome outcome) {
        final String value = outcome.value() == null
                ? "<failed>"
                : MoteInterpreter.show(outcome.value());
        return outcome.output() + "value: " + value + "\n" + outcome.rendered();
    }

    /**
     * Parses and checks every UTF-16 prefix while requiring exact lossless text.
     */
    static void parseEveryPrefix(@NotNull final String input) {
        for (int end = 0; end <= input.length(); end++) {
            final String prefix = input.substring(0, end);
            final SourceMap sources = SourceMap.create(Mote.LANGUAGE.sourceLimits());
            final SourceUnit unit = sources.addRoot(SourceText.of("<prefix>", prefix));
            final Diagnostics diagnostics = Mote.LANGUAGE.newDiagnostics();
            final SyntaxTree tree = MoteChecks.parseAndCheck(unit, diagnostics);
            diagnostics.finish();
            assertEquals(prefix, tree.text());
            Objects.requireNonNull(tree.root());
        }
    }
    // @end

    // @start region="moteTestInvariants"
    @Test
    @DisplayName("lossless, range and totality invariants hold for representative text")
    void checksInvariants() {
        final List<String> inputs = List.of(
                "let answer = 6 * 7; answer",
                "fn broken(value Int) { value + }",
                "print(\"hello\", true);");
        for (final String input : inputs) {
            FuzzChecks.check(input, List.of(
                    Invariants.lossless(MoteTutorialTest::parseTree),
                    Invariants.rangeConsistency(MoteTutorialTest::parseTree),
                    Invariants.total(text -> MoteRunner.run(
                            "invariant.mote",
                            text,
                            ExecutionLimits.RESTRICTIVE.withMaxSteps(10_000L)))));
        }
    }

    /**
     * Parses one recovered syntax tree for the invariant callbacks.
     */
    @NotNull
    private static SyntaxTree parseTree(@NotNull final String input) {
        return Objects.requireNonNull(Mote.parse("invariant.mote", input).value());
    }
    // @end

    // @start region="moteTestCodes"
    @Test
    @DisplayName("the diagnostic code declaration matches its lock file")
    void checksCodeSpace() {
        CodeSpaceVerifier.assertValid(
                MoteCodes.class,
                Path.of("src/test/resources/aether-codes/MT/MoteCodes.codes"));
    }
    // @end

}
