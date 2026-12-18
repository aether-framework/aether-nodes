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

package de.splatgames.aether.nodes.process.isolation;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Declares diagnostics produced while launching and supervising isolated workers.
 *
 * <p>Constants are immutable and thread-safe. Additional isolation diagnostics may be added in later releases, so a
 * switch over the enum requires a {@code default} branch when it must remain source-compatible.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum IsolationCodes implements DiagnosticCode {

    /**
     * Reports a worker that could not be launched or initialized.
     */
    WORKER_START_FAILED(
            "AN0792",
            Severity.BUG,
            "a worker process failed to start",
            "worker process failed to start: {detail}"),

    /**
     * Reports an isolated evaluation that exceeded a hard host or JVM limit.
     */
    LIMIT_EXCEEDED(
            "AN0793",
            Severity.ERROR,
            "an isolated evaluation exceeded a hard limit",
            "isolated evaluation exceeded its {limit} limit"),

    /**
     * Reports a worker failure after startup.
     */
    WORKER_FAILED(
            "AN0794",
            Severity.BUG,
            "a worker process failed",
            "worker process {failure}: {detail}"),

    /**
     * Reports malformed or unexpected traffic from a worker.
     */
    PROTOCOL_VIOLATION(
            "AN0795",
            Severity.BUG,
            "a worker process violated the protocol",
            "worker process violated the protocol: {detail}"),

    /**
     * Reports a class that cannot be loaded from the configured worker class path.
     */
    CLASS_NOT_LOADABLE(
            "AN0796",
            Severity.ERROR,
            "a class is missing from the worker class path",
            "class {class} cannot be loaded from the worker class path"),

    /**
     * Reports a managed ahead-of-time cache that could not be used.
     */
    AOT_CACHE_UNUSABLE(
            "AN0797",
            Severity.WARNING,
            "a managed AOT cache could not be used",
            "the managed AOT cache {path} could not be used: {detail}"),

    /**
     * Reports worker diagnostics rejected because their wire content was invalid.
     */
    INVALID_DIAGNOSTICS_DROPPED(
            "AN0798",
            Severity.WARNING,
            "invalid worker diagnostics were dropped",
            "dropped {count} from the worker because of invalid content"),

    /**
     * Reports worker log text discarded after reaching the bounded per-run limit.
     */
    LOG_TRUNCATED(
            "AN0799",
            Severity.WARNING,
            "worker log output was truncated",
            "worker log output exceeded {limit} characters; the rest was dropped");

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
     * @param template the message pattern bound by isolation outcomes
     * @throws NullPointerException if an argument is {@code null}
     */
    IsolationCodes(@NotNull final String id,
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
