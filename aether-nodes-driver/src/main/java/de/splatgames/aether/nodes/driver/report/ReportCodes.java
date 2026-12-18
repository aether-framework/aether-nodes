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

package de.splatgames.aether.nodes.driver.report;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Declares diagnostics produced while configuring and writing diagnostic reports.
 *
 * <p>Constants are immutable and thread-safe. Additional reporting diagnostics may be added in later releases, so a
 * switch over the enum requires a {@code default} branch when it must remain source-compatible.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum ReportCodes implements DiagnosticCode {

    /**
     * Reports a diagnostic output target that could not be written.
     */
    DIAGNOSTIC_OUTPUT_FAILED(
            "AN0890",
            Severity.ERROR,
            "diagnostics cannot be written",
            "cannot write diagnostics to {path}: {reason}"),

    /**
     * Reports an identifier that is not registered as a diagnostic code.
     */
    UNKNOWN_CODE(
            "AN0891",
            Severity.ERROR,
            "an explained code is unknown",
            "unknown diagnostic code {code}"),

    /**
     * Reports a registered diagnostic code without a detailed explanation.
     */
    MISSING_EXPLANATION(
            "AN0892",
            Severity.WARNING,
            "a code has no detailed explanation",
            "diagnostic code {code} has no detailed explanation"),

    /**
     * Reports a lint-level option that names no known lint or lint group.
     */
    UNKNOWN_LINT(
            "AN0893",
            Severity.ERROR,
            "a lint option names no lint",
            "unknown lint or lint group {name}"),

    /**
     * Reports an attempt to relax a lint whose level is permanently forbidden.
     */
    FORBIDDEN_LINT_LEVEL(
            "AN0894",
            Severity.ERROR,
            "a forbidden lint cannot be relaxed",
            "lint {name} is forbidden and cannot be set to {level}");

    /**
     * Stores the stable framework wire id.
     */
    @NotNull
    private final String id;

    /**
     * Stores the default severity.
     */
    @NotNull
    private final Severity severity;

    /**
     * Stores the short English condition summary.
     */
    @NotNull
    private final String summary;

    /**
     * Stores the parsed reusable message shape.
     */
    @NotNull
    private final MessageTemplate template;

    /**
     * Creates one immutable framework code declaration.
     *
     * @param id stable framework id
     * @param severity default severity
     * @param summary lower-case summary without a trailing period
     * @param template message pattern bound by reporting diagnostics
     * @throws NullPointerException if an argument is {@code null}
     */
    ReportCodes(@NotNull final String id,
            @NotNull final Severity severity,
            @NotNull final String summary,
            @NotNull final String template) {
        this.id = Objects.requireNonNull(id, "id");
        this.severity = Objects.requireNonNull(severity, "severity");
        this.summary = Objects.requireNonNull(summary, "summary");
        this.template = MessageTemplate.of(Objects.requireNonNull(template, "template"));
    }

    /**
     * Returns the stable framework wire id.
     *
     * @return the declaring constant's stable {@code AN} identifier
     */
    @NotNull
    @Override
    public String id() {
        return this.id;
    }

    /**
     * Returns the reserved framework code space.
     *
     * @return {@link CodeSpace#FRAMEWORK}
     */
    @NotNull
    @Override
    public CodeSpace space() {
        return CodeSpace.FRAMEWORK;
    }

    /**
     * Returns the configured default severity.
     *
     * @return the declaring constant's configured severity
     */
    @NotNull
    @Override
    public Severity defaultSeverity() {
        return this.severity;
    }

    /**
     * Returns the stable short English condition summary.
     *
     * @return the declaring constant's configured summary
     */
    @NotNull
    @Override
    public String summary() {
        return this.summary;
    }

    /**
     * Returns the parsed template used by the declaring diagnostic.
     *
     * @return the non-null reusable template
     */
    @NotNull
    @Override
    public MessageTemplate template() {
        return this.template;
    }

    /**
     * Returns the stable wire representation.
     *
     * @return the same value as {@link #id()}
     */
    @NotNull
    @Override
    public String toString() {
        return this.id;
    }
}
