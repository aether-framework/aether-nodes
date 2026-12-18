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

package de.splatgames.aether.nodes.preprocess.internal;

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.control.BudgetDimension;
import de.splatgames.aether.nodes.control.BudgetExceededException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies preprocessing diagnostic conversion, normalization, and chain notes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PreprocessReportingTest {

    @Test
    @DisplayName("lookup conversion normalizes multiline and blank text and retains candidate order")
    void normalizesLookupText() {
        final Diagnostics notFoundDiagnostics = Diagnostics.create();
        PreprocessReporting.lookupFailed(
                notFoundDiagnostics,
                new ResourceLookup.NotFound(List.of("mem:/x", "mem:/lib/x")),
                "a\r\nb",
                Span.of(0, 0, 1));
        final Diagnostic notFound = notFoundDiagnostics.finish().get(0);

        final Diagnostics deniedDiagnostics = Diagnostics.create();
        PreprocessReporting.lookupFailed(
                deniedDiagnostics,
                new ResourceLookup.Denied(" \n "),
                "\n",
                Span.of(0, 1, 2));
        final Diagnostic denied = deniedDiagnostics.finish().get(0);

        final Diagnostics emptyDiagnostics = Diagnostics.create();
        PreprocessReporting.lookupFailed(
                emptyDiagnostics,
                new ResourceLookup.NotFound(List.of()),
                "missing",
                Span.of(0, 2, 3));
        final Diagnostic empty = emptyDiagnostics.finish().get(0);

        assertAll(
                () -> assertThat(notFound.message().toPlainString()).isEqualTo("cannot find include a b"),
                () -> assertThat(noteMessages(notFound)).containsExactly("tried: mem:/x, mem:/lib/x"),
                () -> assertThat(denied.message().toPlainString())
                        .isEqualTo("include of <unknown> is denied: no reason given"),
                () -> assertThat(empty.notes()).isEmpty());
    }

    @Test
    @DisplayName("a successful lookup is rejected without emitting a diagnostic")
    void rejectsSuccessfulLookup() {
        final Diagnostics diagnostics = Diagnostics.create();

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> PreprocessReporting.lookupFailed(
                                diagnostics,
                                new ResourceLookup.Found(ResourceId.parse("mem:/x")),
                                "x",
                                null))
                        .withMessage("lookupFailed requires a failed lookup, got Found: mem:/x"),
                () -> assertThat(diagnostics.errorCount()).isZero());
    }

    @Test
    @DisplayName("cycle reporting emits every link in outermost-first order")
    void reportsFullCycleChain() {
        final Diagnostics diagnostics = Diagnostics.create();
        final List<PreprocessReporting.IncludeLink> chain = List.of(
                link(0, "mem:/b.conf"),
                link(1, "mem:/c.conf"));
        PreprocessReporting.cycle(
                diagnostics,
                Span.of(0, 9, 10),
                ResourceId.parse("mem:/b.conf"),
                chain);
        final Diagnostic diagnostic = diagnostics.finish().get(0);

        assertAll(
                () -> assertThat(diagnostic.message().toPlainString())
                        .isEqualTo("include cycle: mem:/b.conf is already being included"),
                () -> assertThat(noteMessages(diagnostic)).containsExactly(
                        "mem:/b.conf is included from here",
                        "mem:/c.conf is included from here"));
    }

    @Test
    @DisplayName("depth reporting keeps six links and elides only the middle of longer chains")
    void elidesLongDepthChains() {
        final Diagnostics sixDiagnostics = Diagnostics.create();
        PreprocessReporting.depthExceeded(sixDiagnostics, Span.of(0, 20, 21), 6, links(6));
        final Diagnostic six = sixDiagnostics.finish().get(0);

        final Diagnostics sevenDiagnostics = Diagnostics.create();
        PreprocessReporting.depthExceeded(sevenDiagnostics, Span.of(0, 20, 21), 7, links(7));
        final Diagnostic seven = sevenDiagnostics.finish().get(0);

        assertAll(
                () -> assertThat(noteMessages(six)).containsExactly(
                        "mem:/r0 is included from here",
                        "mem:/r1 is included from here",
                        "mem:/r2 is included from here",
                        "mem:/r3 is included from here",
                        "mem:/r4 is included from here",
                        "mem:/r5 is included from here"),
                () -> assertThat(noteMessages(seven)).containsExactly(
                        "mem:/r0 is included from here",
                        "mem:/r1 is included from here",
                        "mem:/r2 is included from here",
                        "1 intermediate includes are not shown",
                        "mem:/r4 is included from here",
                        "mem:/r5 is included from here",
                        "mem:/r6 is included from here"));
    }

    @Test
    @DisplayName("budget exhaustion uses the control diagnostic dedicated to its dimension")
    void convertsBudgetExhaustion() {
        final Diagnostics diagnostics = Diagnostics.create();
        final BudgetExceededException failure = Budget.defaults().exhaust(BudgetDimension.STEPS);

        PreprocessReporting.budgetExhausted(diagnostics, failure, Span.of(0, 2, 3));

        assertThat(diagnostics.finish().codeIds()).containsExactly("AN0600");
    }

    /**
     * Creates one deterministic chain link.
     *
     * @param index the span offset and resource suffix
     * @param resource the canonical resource text
     * @return a new chain link
     */
    @NotNull
    private static PreprocessReporting.IncludeLink link(final int index, @NotNull final String resource) {
        return new PreprocessReporting.IncludeLink(Span.of(0, index, index + 1), ResourceId.parse(resource));
    }

    /**
     * Creates an ordered synthetic include chain.
     *
     * @param size the number of links
     * @return links named {@code mem:/r0} through the requested size
     */
    @NotNull
    private static List<PreprocessReporting.IncludeLink> links(final int size) {
        final List<PreprocessReporting.IncludeLink> links = new ArrayList<>();
        for (int index = 0; index < size; index++) {
            links.add(link(index, "mem:/r" + index));
        }
        return List.copyOf(links);
    }

    /**
     * Extracts note text without reproducing diagnostic construction logic.
     *
     * @param diagnostic the finished diagnostic
     * @return note messages in emission order
     */
    @NotNull
    private static List<String> noteMessages(@NotNull final Diagnostic diagnostic) {
        return diagnostic.notes().stream().map(Note::message).map(message -> message.toPlainString()).toList();
    }
}
