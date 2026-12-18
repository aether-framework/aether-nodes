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

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import org.jetbrains.annotations.NotNull;

/**
 * Provides two valid active declarations for verifier and lock-file tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
enum SampleCodes implements DiagnosticCode {

    /**
     * First sample declaration with a constant-specific class body.
     */
    FIRST("ZZ0001", "first sample") {
        /**
         * Keeps the sample active while exercising enum declaration names and resource lookup.
         *
         * @return {@code false}
         */
        @Override
        public boolean retired() {
            return false;
        }
    },

    /**
     * Second sample declaration.
     */
    SECOND("ZZ0002", "second sample");

    /**
     * Shared owning space initialized after the constants.
     */
    static final CodeSpace SPACE = CodeSpace.numeric("ZZ").build();

    /**
     * Stable wire id.
     */
    @NotNull
    private final String id;

    /**
     * Stable summary.
     */
    @NotNull
    private final String summary;

    /**
     * Creates one stable sample declaration.
     *
     * @param id wire id
     * @param summary stable summary
     */
    SampleCodes(@NotNull final String id, @NotNull final String summary) {
        this.id = id;
        this.summary = summary;
    }

    /**
     * Returns the wire id.
     *
     * @return configured id
     */
    @NotNull
    @Override
    public String id() {
        return this.id;
    }

    /**
     * Returns the shared owning space.
     *
     * @return sample code space
     */
    @NotNull
    @Override
    public CodeSpace space() {
        return SPACE;
    }

    /**
     * Returns an error severity for each sample.
     *
     * @return {@link Severity#ERROR}
     */
    @NotNull
    @Override
    public Severity defaultSeverity() {
        return Severity.ERROR;
    }

    /**
     * Returns the stable summary.
     *
     * @return configured summary
     */
    @NotNull
    @Override
    public String summary() {
        return this.summary;
    }

    /**
     * Returns the wire id for V6.
     *
     * @return configured id
     */
    @NotNull
    @Override
    public String toString() {
        return this.id;
    }
}
