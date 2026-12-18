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

package de.splatgames.aether.nodes.emit;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Declares diagnostics produced by generated-source emission, literal spelling and source-map export.
 *
 * <p>Constants are immutable and thread-safe. Additional emit diagnostics may be added in later releases, so a switch
 * over the enum requires a {@code default} branch when it must remain source-compatible.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum EmitCodes implements DiagnosticCode {

    /**
     * Reports a value without a spelling in a textual target.
     *
     * @see de.splatgames.aether.nodes.emit.literal.LiteralDiagnostics#unrepresentable
     */
    UNREPRESENTABLE_LITERAL(
            "AN0700",
            Severity.ERROR,
            "generated text cannot represent a value",
            "generated {target} text cannot represent {detail}"),

    /**
     * Reports a string whose modified UTF-8 payload exceeds the class-file limit.
     *
     * @see de.splatgames.aether.nodes.emit.literal.LiteralDiagnostics#constantTooLarge
     */
    STRING_CONSTANT_TOO_LARGE(
            "AN0701",
            Severity.ERROR,
            "string constant exceeds the class-file limit",
            "string constant needs {bytes} modified UTF-8 bytes; the class-file limit is 65535"),

    /**
     * Reports mappings that a source-map export dropped because their span has no resolvable source location.
     */
    MAPPINGS_OMITTED(
            "AN0702",
            Severity.WARNING,
            "mappings without a source location were omitted",
            "{mappings} without a source location omitted from {file}");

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
     * @param template the message pattern bound by an export result
     * @throws NullPointerException if an argument is {@code null}
     */
    EmitCodes(@NotNull final String id, @NotNull final Severity severity, @NotNull final String summary,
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
