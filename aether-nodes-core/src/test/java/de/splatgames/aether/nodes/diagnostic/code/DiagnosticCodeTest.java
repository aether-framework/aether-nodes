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

package de.splatgames.aether.nodes.diagnostic.code;

import de.splatgames.aether.nodes.diagnostic.Severity;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies diagnostic-code defaults and the safe enum initialization pattern.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DiagnosticCodeTest {

    @Test
    @DisplayName("code enums expose stable ids and inherit optional defaults")
    void exposesDefaults() {
        assertAll(
                () -> assertThat(TestCode.INVALID.id()).isEqualTo("MC2004"),
                () -> assertThat(TestCode.INVALID.space()).isSameAs(TestCode.SPACE),
                () -> assertThat(TestCode.INVALID.defaultSeverity()).isEqualTo(Severity.ERROR),
                () -> assertThat(TestCode.INVALID.summary()).isEqualTo("invalid value"),
                () -> assertThat(TestCode.INVALID.template()).isNull(),
                () -> assertThat(TestCode.INVALID.lint()).isNull(),
                () -> assertThat(TestCode.INVALID.retired()).isFalse(),
                () -> assertThat(TestCode.INVALID.toString()).isEqualTo("MC2004"));
    }

    /**
     * Declares a code without dereferencing the static space from its enum constructor.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum TestCode implements DiagnosticCode {

        /**
         * Invalid input value.
         */
        INVALID("MC2004", Severity.ERROR, "invalid value");

        /**
         * Code space initialized after all enum constants.
         */
        @NotNull
        private static final CodeSpace SPACE = CodeSpace.numeric("MC").build();

        /**
         * Stable wire id.
         */
        @NotNull
        private final String id;

        /**
         * Default severity.
         */
        @NotNull
        private final Severity severity;

        /**
         * Short summary.
         */
        @NotNull
        private final String summary;

        /**
         * Stores metadata without touching {@link #SPACE}.
         *
         * @param id the wire id
         * @param severity the default severity
         * @param summary the short summary
         */
        TestCode(@NotNull final String id, @NotNull final Severity severity, @NotNull final String summary) {
            this.id = id;
            this.severity = severity;
            this.summary = summary;
        }

        /**
         * Returns the test wire id.
         *
         * @return {@code MC2004}
         */
        @NotNull
        @Override
        public String id() {
            return this.id;
        }

        /**
         * Returns the safely initialized static space.
         *
         * @return the example space
         */
        @NotNull
        @Override
        public CodeSpace space() {
            return SPACE;
        }

        /**
         * Returns the retained severity.
         *
         * @return the default severity
         */
        @NotNull
        @Override
        public Severity defaultSeverity() {
            return this.severity;
        }

        /**
         * Returns the retained summary.
         *
         * @return the short summary
         */
        @NotNull
        @Override
        public String summary() {
            return this.summary;
        }

        /**
         * Returns the test wire id.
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
