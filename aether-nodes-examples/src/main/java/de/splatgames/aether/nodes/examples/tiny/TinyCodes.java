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

package de.splatgames.aether.nodes.examples.tiny;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeDeclaration;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpec;
import de.splatgames.aether.nodes.diagnostic.code.ExplanationRequirement;
import org.jetbrains.annotations.NotNull;

/**
 * Declares stable diagnostics owned by the tiny example language.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
enum TinyCodes implements CodeDeclaration {

    /**
     * Reports a call whose argument count differs from its function declaration.
     */
    ARGUMENT_COUNT(CodeSpec.of(
            "TY0001", Severity.ERROR, "wrong number of arguments",
            "function {name} takes {expected} but the call supplies {actual}")),

    /**
     * Reports a driver input path that cannot be mapped injectively to a non-empty output stem.
     */
    SOURCE_EXTENSION(CodeSpec.of(
            "TY0002", Severity.ERROR, "source file without a non-empty tiny stem",
            "{path} does not have a non-empty .tiny stem")),

    /**
     * Reports a native target whose source does not define a zero-parameter {@code main} function.
     */
    NO_ENTRY_POINT(CodeSpec.of(
            "TY0003", Severity.ERROR, "no entry point for a native program",
            "the native target needs a function main without parameters"));

    /**
     * Code-space policy initialized after all enum constants.
     */
    @NotNull
    static final CodeSpace SPACE = CodeSpace.numeric("TY")
            .displayName("Tiny")
            .explanationRequirement(ExplanationRequirement.ERRORS_AND_WARNINGS)
            .build();

    /**
     * Immutable declaration metadata stored without reading {@link #SPACE}.
     */
    @NotNull
    private final CodeSpec spec;

    /**
     * Stores one immutable tiny diagnostic specification.
     *
     * @param spec the declaration metadata
     */
    TinyCodes(@NotNull final CodeSpec spec) {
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
     * Returns the tiny-language code space.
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
