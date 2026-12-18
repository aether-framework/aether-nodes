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

package de.splatgames.aether.nodes.testkit.diagnostic;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.testkit.ExpectMode;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * Exercises the complete diagnostic expectation, snapshot, fix and invariant loop.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DiagnosticTestingScenarioTest {

    @Test
    @DisplayName("runs an annotated compile snapshot fix and clean recompile loop")
    void runsCompleteDiagnosticLoop(@TempDir @NotNull final Path temporary) {
        final DiagnosticExpectations expected = DiagnosticExpectations.parse("""
                x+y
                ^ error: expected a digit
                  ^ error: expected a digit
                """);
        final Compilation before = compile(expected.strippedText());

        expected.assertMatches(before.diagnostics(), before.sources(), before.unit().id());
        DiagnosticSnapshots.assertGolden(
                temporary.resolve("before.txt"), DiagnosticSnapshots.human(before.diagnostics(), before.sources()),
                ExpectMode.UPDATE, temporary);
        DiagnosticInvariants.assertWellFormed(before.diagnostics(), before.sources());
        DiagnosticInvariants.assertRenderable(before.diagnostics(), before.sources());

        final FixResult fixes = FixApplier.applyMachineApplicable(before.diagnostics(), before.sources());
        final Compilation after = compile(fixes.texts().get(before.unit().id()));

        assertThat(fixes.applied()).hasSize(2);
        assertThat(after.unit().text().asString()).isEqualTo("1+2\n");
        assertThat(after.diagnostics()).isEqualTo(DiagnosticList.empty());
        assertThatCode(() -> DiagnosticInvariants.assertWellFormed(after.diagnostics(), after.sources()))
                .doesNotThrowAnyException();
    }

    /**
     * Runs a tiny checker that accepts only decimal digits around a plus sign.
     *
     * @param text source text
     * @return source map, root unit and diagnostics
     */
    @NotNull
    private static Compilation compile(@NotNull final String text) {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", text));
        final List<Diagnostic> diagnostics = new ArrayList<>();
        checkDigit(text, 0, unit, diagnostics);
        checkDigit(text, 2, unit, diagnostics);
        return new Compilation(sources, unit, DiagnosticList.of(diagnostics));
    }

    /**
     * Adds one machine-applicable replacement when an expected digit is absent.
     *
     * @param text source text
     * @param offset expected digit offset
     * @param unit source unit
     * @param diagnostics mutable checker output
     */
    private static void checkDigit(@NotNull final String text, final int offset, @NotNull final SourceUnit unit,
                                   @NotNull final List<Diagnostic> diagnostics) {
        if (offset < text.length() && !Character.isDigit(text.charAt(offset))) {
            final Suggestion fix = Suggestion.of(Message.text("replace with a digit"),
                    Applicability.MACHINE_APPLICABLE,
                    List.of(new TextEdit(unit.span(offset, offset + 1), offset == 0 ? "1" : "2")));
            diagnostics.add(Diagnostic.builder(Severity.ERROR, Message.text("expected a digit"))
                    .primary(unit.span(offset, offset + 1), null).suggest(fix).build());
        }
    }

    /**
     * Carries one tiny checker result.
     *
     * @param sources source-map lineage
     * @param unit root source unit
     * @param diagnostics checker diagnostics
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Compilation(@NotNull SourceMap sources, @NotNull SourceUnit unit,
                               @NotNull DiagnosticList diagnostics) {
    }
}
