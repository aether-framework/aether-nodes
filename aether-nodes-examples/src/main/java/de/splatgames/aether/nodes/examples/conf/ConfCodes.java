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

package de.splatgames.aether.nodes.examples.conf;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeDeclaration;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpec;
import de.splatgames.aether.nodes.diagnostic.code.ExplanationRequirement;
import org.jetbrains.annotations.NotNull;

/**
 * Declares stable diagnostics owned by the configuration example language.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
enum ConfCodes implements CodeDeclaration {

    // @formatter:off
    // @start region="confCodes"
    /**
     * Reports an entry that has no preceding named section.
     */
    ENTRY_OUTSIDE_SECTION(CodeSpec.of(
            "CF0001", Severity.ERROR, "entry outside a section", "entry {key} is not inside a section")),

    /**
     * Reports a directive token that the textual preprocessor did not consume.
     */
    UNPROCESSED_DIRECTIVE(CodeSpec.of(
            "CF0002", Severity.ERROR, "directive was not processed", "directive {directive} was not processed"));

    /**
     * Code-space policy initialized after all enum constants.
     */
    @NotNull
    static final CodeSpace SPACE = CodeSpace.numeric("CF")
            .displayName("conf")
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
    ConfCodes(@NotNull final CodeSpec spec) {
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
     * Returns the configuration language's code space.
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
