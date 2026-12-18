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

package de.splatgames.aether.nodes.diagnostic.report;

import de.splatgames.aether.nodes.diagnostic.report.ReportingEnumsTest.FixtureCode;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies fatal emission, stackless control flow and fork replay.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FatalDiagnosticExceptionTest {

    @Test
    @DisplayName("fatal emits first and returns a stackless exception with identity accessors")
    void createsStacklessException() {
        final Diagnostics diagnostics = Diagnostics.create();
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("stop now")).build();
        final FatalDiagnosticException exception = diagnostics.fatal(diagnostic);

        assertAll(
                () -> assertThat(exception.diagnostic()).isSameAs(diagnostic),
                () -> assertThat(exception.proof()).isSameAs(diagnostics.findErrorProof()),
                () -> assertThat(exception.getMessage()).isEqualTo("stop now"),
                () -> assertThat(exception.getStackTrace()).isEmpty(),
                () -> assertThat(exception.fillInStackTrace()).isSameAs(exception),
                () -> assertThat(diagnostics.snapshot().all()).containsExactly(diagnostic));
    }

    @Test
    @DisplayName("coded fatal messages include the code id")
    void prefixesCodedMessage() {
        final Diagnostic diagnostic = Diagnostic.builder(
                FixtureCode.ERROR,
                FixtureCode.ERROR.template().bind(Arg.text("value", "bad"))).build();

        final FatalDiagnosticException exception = Diagnostics.create().fatal(diagnostic);

        assertThat(exception.getMessage()).isEqualTo("ZZ0001: fixture error bad");
    }

    @Test
    @DisplayName("fatal rejects non-error diagnostics without emitting")
    void rejectsNonError() {
        final Diagnostics diagnostics = Diagnostics.create();
        final Diagnostic warning = Diagnostic.builder(Severity.WARNING, Message.text("warning")).build();

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> diagnostics.fatal(warning))
                        .withMessageContaining("ERROR or BUG"),
                () -> assertThat(diagnostics.snapshot()).isEmpty());
    }

    @Test
    @DisplayName("fatal bypasses an open speculation")
    void bypassesSpeculation() {
        final Diagnostics diagnostics = Diagnostics.create();
        try (Speculation speculation = diagnostics.speculate()) {
            final FatalDiagnosticException exception = diagnostics.fatal(
                    Diagnostic.builder(Severity.ERROR, Message.text("fatal")).build());

            assertAll(
                    () -> assertThat(speculation.size()).isZero(),
                    () -> assertThat(diagnostics.snapshot().all()).containsExactly(exception.diagnostic()),
                    () -> assertThat(diagnostics.vouchesFor(exception.proof())).isTrue());
        }
    }

    @Test
    @DisplayName("fatal errors replay from forks without consulting the parent visibility limit")
    void forkFatalBypassesParentLimit() {
        final Diagnostics parent = Diagnostics.create(DiagnosticPolicy.builder().errorLimit(1).build());
        final Diagnostic visible = Diagnostic.builder(Severity.ERROR, Message.text("visible")).build();
        final Diagnostic fatal = Diagnostic.builder(Severity.ERROR, Message.text("fatal worker failure")).build();
        parent.emit(visible);
        final Diagnostics child = parent.fork();
        final FatalDiagnosticException exception = child.fatal(fatal);

        parent.join(child);

        assertAll(
                () -> assertThat(parent.snapshot().all()).containsExactly(visible, fatal),
                () -> assertThat(parent.errorCount()).isEqualTo(2),
                () -> assertThat(parent.hiddenCount()).isZero(),
                () -> assertThat(parent.vouchesFor(exception.proof())).isTrue());
    }

    @Test
    @DisplayName("fatal emission from a fork surfaces only when the parent joins it")
    void replaysForkFatalAtJoin() {
        final Diagnostics parent = Diagnostics.create();
        final Diagnostics child = parent.fork();
        final FatalDiagnosticException exception = child.fatal(
                Diagnostic.builder(Severity.BUG, Message.text("worker failed")).build());

        assertThat(parent.snapshot()).isEmpty();
        parent.join(child);

        assertAll(
                () -> assertThat(parent.snapshot().all()).containsExactly(exception.diagnostic()),
                () -> assertThat(parent.vouchesFor(exception.proof())).isTrue());
    }
}
