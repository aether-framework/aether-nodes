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

package de.splatgames.aether.nodes.kit.lines;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.code.LintInfo;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Declares diagnostics produced while logical lines are assembled, classified and decoded.
 *
 * <p>The codes cover continuation problems, configured logical-line limits, malformed line shapes and invalid escapes
 * in quoted values. Further codes may be added in later releases, so a source-compatible switch over the constants
 * needs a {@code default} branch.
 *
 * <h2>Thread safety</h2>
 * Constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LineProblemKind
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum KitLinesCodes implements DiagnosticCode {

    /**
     * Reports a continuation marker that has no following physical line.
     */
    DANGLING_CONTINUATION(
            "AN1000", Severity.WARNING, "line continuation at end of input",
            "line continuation at end of input"),

    /**
     * Reports horizontal whitespace following a recognized continuation marker.
     */
    WHITESPACE_AFTER_MARKER(
            "AN1001", Severity.WARNING, "whitespace after line continuation marker",
            "whitespace after line continuation marker"),

    /**
     * Reports assembled text longer than the configured logical-line length.
     */
    LOGICAL_LINE_TOO_LONG(
            "AN1002", Severity.ERROR, "logical line too long",
            "logical line is longer than {limit} characters"),

    /**
     * Reports a logical line that would contain too many physical pieces.
     */
    TOO_MANY_PIECES(
            "AN1003", Severity.ERROR, "logical line joins too many physical lines",
            "logical line joins more than {limit} physical lines"),

    /**
     * Reports a section header without its closing delimiter.
     */
    UNTERMINATED_SECTION(
            "AN1005", Severity.ERROR, "unterminated section header",
            "unterminated section header"),

    /**
     * Reports non-comment text after a section name.
     */
    TEXT_AFTER_SECTION(
            "AN1006", Severity.ERROR, "unexpected text after section name",
            "unexpected text after section name"),

    /**
     * Reports a closed section header without a name.
     */
    EMPTY_SECTION_NAME(
            "AN1007", Severity.ERROR, "empty section name",
            "empty section name"),

    /**
     * Reports a delimiter without a key before it.
     */
    EMPTY_KEY(
            "AN1008", Severity.ERROR, "missing key",
            "missing key before {delimiter}"),

    /**
     * Reports a key without any configured delimiter.
     */
    BARE_KEY(
            "AN1009", Severity.ERROR, "key without delimiter",
            "{key} has no {delimiter}"),

    /**
     * Reports a continued bare key where a value-bearing head was required.
     */
    CONTINUED_BARE_KEY(
            "AN1010", Severity.ERROR, "continued key without a value",
            "continuation line after {key} without a value"),

    /**
     * Reports a leading value quote without its closing quote.
     */
    UNTERMINATED_QUOTE(
            "AN1011", Severity.ERROR, "unterminated quoted value",
            "unterminated quoted value"),

    /**
     * Reports an invalid escape while a quoted or unquoted value is decoded.
     */
    INVALID_ESCAPE(
            "AN1012", Severity.ERROR, "invalid escape in quoted value",
            "invalid escape sequence {escape}"),

    /**
     * Reports non-blank text that matches no configured line shape.
     */
    UNRECOGNIZED_LINE(
            "AN1013", Severity.ERROR, "unrecognized line",
            "unrecognized line");

    /**
     * Stores the stable framework wire id.
     */
    @NotNull
    private final String id;

    /**
     * Stores the severity before diagnostic policy is applied.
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
     * Creates a diagnostic declaration.
     *
     * @param id the stable framework id
     * @param severity the default severity
     * @param summary the lower-case summary without a trailing period
     * @param template the message pattern bound by a producer
     * @throws NullPointerException if an argument is {@code null}
     */
    KitLinesCodes(@NotNull final String id,
            @NotNull final Severity severity,
            @NotNull final String summary,
            @NotNull final String template
    ) {
        this.id = Objects.requireNonNull(id, "id");
        this.severity = Objects.requireNonNull(severity, "severity");
        this.summary = Objects.requireNonNull(summary, "summary");
        this.template = MessageTemplate.of(Objects.requireNonNull(template, "template"));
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
     * Returns the severity used before diagnostic policy is applied.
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
     * Returns no lint metadata because line warnings are opt-in strategy outcomes, not configurable lints.
     *
     * @return always {@code null}
     */
    @Nullable
    @Override
    public LintInfo lint() {
        return null;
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
