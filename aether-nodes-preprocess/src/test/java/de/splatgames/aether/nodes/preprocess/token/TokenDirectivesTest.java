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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.hygiene.HygieneMode;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the reusable token directive handler kit.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenDirectivesTest {

    @Test
    @DisplayName("define installs object and function macros from raw directive tokens")
    void definesObjectAndFunctionMacros() {
        final MiniCpp.Run run = run(
                "#define X 7\n"
                        + "#define F(a,b) a+b\n"
                        + "#define Z() z\n"
                        + "X F(1,2) Z()");

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("7 1 + 2 z"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("define distinguishes joint function syntax and supports variadic optional groups")
    void definesVariadicMacros() {
        final MiniCpp.Run run = run(
                "#define F(a, ...) f(a __VA_OPT__(,) __VA_ARGS__)\n"
                        + "#define O (x)\n"
                        + "F(1) F(1,2) O");

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output()))
                        .isEqualTo("f ( 1 ) f ( 1 , 2 ) ( x )"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("splice trivia keeps a define object-like when it separates the name and opener")
    void keepsSpliceSeparatedDefinitionsObjectLike() {
        final MiniCpp.Run run = run("#define F\\\n(x) [x]\nF(1)");

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("( x ) [ x ] ( 1 )"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("malformed define forms report standard expected-input diagnostics")
    void rejectsMalformedDefinitions() {
        final List<String> forms = List.of(
                "#define", "#define 3", "#define F(a", "#define F(a b)", "#define F(x...)");

        for (final String form : forms) {
            final MiniCpp.Run run = run(form + "\nF");
            assertAll(
                    () -> assertThat(MiniCpp.codes(run.diagnostics()))
                            .as(form).containsExactly("AN0430"),
                    () -> assertThat(MiniCpp.spellings(run.output())).as(form).isEqualTo("F"));
        }
    }

    @Test
    @DisplayName("define rejects duplicate parameters and invalid replacement operators")
    void rejectsInvalidDefinitions() {
        final Map<String, String> cases = Map.of(
                "#define F(a,a) a\nF", "AN0446",
                "#define S(x) #y\nS(1)", "AN0444",
                "#define P(x) ## x\nP(1)", "AN0445",
                "#define V __VA_ARGS__\nV", "AN0451",
                "#define defined 1\ndefined", "AN0430");

        for (final Map.Entry<String, String> entry : cases.entrySet()) {
            final MiniCpp.Run run = run(entry.getKey());
            assertThat(MiniCpp.codes(run.diagnostics()))
                    .as(entry.getKey()).containsExactly(entry.getValue());
        }
    }

    @Test
    @DisplayName("equivalent redefinition is silent and a different body reports the new definition")
    void handlesRedefinitions() {
        final MiniCpp.Run equivalent = run("#define X 1\n#define X 1\nX");
        final MiniCpp.Run different = run("#define X 1\n#define X 2\nX");

        assertAll(
                () -> assertThat(MiniCpp.spellings(equivalent.output())).isEqualTo("1"),
                () -> assertThat(MiniCpp.codes(equivalent.diagnostics())).isEmpty(),
                () -> assertThat(MiniCpp.codes(different.diagnostics())).containsExactly("AN0440"),
                () -> assertThat(MiniCpp.spellings(different.output())).isEqualTo("2"));
    }

    @Test
    @DisplayName("undef removes names even when extra arguments produce a warning")
    void undefinesMacros() {
        final MiniCpp.Run ordinary = run("#define X 1\n#undef X\nX");
        final MiniCpp.Run extra = run("#define X 1\n#undef X Y\nX");
        final MiniCpp.Run missing = run("#undef\nX");

        assertAll(
                () -> assertThat(MiniCpp.spellings(ordinary.output())).isEqualTo("X"),
                () -> assertThat(MiniCpp.codes(ordinary.diagnostics())).isEmpty(),
                () -> assertThat(MiniCpp.spellings(extra.output())).isEqualTo("X"),
                () -> assertThat(MiniCpp.codes(extra.diagnostics())).containsExactly("AN0431"),
                () -> assertThat(MiniCpp.codes(missing.diagnostics())).containsExactly("AN0430"));
    }

    @Test
    @DisplayName("include expands resource forms and still performs an include after extra tokens")
    void expandsIncludeForms() {
        final MiniCpp.Run quoted = MiniCpp.run(
                MiniCpp.directiveBuilder(),
                "#define H \"a.h\"\n#include H", Map.of("/a.h", "A"));
        final MiniCpp.Run angled = MiniCpp.run(
                MiniCpp.directiveBuilder(),
                "#define H <mem:/a.h>\n#include H", Map.of("/a.h", "A"));
        final MiniCpp.Run extra = MiniCpp.run(
                MiniCpp.directiveBuilder(),
                "#include \"a.h\" tail", Map.of("/a.h", "A"));
        final String expandedExtraSource = "#define H \"a.h\" tail\n#include H";
        final MiniCpp.Run expandedExtra = MiniCpp.run(
                MiniCpp.directiveBuilder(), expandedExtraSource, Map.of("/a.h", "A"));
        final int expandedArgument = expandedExtraSource.lastIndexOf('H');

        assertAll(
                () -> assertThat(MiniCpp.spellings(quoted.output())).isEqualTo("A"),
                () -> assertThat(MiniCpp.spellings(angled.output())).isEqualTo("A"),
                () -> assertThat(MiniCpp.spellings(extra.output())).isEqualTo("A"),
                () -> assertThat(MiniCpp.codes(extra.diagnostics())).containsExactly("AN0431"),
                () -> assertThat(MiniCpp.spellings(expandedExtra.output())).isEqualTo("A"),
                () -> assertThat(MiniCpp.codes(expandedExtra.diagnostics()))
                        .containsExactly("AN0431"),
                () -> assertThat(expandedExtra.diagnostics().snapshot().all().getFirst().anchorSpan())
                        .isEqualTo(expandedExtra.root().span(
                                expandedArgument, expandedArgument + 1)));
    }

    @Test
    @DisplayName("include rejects empty and incomplete resource forms")
    void rejectsMalformedIncludes() {
        final List<String> forms = List.of(
                "#include", "#include \"\"", "#include <>", "#include <a.h");

        for (final String form : forms) {
            final MiniCpp.Run run = run(form);
            assertThat(MiniCpp.codes(run.diagnostics())).as(form).containsExactly("AN0430");
        }
    }

    @Test
    @DisplayName("error and warning handlers use bounded directive messages")
    void reportsDirectiveMessages() {
        final MiniCpp.Run error = run("#error boom");
        final MiniCpp.Run empty = run("#error");
        final MiniCpp.Run warning = run("#warning caution");
        final String longText = "a".repeat(4_095) + "😀" + "tail";
        final MiniCpp.Run truncated = run("#error " + longText);

        assertAll(
                () -> assertThat(MiniCpp.codes(error.diagnostics())).containsExactly("AN0434"),
                () -> assertThat(message(error.diagnostics())).isEqualTo("boom"),
                () -> assertThat(message(empty.diagnostics())).isEqualTo("error"),
                () -> assertThat(MiniCpp.codes(warning.diagnostics())).containsExactly("AN0435"),
                () -> assertThat(message(warning.diagnostics())).isEqualTo("caution"),
                () -> assertThat(message(truncated.diagnostics())).hasSize(4_098).endsWith("..."),
                () -> assertThat(message(truncated.diagnostics())).doesNotContain("�"));
    }

    @Test
    @DisplayName("warning promotion returns a failed directive outcome and an effective error proof")
    void promotesDirectiveWarnings() {
        final TokenPreprocessor engine = MiniCpp.directiveBuilder().build();
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("warning.c", "#warning caution"));
        final Diagnostics diagnostics = Diagnostics.create(
                DiagnosticPolicy.builder().warningsAsErrors(true).build());
        final ExpandedTokens output = engine.run(PreprocessRequest.of(root, diagnostics));

        assertAll(
                () -> assertThat(MiniCpp.codes(diagnostics)).containsExactly("AN0435"),
                () -> assertThat(diagnostics.snapshot().all().getFirst().severity())
                        .isEqualTo(Severity.ERROR),
                () -> assertThat(output.errorProof()).isNotNull());
    }

    @Test
    @DisplayName("pragma once marks a unit while unknown pragmas pass through verbatim")
    void handlesPragmas() {
        final MiniCpp.Run pass = run("#pragma pack(1)\n#pragma");
        final MiniCpp.Run onceExtra = MiniCpp.run(
                MiniCpp.directiveBuilder(),
                "#include \"a.h\"\n#include \"a.h\"",
                Map.of("/a.h", "#pragma once extra\nA"));

        assertAll(
                () -> assertThat(MiniCpp.spellings(pass.output()))
                        .isEqualTo("# pragma pack ( 1 ) # pragma"),
                () -> assertThat(MiniCpp.codes(pass.diagnostics())).isEmpty(),
                () -> assertThat(MiniCpp.spellings(onceExtra.output())).isEqualTo("A"),
                () -> assertThat(MiniCpp.codes(onceExtra.diagnostics())).containsExactly("AN0431"));
    }

    @Test
    @DisplayName("handler factories reject null and invalid token classifications")
    void validatesFactories() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> TokenDirectives.define(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> TokenDirectives.pragma(null)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> TokenDirectives.pragma("")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> TokenDirectives.include(
                        MiniCpp.KINDS.kind(MiniCpp.Kind.WHITESPACE),
                        MiniCpp.KINDS.kind(MiniCpp.Kind.LESS),
                        MiniCpp.KINDS.kind(MiniCpp.Kind.GREATER))),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> TokenDirectives.line(
                        MiniCpp.KINDS.kind(MiniCpp.Kind.NUMBER),
                        MiniCpp.KINDS.kind(MiniCpp.Kind.NUMBER))),
                () -> assertThat(TokenDirectives.define(HygieneMode.NONE))
                        .isSameAs(TokenDirectives.define(HygieneMode.NONE)));
    }

    /**
     * Runs one fixture document with the complete directive kit.
     *
     * @param source complete source text
     * @return completed fixture run
     */
    @NotNull
    private static MiniCpp.Run run(@NotNull final String source) {
        return MiniCpp.run(MiniCpp.directiveBuilder(), source, Map.of());
    }

    /**
     * Returns one directive diagnostic's user payload.
     *
     * @param diagnostics source collector
     * @return exact plain message after the code's fixed prefix, when any
     */
    @NotNull
    private static String message(@NotNull final Diagnostics diagnostics) {
        final Diagnostic diagnostic = diagnostics.snapshot().all().getFirst();
        return diagnostic.message().toPlainString();
    }
}
