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

package de.splatgames.aether.nodes.runtime;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Declares diagnostics produced by guest evaluation and runtime capabilities.
 *
 * <p>The constants occupy {@code AN0650}-{@code AN0663} within the runtime diagnostic allocation. Constants are
 * immutable and thread-safe. Additional runtime diagnostics may be added in later releases, so a switch
 * over the enum requires a {@code default} branch when it must remain source-compatible.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum RuntimeCodes implements DiagnosticCode {

    /**
     * Reports exhaustion of the evaluation's step pool.
     */
    STEP_LIMIT_EXCEEDED(
            "AN0650", Severity.ERROR, "an evaluation exceeded its step limit",
            "evaluation exceeded the step limit of {limit}"),

    /**
     * Reports a rejected call at the configured shadow-stack depth.
     */
    CALL_DEPTH_EXCEEDED(
            "AN0651", Severity.ERROR, "an evaluation exceeded its call depth limit",
            "evaluation exceeded the call depth limit of {limit}"),

    /**
     * Reports exhaustion of the evaluating thread's native stack.
     */
    NATIVE_STACK_EXHAUSTED(
            "AN0652", Severity.ERROR, "an evaluation exhausted the native stack",
            "evaluation exhausted the native stack at call depth {depth}"),

    /**
     * Reports a rejected language-defined allocation charge.
     */
    ALLOCATION_LIMIT_EXCEEDED(
            "AN0653", Severity.ERROR, "an evaluation exceeded its allocation limit",
            "evaluation exceeded the allocation limit of {limit} units (requested {requested})"),

    /**
     * Reports that measured heap allocation crossed the experimental guard.
     */
    HEAP_GUARD_EXCEEDED(
            "AN0654", Severity.ERROR, "an evaluation exceeded its heap allocation guard",
            "evaluation exceeded the heap allocation guard of {limit} bytes"),

    /**
     * Reports a rejected output-character charge.
     */
    OUTPUT_LIMIT_EXCEEDED(
            "AN0655", Severity.ERROR, "an evaluation exceeded its output limit",
            "evaluation exceeded the output limit of {limit} characters"),

    /**
     * Reports observation of the effective elapsed-time deadline.
     */
    DEADLINE_EXCEEDED(
            "AN0656", Severity.ERROR, "an evaluation exceeded its deadline",
            "evaluation exceeded its deadline of {limit} ms"),

    /**
     * Reports explicit, linked or interrupt-based cancellation.
     */
    EVALUATION_CANCELLED(
            "AN0657", Severity.ERROR, "an evaluation was cancelled", "evaluation was cancelled"),

    /**
     * Reports a guest value that transitively requires itself.
     */
    EVALUATION_CYCLE(
            "AN0658", Severity.ERROR, "an evaluation depends on its own result",
            "cyclic evaluation of {description}"),

    /**
     * Reports an operation for which the evaluation lacks host authority.
     */
    CAPABILITY_DENIED(
            "AN0659", Severity.ERROR, "a capability was not granted to an evaluation",
            "capability {capability} was not granted to this evaluation"),

    /**
     * Reports an exception that escaped evaluation code unexpectedly.
     */
    EVALUATION_THREW(
            "AN0660", Severity.BUG, "evaluation code threw an unexpected exception",
            "evaluation code threw {type}: {message}"),

    /**
     * Reports evaluation code that did not stop within its grace period.
     */
    EVALUATION_UNRESPONSIVE(
            "AN0661", Severity.BUG, "an evaluation did not stop after being stopped",
            "evaluation did not stop within {grace} ms after {reason}; its thread was abandoned"),

    /**
     * Reports that measured heap allocation cannot be enforced for an evaluation.
     */
    HEAP_GUARD_UNAVAILABLE(
            "AN0662", Severity.WARNING, "the heap allocation guard cannot be enforced",
            "the heap allocation guard is unavailable ({reason}); only allocation units are enforced"),

    /**
     * Reports guest code that caught an abort and continued evaluation.
     */
    ABORT_INTERCEPTED(
            "AN0663", Severity.BUG, "guest code continued after an evaluation abort",
            "guest code intercepted an evaluation abort and continued");

    /**
     * Stable framework wire id.
     */
    @NotNull
    private final String id;

    /**
     * Default diagnostic severity.
     */
    @NotNull
    private final Severity severity;

    /**
     * Stable short English condition summary.
     */
    @NotNull
    private final String summary;

    /**
     * Parsed reusable message template.
     */
    @NotNull
    private final MessageTemplate template;

    /**
     * Creates one immutable framework code declaration.
     *
     * @param id the stable framework id
     * @param severity the default severity
     * @param summary the lower-case summary without a trailing period
     * @param template the message pattern bound by the runtime
     * @throws NullPointerException if an argument is {@code null}
     */
    RuntimeCodes(@NotNull final String id,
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
     * Returns the default diagnostic severity.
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
