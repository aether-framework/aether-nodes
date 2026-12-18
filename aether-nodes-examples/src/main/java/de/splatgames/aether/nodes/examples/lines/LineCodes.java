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

package de.splatgames.aether.nodes.examples.lines;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeDeclaration;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpec;
import de.splatgames.aether.nodes.diagnostic.code.ExplanationRequirement;
import org.jetbrains.annotations.NotNull;

/**
 * Declares stable diagnostics owned by the line-oriented example language.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
enum LineCodes implements CodeDeclaration {

    /**
     * Reports an interpolation with no expression.
     */
    EMPTY_INTERPOLATION(CodeSpec.of(
            "LN0001", Severity.ERROR, "empty interpolation", "empty interpolation")),

    /**
     * Warns when a key repeats in one top-level or section scope.
     */
    DUPLICATE_KEY(CodeSpec.of(
            "LN0002", Severity.WARNING, "duplicate key", "key {key} is already defined in this scope")),

    /**
     * Reports an entry key that follows another construct on the same line.
     */
    ENTRY_NOT_AT_LINE_START(CodeSpec.of(
            "LN0003", Severity.ERROR, "entry does not start a line", "entry {key} must start on its own line"));

    /**
     * Code-space policy initialized after all enum constants.
     */
    @NotNull
    static final CodeSpace SPACE = CodeSpace.numeric("LN")
            .displayName("Line Config")
            .explanationRequirement(ExplanationRequirement.ERRORS_AND_WARNINGS)
            .build();

    /**
     * Immutable declaration metadata stored without reading {@link #SPACE}.
     */
    @NotNull
    private final CodeSpec spec;

    /**
     * Stores one immutable code specification.
     *
     * @param spec the declaration metadata
     */
    LineCodes(@NotNull final CodeSpec spec) {
        this.spec = spec;
    }

    /**
     * Returns immutable declaration metadata.
     *
     * @return the configured specification
     */
    @NotNull
    @Override
    public CodeSpec spec() {
        return this.spec;
    }

    /**
     * Returns the line-language code space.
     *
     * @return the shared code-space policy
     */
    @NotNull
    @Override
    public CodeSpace space() {
        return SPACE;
    }

    /**
     * Returns the stable wire identifier for concise logs.
     *
     * @return the configured identifier
     */
    @NotNull
    @Override
    public String toString() {
        return this.spec.id();
    }
}
