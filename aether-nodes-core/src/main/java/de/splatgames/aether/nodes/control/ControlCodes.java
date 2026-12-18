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

package de.splatgames.aether.nodes.control;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Declares diagnostics produced when cooperative work exhausts a resource budget.
 *
 * <p>Each code identifies one {@link BudgetDimension}. {@link #arguments(BudgetExceededException)} supplies the
 * canonical template arguments so all boundaries render limits and optional operation labels consistently. A blank
 * label is preserved by {@link AbortReason.LimitExceeded} but omitted from diagnostic text.
 *
 * <p>Ids are permanent API and are never renumbered or reused. Additional control diagnostics may be added in later
 * releases, so a switch over the enum requires a {@code default} branch when it must remain source-compatible.
 *
 * <h2>Thread safety</h2>
 * Constants are immutable and thread-safe. Argument construction uses only exception values and shared immutable
 * metadata.
 *
 * <h2>Performance</h2>
 * Accessors and dimension lookup take constant time. Argument construction allocates one unmodifiable two-element
 * list and two immutable argument values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Outcome#capture(de.splatgames.aether.nodes.diagnostic.report.Diagnostics, java.util.function.Supplier)
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum ControlCodes implements DiagnosticCode {

    /**
     * Reports exhaustion of a budget's work-step allowance.
     */
    STEP_LIMIT_EXCEEDED(
            "AN0600",
            Severity.ERROR,
            "the step limit of a work budget was exceeded",
            "step limit of {limit} exceeded{label}"),

    /**
     * Reports exhaustion of a budget's active nesting allowance.
     */
    DEPTH_LIMIT_EXCEEDED(
            "AN0601",
            Severity.ERROR,
            "the nesting depth limit of a work budget was exceeded",
            "nesting depth limit of {limit} exceeded{label}"),

    /**
     * Reports exhaustion of a budget's language-defined size allowance.
     */
    SIZE_LIMIT_EXCEEDED(
            "AN0602",
            Severity.ERROR,
            "the size limit of a work budget was exceeded",
            "size limit of {limit} units exceeded{label}"),

    /**
     * Reports expiration of a budget's wall-clock timeout.
     */
    TIME_LIMIT_EXCEEDED(
            "AN0603",
            Severity.ERROR,
            "the time limit of a work budget was exceeded",
            "time limit of {limit} ms exceeded{label}");

    /**
     * Stable framework wire id.
     */
    @NotNull
    private final String id;

    /**
     * Declared default severity.
     */
    @NotNull
    private final Severity severity;

    /**
     * Stable short English condition summary.
     */
    @NotNull
    private final String summary;

    /**
     * Parsed reusable message shape.
     */
    @NotNull
    private final MessageTemplate template;

    /**
     * Creates one immutable control-code declaration.
     *
     * @param id the stable framework id
     * @param severity the declared severity
     * @param summary the lower-case summary without a trailing period
     * @param template the message pattern bound by budget-abort producers
     * @throws NullPointerException if an argument is {@code null}
     */
    ControlCodes(@NotNull final String id, @NotNull final Severity severity, @NotNull final String summary,
                 @NotNull final String template) {
        this.id = Objects.requireNonNull(id, "id");
        this.severity = Objects.requireNonNull(severity, "severity");
        this.summary = Objects.requireNonNull(summary, "summary");
        this.template = MessageTemplate.of(Objects.requireNonNull(template, "template"));
    }

    /**
     * Returns the permanent framework wire id.
     *
     * @return an id from {@code AN0600} through {@code AN0603}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String id() {
        return this.id;
    }

    /**
     * Returns the shared framework code space.
     *
     * @return {@link CodeSpace#FRAMEWORK}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public CodeSpace space() {
        return CodeSpace.FRAMEWORK;
    }

    /**
     * Returns the severity used for budget exhaustion.
     *
     * @return {@link Severity#ERROR}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public Severity defaultSeverity() {
        return this.severity;
    }

    /**
     * Returns the stable short English condition summary.
     *
     * @return a non-blank lower-case summary without a trailing period
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String summary() {
        return this.summary;
    }

    /**
     * Returns the structured message template for the exhausted dimension.
     *
     * @return the reusable template with {@code limit} and {@code label} placeholders
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public MessageTemplate template() {
        return this.template;
    }

    /**
     * Returns the wire id for logs and debugger views.
     *
     * @return the same value as {@link #id()}
     */
    @NotNull
    @Override
    public String toString() {
        return this.id;
    }

    /**
     * Selects the diagnostic code for an exhausted budget dimension.
     *
     * @param dimension the exhausted resource dimension
     * @return the code dedicated to {@code dimension}
     * @throws NullPointerException if {@code dimension} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static ControlCodes of(@NotNull final BudgetDimension dimension) {
        Objects.requireNonNull(dimension, "dimension");
        return switch (dimension) {
            case STEPS -> STEP_LIMIT_EXCEEDED;
            case DEPTH -> DEPTH_LIMIT_EXCEEDED;
            case SIZE -> SIZE_LIMIT_EXCEEDED;
            case TIME -> TIME_LIMIT_EXCEEDED;
        };
    }

    /**
     * Creates the canonical message arguments for a budget-exhaustion diagnostic.
     *
     * <p>The result always contains {@code limit} first and {@code label} second. The limit is rendered as a
     * locale-independent decimal integer. A null, empty or whitespace-only label contributes an empty suffix;
     * otherwise the suffix is {@code " in "} followed by the unchanged label. Every call returns an independent
     * unmodifiable list.
     *
     * @param exception the budget exhaustion carrying the configured limit and optional operation label
     * @return a new two-element unmodifiable argument list
     * @throws NullPointerException if {@code exception} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static @Unmodifiable List<Arg> arguments(@NotNull final BudgetExceededException exception) {
        Objects.requireNonNull(exception, "exception");
        final String label = exception.label();
        final String suffix = label == null || label.isBlank() ? "" : " in " + label;
        return List.of(Arg.number("limit", exception.limit()), Arg.text("label", suffix));
    }
}
