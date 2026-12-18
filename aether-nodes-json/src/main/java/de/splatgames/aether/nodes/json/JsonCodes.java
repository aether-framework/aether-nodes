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

package de.splatgames.aether.nodes.json;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Declares diagnostics produced while reading JSON text.
 *
 * <p>Constants are immutable and thread-safe. Additional JSON diagnostics may be added in later releases, so a switch
 * over the enum requires a {@code default} branch when it must remain source-compatible.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum JsonCodes implements DiagnosticCode {

    /**
     * Reports a character that cannot continue the JSON grammar.
     */
    UNEXPECTED_CHARACTER(
            "AN0920",
            Severity.ERROR,
            "unexpected character in JSON",
            "unexpected character {character} in JSON, expected {expected}"),

    /**
     * Reports input that ends before the current JSON construct is complete.
     */
    UNEXPECTED_END(
            "AN0921",
            Severity.ERROR,
            "unexpected end of JSON input",
            "unexpected end of JSON input, expected {expected}"),

    /**
     * Reports a backslash escape not admitted by JSON strings.
     *
     * <p>The sequence argument preserves the source characters verbatim, including a non-printable character following
     * the backslash.
     */
    INVALID_ESCAPE(
            "AN0922",
            Severity.ERROR,
            "invalid escape sequence in a JSON string",
            "invalid escape sequence {sequence} in JSON string"),

    /**
     * Reports a raw control character inside a JSON string.
     */
    CONTROL_CHARACTER(
            "AN0923",
            Severity.ERROR,
            "unescaped control character in a JSON string",
            "unescaped control character {codePoint} in JSON string"),

    /**
     * Reports a repeated decoded member name under the rejecting policy.
     */
    DUPLICATE_NAME(
            "AN0924",
            Severity.ERROR,
            "duplicate member name in a JSON object",
            "duplicate member name {name} in JSON object"),

    /**
     * Reports text that does not match the exact JSON number grammar.
     */
    INVALID_NUMBER(
            "AN0925",
            Severity.ERROR,
            "invalid JSON number",
            "invalid JSON number {lexeme}: {reason}"),

    /**
     * Reports a container that would exceed the configured nesting depth.
     */
    DEPTH_LIMIT(
            "AN0926",
            Severity.ERROR,
            "JSON nesting exceeds the limit",
            "JSON nesting exceeds the limit of {limit}"),

    /**
     * Reports text or number input longer than its configured bound.
     */
    LENGTH_LIMIT(
            "AN0927",
            Severity.ERROR,
            "JSON input exceeds a length limit",
            "JSON {part} exceeds the limit of {limit} characters"),

    /**
     * Reports non-whitespace content after a complete top-level value.
     */
    TRAILING_CONTENT(
            "AN0928",
            Severity.ERROR,
            "unexpected content after the JSON value",
            "unexpected content after the JSON value"),

    /**
     * Reports bytes rejected by strict UTF-8 decoding.
     */
    MALFORMED_UTF8(
            "AN0929",
            Severity.ERROR,
            "malformed UTF-8 in JSON input",
            "malformed UTF-8 in JSON input at byte {byteOffset}");

    /**
     * Stores the stable framework wire id.
     */
    @NotNull
    private final String id;

    /**
     * Stores the default error severity.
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
     * @param template the message pattern bound by the reader
     * @throws NullPointerException if an argument is {@code null}
     */
    JsonCodes(@NotNull final String id,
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
     * Returns the default severity of the declaring diagnostic.
     *
     * @return {@link Severity#ERROR}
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
