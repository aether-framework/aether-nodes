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

import de.splatgames.aether.nodes.preprocess.PreprocessLimits;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveOutcome;
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies pending and committed token-mode source line remaps.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenLineRemapTest {

    @Test
    @DisplayName("line directives remap following builtin invocations and optional source names")
    void remapsFollowingLines() {
        final MiniCpp.Run run = MiniCpp.run(
                MiniCpp.directiveBuilder(),
                "a __LINE__\n#line 100\nb __LINE__\n#line 200 \"v.c\"\nc __LINE__",
                Map.of());

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output()))
                        .isEqualTo("a 1 b 100 c 200"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty(),
                () -> assertThat(run.root().map().lineRemaps(run.root().id()))
                        .hasSize(2)
                        .extracting(remap -> remap.presentedLine())
                        .containsExactly(100, 200));
    }

    @Test
    @DisplayName("a spliced line directive anchors after its final physical line")
    void remapsAfterSplicedPhysicalLine() {
        final MiniCpp.Run run = MiniCpp.run(
                MiniCpp.directiveBuilder(), "#line \\\n300\n__LINE__", Map.of());

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("300"),
                () -> assertThat(run.root().map().lineRemaps(run.root().id()).getFirst().offset())
                        .isEqualTo(11));
    }

    @Test
    @DisplayName("line numbers expand once and use decimal interpretation")
    void expandsLineNumbers() {
        final MiniCpp.Run run = MiniCpp.run(
                MiniCpp.directiveBuilder(),
                "#define N 400\n#line N\n__LINE__\n#line 010\n__LINE__", Map.of());

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("400 10"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("line directives do not expand a later presented-name macro after a raw number")
    void rejectsUnexpandedPresentedNameMacro() {
        final MiniCpp.Run run = MiniCpp.run(
                MiniCpp.directiveBuilder(), "#define F \"x.c\"\n#line 10 F\n__LINE__", Map.of());

        assertAll(
                () -> assertThat(MiniCpp.codes(run.diagnostics())).containsExactly("AN0430"),
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("3"));
    }

    @Test
    @DisplayName("line directives require a non-empty presented name")
    void rejectsEmptyPresentedName() {
        final MiniCpp.Run run = MiniCpp.run(
                MiniCpp.directiveBuilder(), "#line 5 \"\"\n__LINE__", Map.of());

        assertAll(
                () -> assertThat(MiniCpp.codes(run.diagnostics())).containsExactly("AN0430"),
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("2"));
    }

    @Test
    @DisplayName("invalid line numbers and trailing tokens report dedicated diagnostics")
    void reportsMalformedLineDirectives() {
        final MiniCpp.Run zero = MiniCpp.run(
                MiniCpp.directiveBuilder(), "#line 0", Map.of());
        final MiniCpp.Run invalid = MiniCpp.run(
                MiniCpp.directiveBuilder(), "#line 2147483648", Map.of());
        final MiniCpp.Run wrong = MiniCpp.run(
                MiniCpp.directiveBuilder(), "#line x", Map.of());
        final MiniCpp.Run extra = MiniCpp.run(
                MiniCpp.directiveBuilder(), "#line 5 \"a\" 3\n__LINE__", Map.of());

        assertAll(
                () -> assertThat(MiniCpp.codes(zero.diagnostics())).containsExactly("AN0433"),
                () -> assertThat(MiniCpp.codes(invalid.diagnostics())).containsExactly("AN0433"),
                () -> assertThat(MiniCpp.codes(wrong.diagnostics())).containsExactly("AN0430"),
                () -> assertThat(MiniCpp.codes(extra.diagnostics())).containsExactly("AN0431"),
                () -> assertThat(MiniCpp.spellings(extra.output())).isEqualTo("5"));
    }

    @Test
    @DisplayName("pending remaps are visible to later callbacks in the same open unit")
    void exposesPendingRemapsToHandlers() {
        final ArrayList<Integer> lines = new ArrayList<>();
        final TokenPreprocessor.Builder builder = MiniCpp.directiveBuilder()
                .directive("capture", (context, line) -> {
                    lines.add(context.presumedLine(line));
                    return DirectiveOutcome.done();
                });
        final MiniCpp.Run run = MiniCpp.run(builder, "#line 100\n#capture", Map.of());

        assertAll(
                () -> assertThat(lines).containsExactly(100),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("the latest applicable pending remap controls each following builtin")
    void selectsTheLastApplicablePendingRemap() {
        final MiniCpp.Run run = MiniCpp.run(
                MiniCpp.directiveBuilder(),
                "#line 10\n__LINE__\n#line 20\n__LINE__\n#line 30\n__LINE__\n"
                        + "#line 40\n__LINE__\n#line 50\n__LINE__",
                Map.of());

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("10 20 30 40 50"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("line remaps remain scoped to included units")
    void remapsIncludedUnitsIndependently() {
        final MiniCpp.Run run = MiniCpp.run(
                MiniCpp.directiveBuilder(),
                "root __LINE__\n#include \"a.h\"\nroot2 __LINE__",
                Map.of("/a.h", "#line 50\ninside __LINE__"));

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output()))
                        .isEqualTo("root 1 inside 50 root2 3"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("presented names apply during callbacks and after remaps are committed")
    void exposesPresentedNamesDuringAndAfterRun() {
        final ArrayList<String> names = new ArrayList<>();
        final String source = "#line 200 \"v.c\"\n__FILE__";
        final TokenPreprocessor.Builder builder = MiniCpp.directiveBuilder()
                .macro(ProceduralMacro.objectLike("__FILE__", (invocation, output) -> {
                    names.add(invocation.presumedName());
                    return de.splatgames.aether.nodes.preprocess.MacroResult.expanded();
                }));
        final MiniCpp.Run run = MiniCpp.run(builder, source, Map.of());

        assertAll(
                () -> assertThat(names).containsExactly("v.c"),
                () -> assertThat(run.root().map().presumedPosition(
                                run.root().id(), source.indexOf("__FILE__"), ColumnUnit.UTF16).name())
                        .isEqualTo("v.c"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("the last remap call at one directive offset wins")
    void replacesSameOffsetRemaps() {
        final TokenPreprocessor.Builder builder = MiniCpp.directiveBuilder()
                .directive("twice", (context, line) -> {
                    context.remapLines(line, 10, null);
                    context.remapLines(line, 20, "second.c");
                    return DirectiveOutcome.done();
                });
        final MiniCpp.Run run = MiniCpp.run(builder, "#twice\n__LINE__", Map.of());

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("20"),
                () -> assertThat(run.root().map().lineRemaps(run.root().id()))
                        .hasSize(1)
                        .first()
                        .satisfies(remap -> {
                            assertThat(remap.presentedLine()).isEqualTo(20);
                            assertThat(remap.presentedName()).isEqualTo("second.c");
                        }));
    }

    @Test
    @DisplayName("stop cleanup commits remaps accumulated before a step limit")
    void commitsRemapsAfterAbort() {
        final TokenPreprocessor.Builder builder = MiniCpp.directiveBuilder()
                .limits(PreprocessLimits.defaults().withMaxSteps(1));
        final MiniCpp.Run run = MiniCpp.run(
                builder, "#line 100\n#warning stop\nafter", Map.of());

        assertAll(
                () -> assertThat(MiniCpp.codes(run.diagnostics())).containsExactly("AN0480"),
                () -> assertThat(run.root().map().lineRemaps(run.root().id()))
                        .hasSize(1)
                        .first()
                        .satisfies(remap -> assertThat(remap.presentedLine()).isEqualTo(100)));
    }
}
