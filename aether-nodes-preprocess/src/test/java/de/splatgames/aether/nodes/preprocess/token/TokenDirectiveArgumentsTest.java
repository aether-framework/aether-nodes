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

import de.splatgames.aether.nodes.preprocess.MacroResult;
import de.splatgames.aether.nodes.source.SegmentRole;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies directive processing and barriers during macro argument collection.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenDirectiveArgumentsTest {

    @Test
    @DisplayName("processed definitions inside arguments affect the remaining argument")
    void processesDefinitionsInsideArguments() {
        final MiniCpp.Run run = run(
                "#define f(x) x x\n"
                        + "f(1\n#undef f\n#define f 2\nf)",
                ArgumentDirectivePolicy.PROCESS);

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("1 2 1 2"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("procedural parenthesized macros receive arguments after in-place directives")
    void processesDirectivesForProceduralArguments() {
        final ArrayList<Integer> counts = new ArrayList<>();
        final ArrayList<String> arguments = new ArrayList<>();
        final ProceduralMacro macro = new RecordingMacro(counts, arguments);
        final MiniCpp.Run run = MiniCpp.run(
                MiniCpp.directiveBuilder().macro(macro),
                "P(1\n#define X 2\nX)", Map.of());

        assertAll(
                () -> assertThat(counts).containsExactly(1),
                () -> assertThat(arguments).containsExactly("1 X"),
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("1 2"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("processed conditionals select argument tokens in place")
    void processesConditionalsInsideArguments() {
        final MiniCpp.Run run = run(
                "#define F(x) [x]\n"
                        + "F(1\n#if 0\n2\n#else\n3\n#endif\n4)",
                ArgumentDirectivePolicy.PROCESS);

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("[ 1 3 4 ]"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("pass-through directive rows remain at their argument position and stay protected")
    void keepsDirectiveOutputInsideArguments() {
        final MiniCpp.Run run = run(
                "#define F(x) [x]\nF(a\n#pragma pack(1)\nb)",
                ArgumentDirectivePolicy.PROCESS);

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output()))
                        .isEqualTo("[ a # pragma pack ( 1 ) b ]"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("reject policy reports a directive once per affected invocation")
    void rejectsDirectivesInsideArguments() {
        final MiniCpp.Run run = run(
                "#define f(x) x x\n"
                        + "f(1\n#undef f\n#define f 2\nf)",
                ArgumentDirectivePolicy.REJECT);

        assertAll(
                () -> assertThat(MiniCpp.codes(run.diagnostics())).containsExactly("AN0432"),
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("f(1 f)"),
                () -> assertThat(run.output().kind(0).isError()).isTrue());
    }

    @Test
    @DisplayName("reject policy does not apply conditional structure inside arguments")
    void rejectsConditionalsWithoutApplyingThem() {
        final MiniCpp.Run run = run(
                "#define F(x) [x]\nF(a\n#if 0\nb)\n#endif",
                ArgumentDirectivePolicy.REJECT);

        assertThat(MiniCpp.codes(run.diagnostics())).contains("AN0432", "AN0421");
    }

    @Test
    @DisplayName("argument collection never crosses an entered input-unit boundary")
    void stopsAtIncludedUnitBoundary() {
        final TokenPreprocessor.Builder builder = MiniCpp.directiveBuilder();
        final MiniCpp.Run run = MiniCpp.run(
                builder,
                "#define F(x) [x]\nF(a\n#include \"part.h\"\nb)",
                Map.of("/part.h", "inside"));

        assertAll(
                () -> assertThat(MiniCpp.codes(run.diagnostics())).containsExactly("AN0441"),
                () -> assertThat(MiniCpp.spellings(run.output()))
                        .isEqualTo("F ( a inside b )"));
    }

    @Test
    @DisplayName("error directives inside arguments diagnose and leave surrounding tokens in place")
    void processesErrorDirectivesInsideArguments() {
        final MiniCpp.Run run = run(
                "#define G(x) [x]\nG(c\n#error boom\nd)",
                ArgumentDirectivePolicy.PROCESS);

        assertAll(
                () -> assertThat(MiniCpp.codes(run.diagnostics())).containsExactly("AN0434"),
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("[ c d ]"));
    }

    /**
     * Records raw arguments of one parenthesized procedural macro and copies them for rescanning.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RecordingMacro implements ProceduralMacro {

        /**
         * Destination for observed argument counts.
         */
        @NotNull private final List<Integer> counts;
        /**
         * Destination for observed raw argument spellings.
         */
        @NotNull private final List<String> arguments;

        /**
         * Creates one recording callback.
         *
         * @param counts argument-count destination
         * @param arguments raw-spelling destination
         */
        private RecordingMacro(@NotNull final List<Integer> counts,
                @NotNull final List<String> arguments) {
            this.counts = counts;
            this.arguments = arguments;
        }

        /**
         * Returns the fixture macro name.
         *
         * @return {@code P}
         */
        @NotNull
        @Override
        public String name() {
            return "P";
        }

        /**
         * Selects ordinary parenthesized collection.
         *
         * @return {@link InvocationShape#PARENTHESIZED}
         */
        @NotNull
        @Override
        public InvocationShape shape() {
            return InvocationShape.PARENTHESIZED;
        }

        /**
         * Records and copies every raw argument.
         *
         * @param invocation active invocation
         * @param out active token emitter
         * @return successful expansion
         */
        @NotNull
        @Override
        public MacroResult expand(@NotNull final MacroInvocation invocation,
                @NotNull final TokenEmitter out) {
            this.counts.add(invocation.argumentCount());
            for (int index = 0; index < invocation.argumentCount(); index++) {
                final TokenSlice argument = invocation.argument(index);
                this.arguments.add(argument.text());
                out.copy(argument, SegmentRole.ARGUMENT);
            }
            return MacroResult.expanded();
        }
    }

    /**
     * Runs one argument-policy fixture document.
     *
     * @param source complete source text
     * @param policy directive-in-arguments policy
     * @return completed fixture run
     */
    @NotNull
    private static MiniCpp.Run run(@NotNull final String source,
            @NotNull final ArgumentDirectivePolicy policy) {
        return MiniCpp.run(
                MiniCpp.directiveBuilder().directivesInArguments(policy), source, Map.of());
    }
}
