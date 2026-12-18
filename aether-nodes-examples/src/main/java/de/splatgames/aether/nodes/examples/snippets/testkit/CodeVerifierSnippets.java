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

package de.splatgames.aether.nodes.examples.snippets.testkit;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.code.ExplanationRequirement;
import de.splatgames.aether.nodes.diagnostic.code.LintInfo;
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.nodes.testkit.diagnostic.CodeSpaceVerifier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;

/**
 * Contains the compiled diagnostic-code verifier documentation example.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CodeVerifierSnippets {

    /**
     * Prevents example-container instantiation.
     */
    private CodeVerifierSnippets() {
    }

    /**
     * Verifies declarations, explanations and the committed permanent-reservation file.
     *
     * @return the verified ids in declaration order
     */
    @NotNull
    public static String verifyCodeSpace() {
        // @formatter:off
        // @start region="verifyCodeSpace"
        CodeSpaceVerifier.assertValid(PortCodes.class,
                Path.of("src/test/resources/aether-codes/PK/PortCodes.codes"));
        // @end region="verifyCodeSpace"
        // @formatter:on
        return PortCodes.INVALID_PACKET + " " + PortCodes.DEPRECATED_HEADER + " " + PortCodes.OLD_PACKET;
    }
}

/**
 * Declares packet-language diagnostics used by the verifier example.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
enum PortCodes implements DiagnosticCode {

    /**
     * Invalid packet declaration.
     */
    INVALID_PACKET("PK0001", Severity.ERROR, "invalid packet", null, false),

    /**
     * Deprecated packet header lint.
     */
    DEPRECATED_HEADER(
            "PK0002",
            Severity.WARNING,
            "deprecated header",
            new LintInfo("deprecated-header", LintLevel.WARN, "packet-style"),
            false),

    /**
     * Permanently reserved retired packet code.
     */
    OLD_PACKET("PK0003", Severity.ERROR, "retired packet", null, true);

    /**
     * Packet code-space policy initialized after every enum constant.
     */
    private static final CodeSpace SPACE = CodeSpace.numeric("PK")
            .displayName("Packet")
            .explanationRequirement(ExplanationRequirement.ERRORS_AND_WARNINGS)
            .build();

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
     * Stable summary.
     */
    @NotNull
    private final String summary;

    /**
     * Optional lint policy.
     */
    @Nullable
    private final LintInfo lint;

    /**
     * Whether the id is permanently retired.
     */
    private final boolean retired;

    /**
     * Creates one packet code without reading the static code-space field during enum initialization.
     *
     * @param id stable wire id
     * @param severity default severity
     * @param summary stable summary
     * @param lint optional lint metadata
     * @param retired whether the id is retired
     */
    PortCodes(@NotNull final String id,
            @NotNull final Severity severity,
            @NotNull final String summary,
            @Nullable final LintInfo lint,
            final boolean retired) {
        this.id = id;
        this.severity = severity;
        this.summary = summary;
        this.lint = lint;
        this.retired = retired;
    }

    /**
     * Returns the stable wire id.
     *
     * @return configured id
     */
    @NotNull
    @Override
    public String id() {
        return this.id;
    }

    /**
     * Returns the packet code space after enum initialization.
     *
     * @return packet code space
     */
    @NotNull
    @Override
    public CodeSpace space() {
        return SPACE;
    }

    /**
     * Returns the default severity.
     *
     * @return configured severity
     */
    @NotNull
    @Override
    public Severity defaultSeverity() {
        return this.severity;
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
     * Returns optional lint policy.
     *
     * @return lint metadata, or {@code null} for a non-lint code
     */
    @Nullable
    @Override
    public LintInfo lint() {
        return this.lint;
    }

    /**
     * Reports whether the id remains only as a reservation.
     *
     * @return configured retirement state
     */
    @Override
    public boolean retired() {
        return this.retired;
    }

    /**
     * Returns the stable wire id.
     *
     * @return configured id
     */
    @NotNull
    @Override
    public String toString() {
        return this.id;
    }
}
