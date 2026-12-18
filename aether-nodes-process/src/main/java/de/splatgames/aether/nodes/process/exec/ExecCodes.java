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

package de.splatgames.aether.nodes.process.exec;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Declares diagnostics produced while starting and running external programs.
 *
 * <p>Constants are immutable and thread-safe. Additional execution diagnostics may be added in later releases, so a
 * switch over the enum requires a {@code default} branch when it must remain source-compatible.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum ExecCodes implements DiagnosticCode {

    /**
     * Reports a program that could not be started.
     */
    FAILED_TO_START(
            "AN0780",
            Severity.ERROR,
            "a program could not be started",
            "cannot start {program}: {reason}"),

    /**
     * Reports a program terminated after exceeding its configured timeout.
     */
    TIMED_OUT(
            "AN0781",
            Severity.ERROR,
            "a program exceeded its time limit",
            "{program} did not finish within {timeout} and was terminated"),

    /**
     * Reports a program terminated after exceeding its combined output cap.
     */
    OUTPUT_LIMIT_EXCEEDED(
            "AN0782",
            Severity.ERROR,
            "a program exceeded its output limit",
            "{program} produced more than {limit} bytes of output and was terminated"),

    /**
     * Reports processes that remained alive after all bounded termination attempts.
     */
    PROCESSES_LEFT_ALIVE(
            "AN0783",
            Severity.WARNING,
            "processes survived termination",
            "{count} started by {program} could not be terminated"),

    /**
     * Reports a program that exited with a non-zero status code.
     */
    EXIT_FAILURE(
            "AN0784",
            Severity.ERROR,
            "a program exited with a failure code",
            "{program} exited with code {code}");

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
     * @param id the stable framework id
     * @param severity the default severity
     * @param summary the lower-case summary without a trailing period
     * @param template the message pattern bound by execution results
     * @throws NullPointerException if an argument is {@code null}
     */
    ExecCodes(@NotNull final String id,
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
     * @return {@link Severity#ERROR}, except {@link #PROCESSES_LEFT_ALIVE}, which is a warning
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
