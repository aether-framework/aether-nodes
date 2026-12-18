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

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.code.LintInfo;
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the frozen reporting enum shape and hosts package-local code fixtures.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ReportingEnumsTest {

    @Test
    @DisplayName("deduplication constants are frozen in declaration order")
    void freezesDeduplicationConstants() {
        assertThat(Deduplication.values()).containsExactly(Deduplication.NONE, Deduplication.EXACT);
    }

    /**
     * Supplies coded and lint diagnostics used across collector tests.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    enum FixtureCode implements DiagnosticCode {

        /**
         * Error with one text placeholder.
         */
        ERROR("ZZ0001", Severity.ERROR, "fixture error", "fixture error {value}", null),

        /**
         * Ordinary warning with one text placeholder.
         */
        WARNING("ZZ0002", Severity.WARNING, "fixture warning", "fixture warning {value}", null),

        /**
         * Informational diagnostic with one text placeholder.
         */
        INFO("ZZ0003", Severity.INFO, "fixture information", "fixture information {value}", null),

        /**
         * Warning lint whose declared level remains a warning.
         */
        LINT_WARN("ZZ0004", Severity.WARNING, "fixture warning lint", "fixture lint {value}",
                new LintInfo("shadowed-key", LintLevel.WARN, "configuration")),

        /**
         * Warning lint whose declared level promotes it to an error.
         */
        LINT_DENY("ZZ0005", Severity.WARNING, "fixture denied lint", "fixture denied lint {value}",
                new LintInfo("denied-key", LintLevel.DENY, "configuration")),

        /**
         * Code intentionally lacking a reusable message template.
         */
        NO_TEMPLATE("ZZ0006", Severity.WARNING, "fixture without template", null, null);

        /**
         * Shared numeric fixture code space.
         */
        @NotNull
        private static final CodeSpace SPACE = CodeSpace.numeric("ZZ").build();

        /**
         * Stable wire id.
         */
        @NotNull
        private final String id;

        /**
         * Declared default severity.
         */
        @NotNull
        private final Severity severity;

        /**
         * Stable short summary.
         */
        @NotNull
        private final String summary;

        /**
         * Optional reusable template.
         */
        @Nullable
        private final MessageTemplate template;

        /**
         * Optional lint metadata.
         */
        @Nullable
        private final LintInfo lint;

        /**
         * Captures fixture metadata without dereferencing the static code space.
         *
         * @param id the stable wire id
         * @param severity the declared severity
         * @param summary the short summary
         * @param template the optional template pattern
         * @param lint the optional lint metadata
         */
        FixtureCode(@NotNull final String id, @NotNull final Severity severity, @NotNull final String summary,
                    @Nullable final String template, @Nullable final LintInfo lint) {
            this.id = id;
            this.severity = severity;
            this.summary = summary;
            this.template = template == null ? null : MessageTemplate.of(template);
            this.lint = lint;
        }

        /**
         * Returns the fixture wire id.
         *
         * @return the retained id
         */
        @NotNull
        @Override
        public String id() {
            return this.id;
        }

        /**
         * Returns the shared fixture code space.
         *
         * @return the numeric fixture space
         */
        @NotNull
        @Override
        public CodeSpace space() {
            return SPACE;
        }

        /**
         * Returns the retained severity.
         *
         * @return the declared severity
         */
        @NotNull
        @Override
        public Severity defaultSeverity() {
            return this.severity;
        }

        /**
         * Returns the retained summary.
         *
         * @return the stable short summary
         */
        @NotNull
        @Override
        public String summary() {
            return this.summary;
        }

        /**
         * Returns the optional retained template.
         *
         * @return the template, or {@code null}
         */
        @Nullable
        @Override
        public MessageTemplate template() {
            return this.template;
        }

        /**
         * Returns optional lint metadata.
         *
         * @return the lint metadata, or {@code null}
         */
        @Nullable
        @Override
        public LintInfo lint() {
            return this.lint;
        }

        /**
         * Returns the fixture wire id.
         *
         * @return the same value as {@link #id()}
         */
        @NotNull
        @Override
        public String toString() {
            return this.id;
        }
    }
}
