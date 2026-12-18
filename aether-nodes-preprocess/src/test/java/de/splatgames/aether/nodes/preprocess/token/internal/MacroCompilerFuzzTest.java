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

package de.splatgames.aether.nodes.preprocess.token.internal;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.BracketPair;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.preprocess.OverflowAction;
import de.splatgames.aether.nodes.preprocess.PreprocessLimits;
import de.splatgames.aether.nodes.preprocess.token.FunctionMacro;
import de.splatgames.aether.nodes.preprocess.token.MacroDefinition;
import de.splatgames.aether.nodes.preprocess.token.MiniCpp;
import de.splatgames.aether.nodes.preprocess.token.ObjectMacro;
import de.splatgames.aether.nodes.preprocess.token.PasteRule;
import de.splatgames.aether.nodes.preprocess.token.StringizeRule;
import de.splatgames.aether.nodes.preprocess.token.TokenSlice;
import de.splatgames.aether.nodes.source.ProvenanceDetail;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes declarative replacement-list compilation under bounded token input.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MacroCompilerFuzzTest {

    /**
     * Complete compiler configuration shared by stateless fuzz runs.
     */
    @NotNull
    private static final TokenEngineConfig CONFIG = config();
    /**
     * Replacement-list spelling alphabet.
     */
    private static final String @NotNull [] SPELLINGS = {
        "a", "b", "x", "y", "1", "+", "-", "(", ")", ",", "#", "##",
        "__VA_ARGS__", "__VA_OPT__", "[", "]", "{", "}"
    };
    /**
     * Directory containing named compiler seeds.
     */
    @NotNull
    private static final Path SEED_DIRECTORY = Path.of(
            "src/test/resources/de/splatgames/aether/nodes/preprocess/token/internal/"
                    + "MacroCompilerFuzzTestInputs/compilesBounded");

    @FuzzTest
    @DisplayName("arbitrary bounded replacement lists compile or report one rejection")
    void compilesBounded(@NotNull final FuzzedDataProvider data) {
        final boolean function = data.consumeBoolean();
        final boolean variadic = data.consumeBoolean();
        final int parameterCount = data.consumeInt(0, 2);
        final String body = tokenText(data, 96);
        final List<String> parameters = List.of("x", "y").subList(0, parameterCount);

        verify(body, function, variadic, parameters);
    }

    @Test
    @DisplayName("named seeds replay paste stringize optional and nested optional forms")
    void namedSeedsReachIntendedShapes() throws IOException {
        final Outcome edgePaste = compile(readSeed("paste-edge"), true, false, List.of("x"));
        final Outcome stringize = compile(readSeed("stringize"), true, false, List.of("x"));
        final Outcome optional = compile(readSeed("vaopt"), true, true, List.of("x"));
        final Outcome nestedOptional = compile(readSeed("nested-vaopt"), true, true, List.of("x"));

        assertAll(
                () -> assertThat(edgePaste.compiled()).isNull(),
                () -> assertThat(edgePaste.diagnostics().all()).hasSize(1),
                () -> assertThat(stringize.compiled()).isNotNull(),
                () -> assertThat(stringize.diagnostics()).isEmpty(),
                () -> assertThat(optional.compiled()).isNotNull(),
                () -> assertThat(optional.diagnostics()).isEmpty(),
                () -> assertThat(nestedOptional.compiled()).isNull(),
                () -> assertThat(nestedOptional.diagnostics().all()).hasSize(1));
    }

    /**
     * Verifies the compiler's success-or-single-diagnostic contract.
     *
     * @param body replacement-list source text
     * @param function whether to create a function-like definition
     * @param variadic whether the function-like definition is variadic
     * @param parameters fixed parameter names
     */
    private static void verify(@NotNull final String body,
            final boolean function,
            final boolean variadic,
            @NotNull final List<String> parameters) {
        final Outcome outcome = compile(body, function, variadic, parameters);
        if (outcome.compiled() == null) {
            assertThat(outcome.diagnostics().all()).hasSize(1);
        } else {
            assertThat(outcome.diagnostics()).isEmpty();
        }
    }

    /**
     * Compiles one generated definition against a live standalone root.
     *
     * @param body replacement-list source text
     * @param function whether to create a function-like definition
     * @param variadic whether the function-like definition is variadic
     * @param parameters fixed parameter names
     * @return nullable compiled value and finished diagnostics
     */
    @NotNull
    private static Outcome compile(@NotNull final String body,
            final boolean function,
            final boolean variadic,
            @NotNull final List<String> parameters) {
        final SourceUnit root = SourceUnit.standalone(SourceText.of("macro-fuzz.c", body));
        final TokenBuffer tokens = MiniCpp.tokens(root);
        final TokenSlice slice = TokenSlice.of(tokens, 0, tokens.size() - 1);
        final MacroDefinition definition = function
                ? FunctionMacro.of("M", parameters, variadic, slice)
                : ObjectMacro.of("M", slice);
        final Diagnostics diagnostics = Diagnostics.create();
        final AtomicInteger sequences = new AtomicInteger();
        final CompiledMacro compiled = MacroCompiler.compile(
                definition, CONFIG, root.map(), diagnostics, root.span(), sequences::getAndIncrement);
        return new Outcome(compiled, diagnostics.finish());
    }

    /**
     * Generates one whitespace-separated replacement list.
     *
     * @param data fuzz-data source
     * @param maximum maximum token count
     * @return bounded replacement-list text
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
     * Creates a complete compiler configuration.
     *
     * @return immutable token-engine configuration
     */
    @NotNull
    private static TokenEngineConfig config() {
        return new TokenEngineConfig(
                MiniCpp.VOCABULARY,
                MiniCpp.LEXER,
                KindSet.of(MiniCpp.KINDS.kind(MiniCpp.Kind.IDENT)),
                new BracketPair(
                        MiniCpp.KINDS.kind(MiniCpp.Kind.L_PAREN),
                        MiniCpp.KINDS.kind(MiniCpp.Kind.R_PAREN)),
                MiniCpp.KINDS.kind(MiniCpp.Kind.HASH),
                MiniCpp.KINDS.kind(MiniCpp.Kind.HASH_HASH),
                MiniCpp.KINDS.kind(MiniCpp.Kind.COMMA),
                PasteRule.relex(MiniCpp.LEXER, MiniCpp.VOCABULARY),
                StringizeRule.cStyle(KindSet.of(
                        MiniCpp.KINDS.kind(MiniCpp.Kind.STRING),
                        MiniCpp.KINDS.kind(MiniCpp.Kind.CHAR))),
                "__VA_ARGS__",
                "__VA_OPT__",
                "defined",
                List.of(),
                LexOptions.defaults(),
                PreprocessLimits.defaults(),
                ProvenanceDetail.FULL,
                OverflowAction.ABORT);
    }

    /**
     * Couples a nullable compilation result with its diagnostics.
     *
     * @param compiled compiled macro, or {@code null}
     * @param diagnostics finished diagnostic batch
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Outcome(@Nullable CompiledMacro compiled, @NotNull DiagnosticList diagnostics) {
    }
}
