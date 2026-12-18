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

package de.splatgames.aether.nodes.ide;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Declares diagnostics produced by the protocol-independent IDE host.
 *
 * <p>Constants are immutable and thread-safe. Additional IDE diagnostics may be added in later releases, so a switch
 * over the enum requires a {@code default} branch when it must remain source-compatible.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum IdeCodes implements DiagnosticCode {

    /**
     * Reports an exception or invalid result from a language feature provider.
     */
    PROVIDER_FAILED(
            "AN0950",
            Severity.BUG,
            "language feature provider failed",
            "{feature} provider failed for {path}: {exception}"),

    /**
     * Reports a document whose UTF-16 length exceeds the configured host limit.
     */
    DOCUMENT_TOO_LARGE(
            "AN0951",
            Severity.WARNING,
            "document exceeds the size limit",
            "{path} has {length} characters, more than the limit of {limit}; language features are disabled"),

    /**
     * Reports an incremental tokenization that differs from full tokenization.
     */
    RELEX_DIVERGED(
            "AN0952",
            Severity.BUG,
            "incremental relexing diverged",
            "incremental relexing of {path} diverged from a full relex: {difference}"),

    /**
     * Reports a diagnostic span that cannot be mapped to a workspace path.
     */
    UNMAPPED_LOCATION(
            "AN0953",
            Severity.WARNING,
            "diagnostic location outside the workspace",
            "diagnostic location in {unit} does not belong to a workspace file");

    /**
     * Stable framework wire id.
     */
    @NotNull
    private final String id;

    /**
     * Default severity.
     */
    @NotNull
    private final Severity severity;

    /**
     * Short English condition summary.
     */
    @NotNull
    private final String summary;

    /**
     * Parsed reusable message shape.
     */
    @NotNull
    private final MessageTemplate template;

    /**
     * Creates one immutable framework code declaration.
     *
     * @param id the stable framework id
     * @param severity the default severity
     * @param summary the lower-case summary without a trailing period
     * @param template the message pattern bound at the report site
     * @throws NullPointerException if an argument is {@code null}
     */
    IdeCodes(@NotNull final String id, @NotNull final Severity severity,
             @NotNull final String summary, @NotNull final String template) {
        this.id = Objects.requireNonNull(id, "id");
        this.severity = Objects.requireNonNull(severity, "severity");
        this.summary = Objects.requireNonNull(summary, "summary");
        this.template = MessageTemplate.of(Objects.requireNonNull(template, "template"));
    }

    /**
     * Returns the stable framework wire id.
     *
     * @return the declaring constant's {@code AN} identifier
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
     * Returns the default severity.
     *
     * @return the declaring constant's configured severity
     */
    @NotNull
    @Override
    public Severity defaultSeverity() {
        return this.severity;
    }

    /**
     * Returns the stable short condition summary.
     *
     * @return the declaring constant's configured summary
     */
    @NotNull
    @Override
    public String summary() {
        return this.summary;
    }

    /**
     * Returns the parsed report template.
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
