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

import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.preprocess.MacroResult;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies token directive recognition at input-unit logical-line boundaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenDirectiveRecognitionTest {

    @Test
    @DisplayName("directive-free engines preserve introducers as ordinary tokens")
    void preservesDirectiveFreeBehaviorWithoutSyntax() {
        final MiniCpp.Run run = MiniCpp.run("#define X 1", MacroTable.empty());

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("# define X 1"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("only introducers at non-spliced logical starts execute")
    void recognizesLogicalLineStarts() {
        final MiniCpp.Run ordinary = MiniCpp.run(
                MiniCpp.directiveBuilder(), "a \\\n#define Y 3\nY", Map.of());
        final MiniCpp.Run comment = MiniCpp.run(
                MiniCpp.directiveBuilder(), "a /*\n*/ # define Y 3\nY", Map.of());
        final MiniCpp.Run prefixed = MiniCpp.run(
                MiniCpp.directiveBuilder(), "/* c */ # define W 5\nW", Map.of());
        final MiniCpp.Run spliced = MiniCpp.run(
                MiniCpp.directiveBuilder(), "#\\\ndefine U 7\nU", Map.of());
        final MiniCpp.Run bodyComment = MiniCpp.run(
                MiniCpp.directiveBuilder(),
                "#define X 1 /* a\nb */ + 2\nX", Map.of());

        assertAll(
                () -> assertThat(MiniCpp.spellings(ordinary.output())).isEqualTo("a # define Y 3 Y"),
                () -> assertThat(MiniCpp.spellings(comment.output())).isEqualTo("a # define Y 3 Y"),
                () -> assertThat(MiniCpp.spellings(prefixed.output())).isEqualTo("5"),
                () -> assertThat(MiniCpp.spellings(spliced.output())).isEqualTo("7"),
                () -> assertThat(MiniCpp.spellings(bodyComment.output())).isEqualTo("1 + 2"));
    }

    @Test
    @DisplayName("null directives are consumed without diagnostics or report occurrences")
    void consumesNullDirectives() {
        final MiniCpp.Run run = MiniCpp.run(
                MiniCpp.directiveBuilder(), "#\n# /* c */\nvalue", Map.of());

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("value"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty(),
                () -> assertThat(run.output().report().directives()).isEmpty());
    }

    @Test
    @DisplayName("macro-produced introducers never become source directives")
    void ignoresDirectiveShapesProducedByMacros() {
        final MiniCpp.Run run = MiniCpp.run(
                MiniCpp.directiveBuilder(), "#define M # define X 1\nM\nX", Map.of());

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("# define X 1 X"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("directives stop parenthesized and introduced procedural invocation lookahead")
    void treatsDirectivesAsProceduralInvocationBarriers() {
        final BarrierMacro parenthesized = new BarrierMacro("P", null);
        final BarrierMacro introduced = new BarrierMacro("Q", MiniCpp.KINDS.kind(MiniCpp.Kind.BANG));
        final MiniCpp.Run run = MiniCpp.run(
                MiniCpp.directiveBuilder().macro(parenthesized).macro(introduced),
                "P\n#define X 1\n(1) Q\n#define Y 2\n!(2)", Map.of());

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("P ( 1 ) Q ! ( 2 )"),
                () -> assertThat(parenthesized.calls()).isZero(),
                () -> assertThat(introduced.calls()).isZero(),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("a directive between a macro name and opener prevents invocation lookahead")
    void treatsDirectiveAsInvocationBarrier() {
        final MiniCpp.Run run = MiniCpp.run(
                MiniCpp.directiveBuilder(),
                "#define f(x) [x]\nf\n#undef f\n(1)\nf(2)", Map.of());

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("f ( 1 ) f ( 2 )"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty());
    }

    /**
     * Records whether a procedural invocation crossed a directive barrier.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class BarrierMacro implements ProceduralMacro {

        /**
         * Exact fixture macro name.
         */
        @NotNull private final String macroName;
        /**
         * Optional required token before the argument group.
         */
        @Nullable private final SyntaxKind marker;
        /**
         * Number of callback entries.
         */
        private int callbackCalls;

        /**
         * Creates one barrier-sensitive procedural fixture.
         *
         * @param macroName exact macro name
         * @param marker optional required introducer
         */
        private BarrierMacro(@NotNull final String macroName, @Nullable final SyntaxKind marker) {
            this.macroName = macroName;
            this.marker = marker;
        }

        /**
         * Returns the fixture name.
         *
         * @return exact macro name
         */
        @NotNull
        @Override
        public String name() {
            return this.macroName;
        }

        /**
         * Selects parenthesized collection.
         *
         * @return {@link InvocationShape#PARENTHESIZED}
         */
        @NotNull
        @Override
        public InvocationShape shape() {
            return InvocationShape.PARENTHESIZED;
        }

        /**
         * Returns the optional fixture introducer.
         *
         * @return required token, or {@code null}
         */
        @Nullable
        @Override
        public SyntaxKind introducer() {
            return this.marker;
        }

        /**
         * Records an unexpected callback entry.
         *
         * @param invocation active callback invocation
         * @param output active callback output
         * @return successful empty expansion
         */
        @NotNull
        @Override
        public MacroResult expand(@NotNull final MacroInvocation invocation,
                @NotNull final TokenEmitter output) {
            this.callbackCalls++;
            return MacroResult.expanded();
        }

        /**
         * Returns the number of callback entries.
         *
         * @return non-negative entry count
         */
        private int calls() {
            return this.callbackCalls;
        }
    }
}
