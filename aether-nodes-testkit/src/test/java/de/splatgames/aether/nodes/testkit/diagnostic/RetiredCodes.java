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
 * Supplies one active and one retired declaration for lock-state tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
enum RetiredCodes implements DiagnosticCode {

    /**
     * Active reservation.
     */
    ACTIVE("ZR0001", false),

    /**
     * Retired reservation.
     */
    RETIRED("ZR0002", true);

    /**
     * Shared owning space.
     */
    private static final CodeSpace SPACE = CodeSpace.numeric("ZR").build();

    /**
     * Stable wire id.
     */
    @NotNull
    private final String id;

    /**
     * Whether the constant is retired.
     */
    private final boolean retired;

    /**
     * Creates one state fixture.
     *
     * @param id wire id
     * @param retired whether the reservation is retired
     */
    RetiredCodes(@NotNull final String id, final boolean retired) {
        this.id = id;
        this.retired = retired;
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
     * @return retirement-fixture space
     */
    @NotNull
    @Override
    public CodeSpace space() {
        return SPACE;
    }

    /**
     * Returns an error severity.
     *
     * @return {@link Severity#ERROR}
     */
    @NotNull
    @Override
    public Severity defaultSeverity() {
        return Severity.ERROR;
    }

    /**
     * Returns a valid summary.
     *
     * @return {@code retirement sample}
     */
    @NotNull
    @Override
    public String summary() {
        return "retirement sample";
    }

    /**
     * Returns the configured reservation state.
     *
     * @return whether the declaration is retired
     */
    @Override
    public boolean retired() {
        return this.retired;
    }

    /**
     * Returns the wire id.
     *
     * @return configured id
     */
    @NotNull
    @Override
    public String toString() {
        return this.id;
    }
}
