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

package de.splatgames.aether.nodes.kit.config;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.code.LintInfo;
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Declares diagnostics produced while resolving and validating configuration.
 *
 * <p>The codes cover incompatible candidate values, scalar/table shape conflicts, invalid append operations, cycles and
 * excessive nesting of deferred evaluation, resolution limits, unsupported merge operations, redundant definitions,
 * and schema violations.
 * Further codes may be added in later releases, so a source-compatible switch over the constants needs a
 * {@code default} branch.
 *
 * <p>Constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LayeredConfig
 * @see de.splatgames.aether.nodes.kit.config.schema.ConfigSchema
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum KitConfigCodes implements DiagnosticCode {

    /**
     * Reports candidate values that a merge strategy cannot reconcile.
     */
    CONFLICTING_VALUES(
            "AN1020", Severity.ERROR, "conflicting values",
            "conflicting values for {path}"),

    /**
     * Reports one normalized path used both as a scalar leaf and as a table.
     */
    VALUE_AND_TABLE(
            "AN1021", Severity.ERROR, "path used as a value and as a table",
            "{path} is set both as a value and as a table"),

    /**
     * Reports an append whose current or contributed value cannot form a list.
     */
    CANNOT_APPEND(
            "AN1022", Severity.ERROR, "value cannot be appended",
            "cannot append to {path}: {reason}"),

    /**
     * Reports a deferred value whose evaluation depends on itself.
     */
    EVALUATION_CYCLE(
            "AN1023", Severity.ERROR, "cycle between deferred values",
            "cycle while evaluating {path}"),

    /**
     * Reports deferred evaluations nested beyond the configured force-depth limit.
     */
    EVALUATION_TOO_DEEP(
            "AN1024", Severity.ERROR, "deferred evaluation nested too deeply",
            "evaluating {path} needs more than {limit} nested evaluations"),

    /**
     * Reports definitions omitted because the configured count limit was reached.
     */
    TOO_MANY_DEFINITIONS(
            "AN1025", Severity.ERROR, "too many configuration definitions",
            "configuration has more than {limit} definitions"),

    /**
     * Reports a path or leaf value whose nesting exceeds its configured limit.
     */
    NESTED_TOO_DEEPLY(
            "AN1026", Severity.ERROR, "configuration nested too deeply",
            "{path} is nested deeper than {limit} levels"),

    /**
     * Reports accumulated list elements omitted after the configured limit.
     */
    TOO_MANY_LIST_ELEMENTS(
            "AN1027", Severity.ERROR, "too many list elements",
            "{path} has more than {limit} list elements"),

    /**
     * Reports a definition operation unsupported by the selected merge strategy.
     */
    UNSUPPORTED_OPERATION(
            "AN1028", Severity.ERROR, "operation not supported by the merge strategy",
            "merge strategy {strategy} does not support {operation} at {path}"),

    /**
     * Reports a set definition that repeats the effective current value.
     */
    REDUNDANT_DEFINITION(
            "AN1029", Severity.WARNING, "definition repeats the current value",
            "{path} is set to the value it already has",
            new LintInfo("redundant-definition", LintLevel.ALLOW, null)),

    /**
     * Reports a configuration key that no applicable table schema describes.
     */
    UNKNOWN_KEY(
            "AN1040", Severity.WARNING, "unknown configuration key",
            "unknown key {key} in {table}",
            new LintInfo("unknown-config-key", LintLevel.DENY, null)),

    /**
     * Reports a required key that is absent from a table instance.
     */
    MISSING_REQUIRED_KEY(
            "AN1041", Severity.ERROR, "missing required configuration key",
            "missing required key {path}"),

    /**
     * Reports a known value whose kind does not satisfy its declared schema type.
     */
    TYPE_MISMATCH(
            "AN1042", Severity.ERROR, "value has the wrong type",
            "{path} expects {expected}, found {found}"),

    /**
     * Reports an integer outside the inclusive range accepted by its schema type.
     */
    OUT_OF_RANGE(
            "AN1043", Severity.ERROR, "integer outside the allowed range",
            "{path} is {value}, outside the range {min}..{max}"),

    /**
     * Reports a string outside the finite choices accepted by its schema type.
     */
    NOT_A_CHOICE(
            "AN1044", Severity.ERROR, "value is not an allowed choice",
            "{path} must be one of {choices}"),

    /**
     * Reports an unavailable value that schema validation accepted without checking.
     */
    UNKNOWN_VALUE_NOT_VALIDATED(
            "AN1045", Severity.INFO, "unknown value not validated",
            "{path} has an unknown value that was not validated"),

    /**
     * Reports use of a schema key declared as deprecated.
     */
    DEPRECATED_KEY(
            "AN1046", Severity.WARNING, "deprecated configuration key",
            "{path} is deprecated",
            new LintInfo("deprecated-config-key", LintLevel.WARN, null)),

    /**
     * Reports a list whose element count falls outside its inclusive schema range.
     */
    LIST_SIZE(
            "AN1047", Severity.ERROR, "list has the wrong number of elements",
            "{path} has {count} elements, expected {min}..{max}");

    /**
     * Stores the stable framework wire id.
     */
    @NotNull
    private final String id;

    /**
     * Stores the severity before lint policy is applied.
     */
    @NotNull
    private final Severity severity;

    /**
     * Stores the concise lower-case condition summary.
     */
    @NotNull
    private final String summary;

    /**
     * Stores the parsed reusable diagnostic message shape.
     */
    @NotNull
    private final MessageTemplate template;

    /**
     * Stores optional lint metadata.
     */
    @Nullable
    private final LintInfo lint;

    /**
     * Creates a non-lint diagnostic declaration.
     *
     * @param id the stable framework id
     * @param severity the default severity
     * @param summary the lower-case summary without a trailing period
     * @param template the message pattern bound by a producer
     * @throws NullPointerException if an argument is {@code null}
     */
    KitConfigCodes(@NotNull final String id,
            @NotNull final Severity severity,
            @NotNull final String summary,
            @NotNull final String template
    ) {
        this(id, severity, summary, template, null);
    }

    /**
     * Creates a diagnostic declaration with optional lint metadata.
     *
     * @param id the stable framework id
     * @param severity the default severity
     * @param summary the lower-case summary without a trailing period
     * @param template the message pattern bound by a producer
     * @param lint the lint metadata, or {@code null}
     * @throws NullPointerException if a required argument is {@code null}
     */
    KitConfigCodes(@NotNull final String id,
            @NotNull final Severity severity,
            @NotNull final String summary,
            @NotNull final String template,
            @Nullable final LintInfo lint
    ) {
        this.id = Objects.requireNonNull(id, "id");
        this.severity = Objects.requireNonNull(severity, "severity");
        this.summary = Objects.requireNonNull(summary, "summary");
        this.template = MessageTemplate.of(Objects.requireNonNull(template, "template"));
        this.lint = lint;
    }

    /**
     * Returns the stable framework wire id.
     *
     * @return the declaring constant's stable identifier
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
     * Returns the severity used before policy maps a lint.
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
     * Returns the parsed message template.
     *
     * @return the reusable template
     */
    @NotNull
    @Override
    public MessageTemplate template() {
        return this.template;
    }

    /**
     * Returns lint policy metadata for a configurable warning.
     *
     * @return the lint declaration, or {@code null} for an unconditional diagnostic
     */
    @Nullable
    @Override
    public LintInfo lint() {
        return this.lint;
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
