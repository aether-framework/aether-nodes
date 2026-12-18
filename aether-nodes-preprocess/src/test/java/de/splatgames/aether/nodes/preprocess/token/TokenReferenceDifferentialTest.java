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

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.BracketPair;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.source.ProvenanceDetail;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.SplittableRandom;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Differentially compares the token engine with an independent bounded macro oracle.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenReferenceDifferentialTest {

    /**
     * Candidate macro names.
     */
    private static final String @NotNull [] NAMES = {"A", "B", "C", "D", "E", "F"};
    /**
     * Fixed deterministic random seeds.
     */
    private static final long @NotNull [] SEEDS = {
        0x1357_9BDF_2468_ACEL,
        0x0BAD_F00D_CAFE_BABEL,
        0x55AA_33CC_77EE_11DDL,
        0x6A09_E667_F3BC_C909L
    };

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("two thousand seeded macro programs agree with the oracle and across detail modes")
    void agreesWithReferenceAndAcrossDetails() {
        final TokenPreprocessor fullEngine = engine(ProvenanceDetail.FULL);
        final TokenPreprocessor flattenedEngine = engine(ProvenanceDetail.FLATTENED);
        final TokenPreprocessor noneEngine = engine(ProvenanceDetail.NONE);
        int caseNumber = 0;
        for (final long seed : SEEDS) {
            final SplittableRandom random = new SplittableRandom(seed);
            for (int iteration = 0; iteration < 500; iteration++) {
                final Program program = program(random);
                final Reference.Result expected = Reference.expand(program.reference(), program.inputTokens());
                final Run full = run(fullEngine, program.source(), program.table());
                final Run flattened = run(flattenedEngine, program.source(), program.table());
                final Run none = run(noneEngine, program.source(), program.table());
                final String description = "case " + caseNumber + " seed 0x" + Long.toHexString(seed);

                assertThat(texts(flattened.output())).as(description + " flattened texts")
                        .isEqualTo(texts(full.output()));
                assertThat(texts(none.output())).as(description + " none texts")
                        .isEqualTo(texts(full.output()));
                assertThat(kinds(flattened.output())).as(description + " flattened kinds")
                        .isEqualTo(kinds(full.output()));
                assertThat(kinds(none.output())).as(description + " none kinds")
                        .isEqualTo(kinds(full.output()));
                assertThat(MiniCpp.codes(flattened.diagnostics())).as(description + " flattened diagnostics")
                        .isEqualTo(MiniCpp.codes(full.diagnostics()));
                assertThat(MiniCpp.codes(none.diagnostics())).as(description + " none diagnostics")
                        .isEqualTo(MiniCpp.codes(full.diagnostics()));
                if (!expected.error() && MiniCpp.codes(full.diagnostics()).isEmpty()) {
                    assertThat(texts(full.output())).as(description + " oracle spellings")
                            .isEqualTo(expected.tokens());
                }
                caseNumber++;
            }
        }
        assertThat(caseNumber).isEqualTo(2_000);
    }

    @Test
    @DisplayName("the independent oracle handles variadic arguments and optional groups")
    void referenceHandlesVariadicOperators() {
        final List<Reference.Macro> definitions = List.of(
                new Reference.Macro(
                        "V", List.of("x"), true,
                        List.of("x", "__VA_OPT__", "(", "+", "__VA_ARGS__", ")")),
                new Reference.Macro(
                        "S", List.of(), true,
                        List.of("#", "__VA_ARGS__")),
                new Reference.Macro(
                        "P", List.of(), true,
                        List.of("p", "##", "__VA_OPT__", "(", "v", ")", "##", "q")));

        assertThat(Reference.expand(definitions, List.of("V", "(", "a", ")"))).satisfies(
                result -> assertThat(result.error()).isFalse(),
                result -> assertThat(result.tokens()).containsExactly("a"));
        assertThat(Reference.expand(definitions, List.of("V", "(", "a", ",", "b", ",", "c", ")")))
                .satisfies(
                        result -> assertThat(result.error()).isFalse(),
                        result -> assertThat(result.tokens()).containsExactly("a", "+", "b", ",", "c"));
        assertThat(Reference.expand(definitions, List.of("S", "(", "a", "+", "b", ")"))).satisfies(
                result -> assertThat(result.error()).isFalse(),
                result -> assertThat(result.tokens()).containsExactly("\"a + b\""));
        assertThat(Reference.expand(definitions, List.of("P", "(", ")"))).satisfies(
                result -> assertThat(result.error()).isFalse(),
                result -> assertThat(result.tokens()).containsExactly("pq"));
        assertThat(Reference.expand(definitions, List.of("P", "(", "a", ")"))).satisfies(
                result -> assertThat(result.error()).isFalse(),
                result -> assertThat(result.tokens()).containsExactly("pvq"));
    }

    /**
     * Generates one bounded macro program.
     *
     * @param random deterministic random source
     * @return generated definitions and input
     */
    @NotNull
    private static Program program(@NotNull final SplittableRandom random) {
        final int macroCount = random.nextInt(1, NAMES.length + 1);
        final ArrayList<List<String>> parameterLists = new ArrayList<>(macroCount);
        final ArrayList<Boolean> variadicFlags = new ArrayList<>(macroCount);
        final ArrayList<String> objectNames = new ArrayList<>();
        for (int index = 0; index < macroCount; index++) {
            final List<String> parameters = random.nextBoolean()
                    ? List.of("x", "y").subList(0, random.nextInt(3)) : null;
            final boolean variadic = parameters != null && random.nextInt(4) == 0;
            parameterLists.add(parameters);
            variadicFlags.add(variadic);
            if (parameters == null) {
                objectNames.add(NAMES[index]);
            }
        }
        final ArrayList<MacroDefinition> definitions = new ArrayList<>(macroCount);
        final ArrayList<Reference.Macro> reference = new ArrayList<>(macroCount);
        for (int index = 0; index < macroCount; index++) {
            final List<String> parameters = parameterLists.get(index);
            final boolean variadic = variadicFlags.get(index);
            final List<String> body = body(random, objectNames, parameters, variadic);
            final TokenBuffer bodyTokens = MiniCpp.tokens(String.join(" ", body));
            final TokenSlice slice = TokenSlice.of(bodyTokens, 0, bodyTokens.size() - 1);
            final MacroDefinition definition = parameters == null
                    ? ObjectMacro.of(NAMES[index], slice)
                    : FunctionMacro.of(NAMES[index], parameters, variadic, slice);
            definitions.add(definition);
            reference.add(new Reference.Macro(NAMES[index], parameters, variadic, body));
        }
        final ArrayList<String> input = new ArrayList<>();
        final int chunks = random.nextInt(1, 21);
        for (int chunk = 0; chunk < chunks; chunk++) {
            if (random.nextInt(4) != 0) {
                final int macro = random.nextInt(macroCount);
                input.add(NAMES[macro]);
                final List<String> parameters = parameterLists.get(macro);
                if (parameters != null) {
                    input.add("(");
                    int argumentCount = 0;
                    for (int parameter = 0; parameter < parameters.size(); parameter++) {
                        if (argumentCount > 0) {
                            input.add(",");
                        }
                        input.add(argument(random));
                        argumentCount++;
                    }
                    if (variadicFlags.get(macro)) {
                        final int variadicCount = random.nextInt(3);
                        for (int variadic = 0; variadic < variadicCount; variadic++) {
                            if (argumentCount > 0) {
                                input.add(",");
                            }
                            input.add(argument(random));
                            argumentCount++;
                        }
                    }
                    input.add(")");
                }
            } else {
                input.add(argument(random));
            }
        }
        return new Program(
                MacroTable.of(definitions), List.copyOf(reference), List.copyOf(input), String.join(" ", input));
    }

    /**
     * Generates one valid replacement-token list.
     *
     * @param random deterministic random source
     * @param objectNames object-like macro names safe to emit without call syntax
     * @param parameters parameters, or {@code null} for object-like
     * @param variadic whether the function-like definition is variadic
     * @return replacement token spellings
     */
    @NotNull
    private static List<String> body(@NotNull final SplittableRandom random,
            @NotNull final List<String> objectNames,
            @Nullable final List<String> parameters,
            final boolean variadic) {
        final ArrayList<String> body = new ArrayList<>();
        final int pieces = random.nextInt(7);
        for (int piece = 0; piece < pieces; piece++) {
            final int parameterChoices = parameters == null || parameters.isEmpty() ? 0 : 3;
            int choice = random.nextInt(4 + parameterChoices + (variadic ? 4 : 0));
            if (choice < 4) {
                appendLiteralPiece(body, random, objectNames, choice);
                continue;
            }
            choice -= 4;
            if (choice < parameterChoices) {
                appendParameterPiece(body, random, Objects.requireNonNull(parameters, "parameters"), choice);
                continue;
            }
            choice -= parameterChoices;
            switch (choice) {
                case 0 -> body.add("__VA_ARGS__");
                case 1 -> {
                    body.add("#");
                    body.add("__VA_ARGS__");
                }
                case 2 -> {
                    body.add("__VA_ARGS__");
                    body.add("##");
                    body.add("z");
                }
                case 3 -> {
                    body.add("__VA_OPT__");
                    body.add("(");
                    body.add("v");
                    body.add(")");
                }
                default -> throw new AssertionError("unreachable variadic replacement choice");
            }
        }
        return List.copyOf(body);
    }

    /**
     * Adds one literal replacement piece.
     *
     * @param body destination replacement list
     * @param random deterministic random source
     * @param objectNames object-like macro names safe as bare references
     * @param choice literal choice from zero through three
     */
    private static void appendLiteralPiece(@NotNull final List<String> body,
            @NotNull final SplittableRandom random,
            @NotNull final List<String> objectNames,
            final int choice) {
        switch (choice) {
            case 0 -> body.add(argument(random));
            case 1 -> body.add(objectNames.isEmpty()
                    ? argument(random) : objectNames.get(random.nextInt(objectNames.size())));
            case 2 -> body.add("+");
            case 3 -> {
                body.add("(");
                body.add(argument(random));
                body.add(")");
            }
            default -> throw new AssertionError("unreachable literal replacement choice");
        }
    }

    /**
     * Adds one fixed-parameter replacement piece.
     *
     * @param body destination replacement list
     * @param random deterministic random source
     * @param parameters non-empty fixed parameter list
     * @param choice parameter choice from zero through two
     */
    private static void appendParameterPiece(@NotNull final List<String> body,
            @NotNull final SplittableRandom random,
            @NotNull final List<String> parameters,
            final int choice) {
        final String parameter = parameters.get(random.nextInt(parameters.size()));
        switch (choice) {
            case 0 -> body.add(parameter);
            case 1 -> {
                body.add("#");
                body.add(parameter);
            }
            case 2 -> {
                body.add(parameter);
                body.add("##");
                body.add("z");
            }
            default -> throw new AssertionError("unreachable parameter replacement choice");
        }
    }

    /**
     * Generates one safe ordinary argument token.
     *
     * @param random deterministic random source
     * @return identifier spelling
     */
    @NotNull
    private static String argument(@NotNull final SplittableRandom random) {
        return switch (random.nextInt(4)) {
            case 0 -> "a";
            case 1 -> "b";
            case 2 -> "c";
            default -> "n";
        };
    }

    /**
     * Creates one engine at a selected detail mode.
     *
     * @param detail provenance detail
     * @return configured reusable engine
     */
    @NotNull
    private static TokenPreprocessor engine(@NotNull final ProvenanceDetail detail) {
        return TokenPreprocessor.builder(MiniCpp.VOCABULARY, MiniCpp.LEXER)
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
                .detail(detail)
                .build();
    }

    /**
     * Runs one generated case.
     *
     * @param engine configured engine
     * @param source root source text
     * @param table predefined definitions
     * @return diagnostics and output
     */
    @NotNull
    private static Run run(@NotNull final TokenPreprocessor engine,
            @NotNull final String source,
            @NotNull final MacroTable table) {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("random.c", source));
        final Diagnostics diagnostics = Diagnostics.create();
        return new Run(diagnostics, engine.run(PreprocessRequest.of(root, diagnostics), table));
    }

    /**
     * Collects non-EOF output texts.
     *
     * @param output expanded output
     * @return spellings in order
     */
    @NotNull
    private static List<String> texts(@NotNull final ExpandedTokens output) {
        final ArrayList<String> result = new ArrayList<>(Math.max(0, output.size() - 1));
        for (int index = 0; index < output.size() - 1; index++) {
            result.add(output.text(index));
        }
        return List.copyOf(result);
    }

    /**
     * Collects kind ids including EOF.
     *
     * @param output expanded output
     * @return kind ids in order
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
     * One generated differential program.
     *
     * @param table production macro table
     * @param reference oracle definitions
     * @param inputTokens input token spellings
     * @param source root source text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Program(@NotNull MacroTable table,
            @NotNull List<Reference.Macro> reference,
            @NotNull List<String> inputTokens,
            @NotNull String source) {
    }

    /**
     * One production-engine result.
     *
     * @param diagnostics run diagnostics
     * @param output expanded output
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Run(@NotNull Diagnostics diagnostics, @NotNull ExpandedTokens output) {
    }
}
