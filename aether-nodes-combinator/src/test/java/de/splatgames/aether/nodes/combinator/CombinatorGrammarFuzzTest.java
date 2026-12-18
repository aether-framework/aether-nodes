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

package de.splatgames.aether.nodes.combinator;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.lex.GrammarBugPolicy;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.TreeMode;
import de.splatgames.aether.nodes.syntax.green.GreenTreeSink;
import de.splatgames.aether.nodes.testkit.invariant.Invariants;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static de.splatgames.aether.nodes.combinator.TestGrammar.TK;
import static de.splatgames.aether.nodes.combinator.TestGrammar.kind;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes one fixed recursive signature grammar for totality, losslessness and determinism.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CombinatorGrammarFuzzTest {

    /**
     * Fixed recursive grammar shared safely by all fuzz invocations.
     */
    @NotNull
    private static final Grammar<String> GRAMMAR = createGrammar();

    /**
     * Report-mode value options with the deterministic test fuel bound.
     */
    @NotNull
    private static final ParseOptions VALUE_OPTIONS = ParseOptions.forTests()
            .withGrammarBugPolicy(GrammarBugPolicy.REPORT);

    /**
     * Report-mode event options with the deterministic test fuel bound.
     */
    @NotNull
    private static final ParseOptions TREE_OPTIONS = VALUE_OPTIONS.withTreeMode(TreeMode.EVENTS);

    /**
     * Relative directory containing named regression seeds.
     */
    @NotNull
    private static final Path SEED_DIRECTORY = Path.of(
            "src/test/resources/de/splatgames/aether/nodes/combinator/"
                    + "CombinatorGrammarFuzzTestInputs/parsesArbitraryTokens");

    @FuzzTest
    @DisplayName("arbitrary signature tokens parse totally, losslessly and deterministically")
    void parsesArbitraryTokens(@NotNull final FuzzedDataProvider data) throws Exception {
        verify(data.consumeRemainingAsAsciiString());
    }

    @Test
    @DisplayName("named fuzz seeds replay valid, missing, nested, stray and empty shapes")
    void namedSeedsReachIntendedShapes() throws Exception {
        final ParseResult<String> valid = verify(readSeed("valid"));
        final ParseResult<String> missing = verify(readSeed("missing"));
        final ParseResult<String> nested = verify(readSeed("nested"));
        final ParseResult<String> stray = verify(readSeed("stray"));
        final ParseResult<String> empty = verify(readSeed("empty"));

        assertAll(
                () -> assertThat(valid.diagnostics()).isEmpty(),
                () -> assertThat(valid.value()).isEqualTo("get()"),
                () -> assertThat(missing.diagnostics()).isNotEmpty(),
                () -> assertThat(nested.value()).contains("Box<List<T>>", "Item x"),
                () -> assertThat(stray.diagnostics()).isNotEmpty(),
                () -> assertThat(empty.status().name()).isEqualTo("INCOMPLETE"));
    }

    /**
     * Applies all fuzz oracles and returns the first value-mode result for seed-shape assertions.
     *
     * @param text arbitrary ASCII source text
     * @return the first deterministic value-mode result
     * @throws Exception if the lossless invariant reports a violation
     */
    @NotNull
    private static ParseResult<String> verify(@NotNull final String text) throws Exception {
        final TokenBuffer tokens = TestGrammar.tokens(text);
        final ParseResult<String> first = GRAMMAR.parse(tokens, VALUE_OPTIONS, Diagnostics.create());
        final ParseResult<String> second = GRAMMAR.parse(
                TestGrammar.tokens(text), VALUE_OPTIONS, Diagnostics.create());
        final ParseResult<String> tree = GRAMMAR.parseTree(
                TestGrammar.tokens(text), kind(TK.ROOT), TREE_OPTIONS, Diagnostics.create());
        final ParseResult<String> secondTree = GRAMMAR.parseTree(
                TestGrammar.tokens(text), kind(TK.ROOT), TREE_OPTIONS, Diagnostics.create());

        assertAll(
                () -> assertThat(first.status().name())
                        .isIn("COMPLETE", "INCOMPLETE", "INVALID", "EMPTY"),
                () -> assertThat(first.aborted()).isFalse(),
                () -> assertThat(tree.aborted()).isFalse(),
                () -> assertThat(first.diagnostics()).noneMatch(diagnostic -> diagnostic.severity() == Severity.BUG),
                () -> assertThat(first.suppressedDiagnostics())
                        .noneMatch(diagnostic -> diagnostic.severity() == Severity.BUG),
                () -> assertThat(tree.diagnostics()).noneMatch(diagnostic -> diagnostic.severity() == Severity.BUG),
                () -> assertThat(tree.suppressedDiagnostics())
                        .noneMatch(diagnostic -> diagnostic.severity() == Severity.BUG),
                () -> {
                    if (!first.hasErrors()) {
                        assertThat(first.value()).isNotNull();
                    }
                },
                () -> assertThat(first.value()).isEqualTo(second.value()),
                () -> assertThat(diagnosticTexts(first.diagnostics()))
                        .isEqualTo(diagnosticTexts(second.diagnostics())),
                () -> assertThat(tree.events()).isNotNull(),
                () -> assertThat(tree.events().dump()).isEqualTo(secondTree.events().dump()),
                () -> assertThat(diagnosticTexts(tree.diagnostics()))
                        .isEqualTo(diagnosticTexts(secondTree.diagnostics())));

        Invariants.lossless(input -> {
            final TokenBuffer inputTokens = TestGrammar.tokens(input);
            return GRAMMAR.parseTree(inputTokens, kind(TK.ROOT), TREE_OPTIONS, Diagnostics.create())
                    .replay(GreenTreeSink.builder(inputTokens).build());
        }).check(text);
        return first;
    }

    /**
     * Builds the fixed contextual, speculative and recursively generic signature grammar.
     *
     * @return the immutable reusable grammar
     */
    @NotNull
    private static Grammar<String> createGrammar() {
        final Syntax<String> identifier = Combinators.text(kind(TK.IDENT));
        final SyntaxRef<String> type = Combinators.ref("type");
        final Syntax<List<String>> genericSuffix = Combinators.token(kind(TK.LT))
                .then(type.separatedBy(Combinators.token(kind(TK.COMMA))))
                .followedBy(Combinators.token(kind(TK.GT)));
        final Syntax<String> generic = identifier.then(genericSuffix,
                (name, arguments) -> name + '<' + String.join(",", arguments) + '>');
        final Syntax<String> qualified = identifier.then(
                Combinators.token(kind(TK.DOT)).then(identifier).many(),
                (head, tail) -> head + String.join("", tail));
        type.set(Combinators.attemptAnyOf(generic, qualified));

        final Syntax<String> contextual = Combinators.contextual(
                kind(TK.IDENT), "get", kind(TK.GET)).map(token -> "get");
        final Syntax<String> head = Combinators.attemptAnyOf(contextual, type);
        final Syntax<String> parameter = type.then(identifier, (valueType, name) -> valueType + ' ' + name);
        final OptionalSyntax<List<String>> parameters = parameter.separatedBy(
                Combinators.token(kind(TK.COMMA)));
        final Syntax<String> signature = head.followedBy(Combinators.token(kind(TK.LP)))
                .then(parameters, (name, values) -> {
                    final List<String> parts = new ArrayList<>();
                    parts.addAll(values);
                    return name + '(' + String.join(",", parts) + ')';
                })
                .followedBy(Combinators.token(kind(TK.RP)));
        return Grammar.of(TestGrammar.vocabulary(), signature);
    }

    /**
     * Converts diagnostics to stable code-and-message strings for determinism checks.
     *
     * @param diagnostics ordered diagnostics
     * @return ordered code-and-message strings
     */
    @NotNull
    private static List<String> diagnosticTexts(@NotNull final List<Diagnostic> diagnostics) {
        return diagnostics.stream()
                .map(diagnostic -> diagnostic.code().id() + ':' + diagnostic.message().toPlainString())
                .toList();
    }

    /**
     * Reads one named seed without loading Jazzer implementation classes.
     *
     * @param name the seed file name
     * @return its exact UTF-8 contents
     * @throws IOException if the seed cannot be read
     */
    @NotNull
    private static String readSeed(@NotNull final String name) throws IOException {
        return Files.readString(SEED_DIRECTORY.resolve(name), StandardCharsets.UTF_8);
    }
}
