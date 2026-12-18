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

package de.splatgames.aether.nodes.examples.mote;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeDeclaration;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpec;
import de.splatgames.aether.nodes.diagnostic.code.ExplanationRequirement;
import org.jetbrains.annotations.NotNull;

/**
 * Declares stable diagnostics owned by the Mote example language.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
enum MoteCodes implements CodeDeclaration {

    // @formatter:off
    // @start region="moteCodesFirst"
    /**
     * Reports a function declaration inside a block.
     */
    NESTED_FUNCTION(CodeSpec.of(
            "MT0001", Severity.ERROR, "function declared inside a block",
            "functions can only be declared at the top level")),
    // @end
    // @formatter:on

    /**
     * Reports an assignment whose target is not a name.
     */
    INVALID_ASSIGNMENT_TARGET(CodeSpec.of(
            "MT0002", Severity.ERROR, "assignment to an expression",
            "cannot assign to this expression")),

    /**
     * Reports a repeated top-level function name.
     */
    DUPLICATE_FUNCTION(CodeSpec.of(
            "MT0003", Severity.ERROR, "function declared twice",
            "function {name} is declared twice")),

    /**
     * Reports a name that has no visible binding or function.
     */
    UNKNOWN_NAME(CodeSpec.of(
            "MT0101", Severity.ERROR, "name is not defined",
            "{name} is not defined")),

    /**
     * Reports an operation applied to a value of the wrong type.
     */
    TYPE_MISMATCH(CodeSpec.of(
            "MT0102", Severity.ERROR, "value has the wrong type",
            "expected {expected}, found {found}")),

    /**
     * Reports integer division by zero.
     */
    DIVISION_BY_ZERO(CodeSpec.of(
            "MT0103", Severity.ERROR, "division by zero",
            "division by zero")),

    /**
     * Reports a function call with the wrong number of arguments.
     */
    ARGUMENT_COUNT(CodeSpec.of(
            "MT0104", Severity.ERROR, "wrong number of arguments",
            "function {name} takes {expected} but the call supplies {actual}")),

    /**
     * Reports assignment to an immutable binding.
     */
    IMMUTABLE_BINDING(CodeSpec.of(
            "MT0105", Severity.ERROR, "assignment to an immutable binding",
            "{name} is immutable and cannot be assigned"));

    // @formatter:off
    // @start region="moteCodeSpace"
    /**
     * Code-space policy initialized after all enum constants.
     */
    @NotNull
    static final CodeSpace SPACE = CodeSpace.numeric("MT")
            .displayName("Mote")
            .explanationRequirement(ExplanationRequirement.ERRORS_AND_WARNINGS)
            .build();

    /**
     * Immutable declaration metadata stored without reading {@link #SPACE}.
     */
    @NotNull
    private final CodeSpec spec;

    /**
     * Stores one immutable Mote diagnostic specification.
     *
     * @param spec the declaration metadata
     */
    MoteCodes(@NotNull final CodeSpec spec) {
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
     * Returns the Mote code space.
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
    // @end
    // @formatter:on
}
