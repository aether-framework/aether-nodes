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

package de.splatgames.aether.nodes.preprocess.token;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.BracketPair;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.preprocess.OverflowAction;
import de.splatgames.aether.nodes.preprocess.PreprocessLimits;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.source.ProvenanceDetail;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes bounded token preprocessing and replays named structural seeds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenPreprocessorFuzzTest {

    /**
     * Names available to generated definitions.
     */
    private static final String @NotNull [] NAMES = {"A", "B", "C", "D", "E", "F", "G", "H"};
    /**
     * Complete bounded spelling alphabet used for bodies and root input.
     */
    private static final String @NotNull [] SPELLINGS = {
        "a", "b", "x", "y", "A", "B", "C", "D", "E", "F", "G", "H",
        "1", "2", "+", "-", "(", ")", ",", "#", "##", "__VA_ARGS__", "__VA_OPT__",
        "[", "]", "{", "}", "\"s\""
    };
    /**
     * Small finite limits for arbitrary generated programs.
     */
    @NotNull
    private static final PreprocessLimits LIMITS = PreprocessLimits.defaults()
            .withMaxSteps(10_000L)
            .withMaxOutputTokens(50_000L)
            .withMaxOutputPerInvocation(10_000)
            .withMaxExpansionDepth(32);
    /**
     * Directory containing named token-engine seeds.
     */
    @NotNull
    private static final Path SEED_DIRECTORY = Path.of(
            "src/test/resources/de/splatgames/aether/nodes/preprocess/token/"
                    + "TokenPreprocessorFuzzTestInputs/expandsBounded");

    @FuzzTest
    @DisplayName("generated macro tables and token inputs terminate and agree across detail modes")
    void expandsBounded(@NotNull final FuzzedDataProvider data) {
        final ProvenanceDetail detail = ProvenanceDetail.values()[
                data.consumeInt(0, ProvenanceDetail.values().length - 1)];
        final Program program = program(data);
        verify(program.source(), program.table(), detail);
    }

    @Test
    @DisplayName("named seeds replay bombs paste stringize optional and malformed invocations")
    void namedSeedsReachIntendedShapes() throws IOException {
        final Run bomb = run(readSeed("bomb"), doublingTable(), ProvenanceDetail.NONE);
        final Run paste = run(readSeed("paste"), MiniCpp.table("P(x,y) x ## y"), ProvenanceDetail.FULL);
        final Run stringize = run(readSeed("stringize"), MiniCpp.table("S(x) # x"), ProvenanceDetail.FULL);
        final Run optional = run(
                readSeed("vaopt"), MiniCpp.table("V(...) __VA_OPT__(x)"), ProvenanceDetail.FULL);
        final Run unterminated = run(
                readSeed("unterminated"), MiniCpp.table("F(x) x"), ProvenanceDetail.FULL);
        final MacroTable proceduralFree = MiniCpp.table("A 1", "F(x) x + A");
        final String ordinaryInput = readSeed("procedural-free");

        verify(ordinaryInput, proceduralFree, ProvenanceDetail.FLATTENED);
        assertAll(
                () -> assertThat(MiniCpp.codes(bomb.diagnostics())).containsExactly("AN0480"),
                () -> assertThat(MiniCpp.spellings(paste.output())).isEqualTo("ab"),
                () -> assertThat(MiniCpp.spellings(stringize.output())).isEqualTo("\"a + b\""),
                () -> assertThat(MiniCpp.spellings(optional.output())).isEqualTo("x"),
                () -> assertThat(MiniCpp.codes(unterminated.diagnostics())).containsExactly("AN0441"),
                () -> assertThat(proceduralFree.macros())
                        .noneMatch(ProceduralMacro.class::isInstance));
    }

    /**
     * Generates one bounded macro table and root token stream.
     *
     * @param data fuzz-data source
     * @return immutable generated program
     */
    @NotNull
    private static Program program(@NotNull final FuzzedDataProvider data) {
        final int definitionCount = data.consumeInt(0, NAMES.length);
        final ArrayList<MacroDefinition> definitions = new ArrayList<>(definitionCount);
        for (int index = 0; index < definitionCount; index++) {
            final boolean function = data.consumeBoolean();
            final String body = tokenText(data, 16);
            final TokenBuffer tokens = MiniCpp.tokens(body);
            final TokenSlice slice = TokenSlice.of(tokens, 0, tokens.size() - 1);
            if (function) {
                final int parameterCount = data.consumeInt(0, 2);
                final List<String> parameters = List.of("x", "y").subList(0, parameterCount);
                definitions.add(FunctionMacro.of(NAMES[index], parameters, data.consumeBoolean(), slice));
            } else {
                definitions.add(ObjectMacro.of(NAMES[index], slice));
            }
        }
        return new Program(tokenText(data, 64), MacroTable.of(definitions));
    }

    /**
     * Generates one whitespace-separated token spelling sequence.
     *
     * @param data fuzz-data source
     * @param maximum maximum token count
     * @return bounded source text
     */
    @NotNull
    private static String tokenText(@NotNull final FuzzedDataProvider data, final int maximum) {
        final int count = data.consumeInt(0, maximum);
        final StringBuilder result = new StringBuilder(count * 4);
        for (int index = 0; index < count; index++) {
            if (index > 0) {
                result.append(' ');
            }
            result.append(SPELLINGS[data.consumeInt(0, SPELLINGS.length - 1)]);
        }
        return result.toString();
    }

    /**
     * Verifies cross-mode token, spelling, report, and diagnostic invariants.
     *
     * @param source root source text
     * @param table immutable predefined macros
     * @param selectedDetail detail mode selected from fuzz data
     */
    private static void verify(@NotNull final String source,
            @NotNull final MacroTable table,
            @NotNull final ProvenanceDetail selectedDetail) {
        final Run selected = run(source, table, selectedDetail);
        final Run full = selectedDetail == ProvenanceDetail.FULL
                ? selected : run(source, table, ProvenanceDetail.FULL);
        final Run none = selectedDetail == ProvenanceDetail.NONE
                ? selected : run(source, table, ProvenanceDetail.NONE);

        assertOutput(full);
        assertOutput(none);
        assertAll(
                () -> assertThat(texts(none.output())).isEqualTo(texts(full.output())),
                () -> assertThat(kinds(none.output())).isEqualTo(kinds(full.output())),
                () -> assertThat(MiniCpp.codes(none.diagnostics()))
                        .isEqualTo(MiniCpp.codes(full.diagnostics())),
                () -> assertThat(texts(selected.output())).isEqualTo(texts(full.output())),
                () -> assertThat(kinds(selected.output())).isEqualTo(kinds(full.output())));
        assertFullSpellings(full.output());
    }

    /**
     * Verifies finite report values, EOF termination, and effective-error proof.
     *
     * @param run completed run
     */
    private static void assertOutput(@NotNull final Run run) {
        assertAll(
                () -> assertThat(run.output().size()).isPositive(),
                () -> assertThat(run.output().kind(run.output().size() - 1).isEof()).isTrue(),
                () -> assertThat(run.output().report().steps()).isLessThanOrEqualTo(LIMITS.maxSteps()),
                () -> assertThat(run.output().report().outputSize())
                        .isLessThanOrEqualTo(LIMITS.maxOutputTokens()),
                () -> assertThat(run.output().report().budgetExhausted()
                        && run.output().errorProof() == null).isFalse());
    }

    /**
     * Verifies that full-detail public provenance resolves to every authoritative non-error spelling.
     *
     * @param output full-detail output
     */
    private static void assertFullSpellings(@NotNull final ExpandedTokens output) {
        for (int index = 0; index < output.size() - 1; index++) {
            if (!output.kind(index).isError()) {
                final Span spelling = output.sources().spelling(output.location(index));
                assertThat(output.sources().text(spelling)).isEqualTo(output.text(index));
            }
        }
    }

    /**
     * Runs one program in one provenance mode.
     *
     * @param source root source text
     * @param table predefined definitions
     * @param detail provenance detail
     * @return diagnostics and expanded output
     */
    @NotNull
    private static Run run(@NotNull final String source,
            @NotNull final MacroTable table,
            @NotNull final ProvenanceDetail detail) {
        final TokenPreprocessor engine = TokenPreprocessor.builder(MiniCpp.VOCABULARY, MiniCpp.LEXER)
                .identifiers(KindSet.of(MiniCpp.KINDS.kind(MiniCpp.Kind.IDENT)))
                .parentheses(new BracketPair(
                        MiniCpp.KINDS.kind(MiniCpp.Kind.L_PAREN),
                        MiniCpp.KINDS.kind(MiniCpp.Kind.R_PAREN)))
                .operators(
                        MiniCpp.KINDS.kind(MiniCpp.Kind.HASH),
                        MiniCpp.KINDS.kind(MiniCpp.Kind.HASH_HASH),
                        MiniCpp.KINDS.kind(MiniCpp.Kind.COMMA))
                .stringize(StringizeRule.cStyle(KindSet.of(
                        MiniCpp.KINDS.kind(MiniCpp.Kind.STRING),
                        MiniCpp.KINDS.kind(MiniCpp.Kind.CHAR))))
                .variadicOptional("__VA_OPT__")
                .definedOperator("defined")
                .limits(LIMITS)
                .detail(detail)
                .overflow(OverflowAction.ABORT)
                .build();
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("fuzz.c", source));
        final Diagnostics diagnostics = Diagnostics.create();
        return new Run(diagnostics, engine.run(PreprocessRequest.of(root, diagnostics), table));
    }

    /**
     * Creates a doubling program that reaches the fuzz step bound.
     *
     * @return immutable declarative macro table
     */
    @NotNull
    private static MacroTable doublingTable() {
        final String[] definitions = new String[21];
        definitions[0] = "B0 x";
        for (int index = 1; index < definitions.length; index++) {
            definitions[index] = "B" + index + " B" + (index - 1) + " B" + (index - 1);
        }
        return MiniCpp.table(definitions);
    }

    /**
     * Collects output spellings including EOF.
     *
     * @param output expanded output
     * @return immutable text list
     */
    @NotNull
    private static List<String> texts(@NotNull final ExpandedTokens output) {
        final ArrayList<String> result = new ArrayList<>(output.size());
        for (int index = 0; index < output.size(); index++) {
            result.add(output.text(index));
        }
        return List.copyOf(result);
    }

    /**
     * Collects output kind ids including EOF.
     *
     * @param output expanded output
     * @return immutable kind-id list
     */
    @NotNull
    private static List<Integer> kinds(@NotNull final ExpandedTokens output) {
        final ArrayList<Integer> result = new ArrayList<>(output.size());
        for (int index = 0; index < output.size(); index++) {
            result.add(output.kindId(index));
        }
        return List.copyOf(result);
    }

    /**
     * Reads one named UTF-8 seed.
     *
     * @param name seed file name
     * @return exact seed text
     * @throws IOException if the seed cannot be read
     */
    @NotNull
    private static String readSeed(@NotNull final String name) throws IOException {
        return Files.readString(SEED_DIRECTORY.resolve(name), StandardCharsets.UTF_8).stripTrailing();
    }

    /**
     * Generated root input and macro table.
     *
     * @param source root source text
     * @param table predefined definitions
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Program(@NotNull String source, @NotNull MacroTable table) {
    }

    /**
     * Diagnostics and expanded output from one run.
     *
     * @param diagnostics open diagnostics collector
     * @param output expanded output
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Run(@NotNull Diagnostics diagnostics, @NotNull ExpandedTokens output) {
    }
}
