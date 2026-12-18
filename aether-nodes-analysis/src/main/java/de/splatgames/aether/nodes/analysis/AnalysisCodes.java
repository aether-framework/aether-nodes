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

package de.splatgames.aether.nodes.analysis;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Declares framework diagnostics produced by semantic-analysis tools.
 *
 * <p>The allocated range covers numbers 520 to 549 of the framework code space. Constants are immutable and
 * thread-safe. Additional analysis diagnostics may be added in later releases, so a switch over the enum requires a
 * {@code default} branch when it must remain source-compatible.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum AnalysisCodes implements DiagnosticCode {

    /**
     * Reports a name declared more than once in one scope.
     */
    DUPLICATE_DEFINITION(
            "AN0520",
            Severity.ERROR,
            "a name is defined multiple times",
            "the name {name} is defined multiple times"),

    /**
     * Reports a name that cannot be resolved in its namespace.
     */
    NAME_NOT_FOUND(
            "AN0521",
            Severity.ERROR,
            "a name cannot be found",
            "cannot find {namespace} {name} in this scope"),

    /**
     * Reports a name with multiple equally preferred candidates.
     */
    AMBIGUOUS_NAME(
            "AN0522",
            Severity.ERROR,
            "a name is ambiguous",
            "{name} is ambiguous"),

    /**
     * Reports a matching declaration denied by visibility rules.
     */
    INACCESSIBLE_NAME(
            "AN0523",
            Severity.ERROR,
            "a name is not accessible",
            "{namespace} {name} is not accessible here: {reason}"),

    /**
     * Reports a deferred edge whose target cannot be resolved.
     */
    UNRESOLVED_EDGE_TARGET(
            "AN0524",
            Severity.ERROR,
            "an edge target cannot be resolved",
            "cannot resolve the target of this {label}"),

    /**
     * Reports a deferred edge whose target changes against the final graph.
     */
    UNSTABLE_EDGE_TARGET(
            "AN0525",
            Severity.ERROR,
            "an edge target depends on resolution order",
            "the target of this {label} depends on resolution order"),

    /**
     * Reports a deferred-edge fixpoint stopped by its iteration limit.
     */
    RESOLUTION_NOT_CONVERGED(
            "AN0526",
            Severity.ERROR,
            "name resolution did not converge",
            "name resolution did not converge after {iterations} iterations"),

    /**
     * Reports structurally incompatible expected and found types.
     */
    TYPE_MISMATCH(
            "AN0540",
            Severity.ERROR,
            "types do not match",
            "mismatched types: expected {expected}, found {found}"),

    /**
     * Reports a binding that would make an inference variable contain itself.
     */
    INFINITE_TYPE(
            "AN0541",
            Severity.ERROR,
            "a type would contain itself",
            "cannot construct the infinite type {variable} = {type}"),

    /**
     * Reports a type-checking operation that exhausted its node limit.
     */
    TYPE_TOO_LARGE(
            "AN0542",
            Severity.ERROR,
            "a type is too large to check",
            "type is too large to check (more than {limit} nodes)");

    /**
     * Stable framework wire id.
     */
    @NotNull
    private final String id;

    /**
     * Default severity used by diagnostic conversion.
     */
    @NotNull
    private final Severity severity;

    /**
     * Short English condition summary.
     */
    @NotNull
    private final String summary;

    /**
     * Parsed reusable diagnostic message shape.
     */
    @NotNull
    private final MessageTemplate template;

    /**
     * Creates one immutable framework code declaration.
     *
     * @param id the stable framework id
     * @param severity the default severity
     * @param summary the lower-case summary without a trailing period
     * @param template the message pattern bound by an analysis result
     * @throws NullPointerException if an argument is {@code null}
     */
    AnalysisCodes(@NotNull final String id, @NotNull final Severity severity, @NotNull final String summary,
                  @NotNull final String template) {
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
     * @return the reusable non-null template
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
