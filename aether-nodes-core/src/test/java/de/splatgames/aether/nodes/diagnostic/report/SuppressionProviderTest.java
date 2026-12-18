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
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.source.Span;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies no-suppression identity and collector lookup conditions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SuppressionProviderTest {

    @Test
    @DisplayName("none is shared and returns null for located and locationless lints")
    void sharesNoSuppressionProvider() {
        final SuppressionProvider first = SuppressionProvider.none();
        final SuppressionProvider second = SuppressionProvider.none();

        assertAll(
                () -> assertThat(first).isSameAs(second),
                () -> assertThat(first.levelAt(FixtureCode.LINT_WARN, Span.of(0, 1, 2))).isNull(),
                () -> assertThat(first.levelAt(FixtureCode.LINT_WARN, null)).isNull(),
                () -> assertThatNullPointerException().isThrownBy(() -> first.levelAt(null, null))
                        .withMessageContaining("lint"));
    }

    @Test
    @DisplayName("collector supplies the lint code and nullable anchor exactly once")
    void receivesLintOccurrence() {
        final RecordingProvider provider = new RecordingProvider(LintLevel.WARN);
        final Diagnostics diagnostics = Diagnostics.create(DiagnosticPolicy.builder()
                .suppressions(provider)
                .build());
        final Span span = Span.of(0, 2, 3);

        diagnostics.report(FixtureCode.LINT_WARN, span, Arg.text("value", "x"));
        diagnostics.report(FixtureCode.LINT_WARN, null, Arg.text("value", "y"));

        assertAll(
                () -> assertThat(provider.codes).containsExactly(FixtureCode.LINT_WARN, FixtureCode.LINT_WARN),
                () -> assertThat(provider.anchors).containsExactly(span, null));
    }

    @Test
    @DisplayName("provider is skipped for non-lints and policy-forbidden lints")
    void skipsProviderWhenNotApplicable() {
        final RecordingProvider provider = new RecordingProvider(LintLevel.ALLOW);
        final DiagnosticPolicy policy = DiagnosticPolicy.builder()
                .suppressions(provider)
                .level("configuration", LintLevel.FORBID)
                .build();
        final Diagnostics diagnostics = Diagnostics.create(policy);

        diagnostics.report(FixtureCode.WARNING, null, Arg.text("value", "plain"));
        final ErrorReported proof = diagnostics.report(
                FixtureCode.LINT_WARN, null, Arg.text("value", "lint"));

        assertAll(
                () -> assertThat(provider.codes).isEmpty(),
                () -> assertThat(proof).isNotNull());
    }

    /**
     * Records exact suppression lookups while returning a fixed level.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RecordingProvider implements SuppressionProvider {

        /**
         * Codes in call order.
         */
        @NotNull
        private final List<DiagnosticCode> codes = new ArrayList<>();

        /**
         * Nullable anchors in call order.
         */
        @NotNull
        private final List<Span> anchors = new ArrayList<>();

        /**
         * Fixed answer.
         */
        @Nullable
        private final LintLevel answer;

        /**
         * Creates a recorder with one fixed answer.
         *
         * @param answer the answer, or {@code null}
         */
        private RecordingProvider(@Nullable final LintLevel answer) {
            this.answer = answer;
        }

        /**
         * Records one lookup and returns the fixed answer.
         *
         * @param lint the lint code
         * @param anchor the nullable occurrence anchor
         * @return the configured fixed answer
         */
        @Nullable
        @Override
        public LintLevel levelAt(@NotNull final DiagnosticCode lint, @Nullable final Span anchor) {
            this.codes.add(lint);
            this.anchors.add(anchor);
            return this.answer;
        }
    }
}
