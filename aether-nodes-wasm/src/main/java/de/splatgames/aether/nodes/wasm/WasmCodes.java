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

package de.splatgames.aether.nodes.wasm;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Declares diagnostics produced by WebAssembly encoding, decoding and validation.
 *
 * <p>Constants are immutable and thread-safe. Additional WebAssembly diagnostics may be added in later releases, so a
 * switch over the enum requires a {@code default} branch when it must remain source-compatible.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum WasmCodes implements DiagnosticCode {

    /**
     * Reports a WebAssembly binary grammar violation.
     */
    MALFORMED_MODULE(
            "AN0750",
            Severity.ERROR,
            "malformed WebAssembly module",
            "malformed module at byte {offset}: {detail}"),

    /**
     * Reports a malformed bounded LEB128 integer.
     */
    MALFORMED_INTEGER(
            "AN0751",
            Severity.ERROR,
            "malformed LEB128 integer",
            "integer at byte {offset} is malformed: {detail}"),

    /**
     * Reports a duplicated or out-of-order non-custom section.
     */
    SECTION_OUT_OF_ORDER(
            "AN0752",
            Severity.ERROR,
            "section out of order or duplicated",
            "{section} section at byte {offset} is out of order or duplicated"),

    /**
     * Reports that a sized binary construct does not match its contents.
     */
    SIZE_MISMATCH(
            "AN0753",
            Severity.ERROR,
            "declared size does not match contents",
            "size of the {construct} at byte {offset} does not match its contents: {detail}"),

    /**
     * Reports that the module ends before a declared construct can be read.
     */
    UNEXPECTED_END(
            "AN0754",
            Severity.ERROR,
            "unexpected end of module",
            "unexpected end of module at byte {offset}: {detail}"),

    /**
     * Reports an encoding that requires a disabled WebAssembly feature.
     */
    FEATURE_REQUIRED(
            "AN0755",
            Severity.ERROR,
            "construct requires a disabled feature",
            "{construct} at byte {offset} requires the {feature} feature"),

    /**
     * Reports invalid instructions or operand typing in a function body.
     */
    INVALID_CODE(
            "AN0756",
            Severity.ERROR,
            "invalid code in a function body",
            "invalid code in function {function} at byte {offset}: {detail}"),

    /**
     * Reports an invalid module-level declaration, type or constant expression.
     */
    INVALID_MODULE(
            "AN0757",
            Severity.ERROR,
            "invalid WebAssembly module",
            "invalid module at byte {offset}: {detail}"),

    /**
     * Warns that a malformed, repeated or oversized name section was ignored.
     */
    NAME_SECTION_IGNORED(
            "AN0758",
            Severity.WARNING,
            "name section ignored",
            "name section at byte {offset} was ignored: {detail}"),

    /**
     * Warns that a {@code producers}, {@code sourceMappingURL} or {@code build_id} section was ignored.
     */
    CUSTOM_SECTION_UNDECODABLE(
            "AN0759",
            Severity.WARNING,
            "custom section could not be decoded",
            "custom section {name} at byte {offset} could not be decoded: {detail}"),

    /**
     * Warns that a module exceeds an implementation limit of the WebAssembly JavaScript interface.
     */
    WEB_LIMIT_EXCEEDED(
            "AN0760",
            Severity.WARNING,
            "module exceeds a web engine implementation limit",
            "module exceeds the web engine limit for {limit}: {actual} > {maximum}"),

    /**
     * Reports a web engine implementation limit violation when limits are enforced as errors.
     */
    WEB_LIMIT_EXCEEDED_ERROR(
            "AN0761",
            Severity.ERROR,
            "module exceeds a web engine implementation limit enforced as an error",
            "module exceeds the web engine limit for {limit}: {actual} > {maximum}"),

    /**
     * Reports that a configured decoder resource limit was exceeded.
     */
    DECODE_LIMIT_EXCEEDED(
            "AN0762",
            Severity.ERROR,
            "decoder limit exceeded",
            "decoding stopped at byte {offset}: the {limit} ({actual}) exceeds the configured limit of {maximum}"),

    /**
     * Reports an obsolete exception-handling opcode that is outside WebAssembly 3.0.
     */
    LEGACY_EXCEPTION_OPCODE(
            "AN0763",
            Severity.ERROR,
            "legacy exception-handling opcode",
            "legacy exception-handling opcode {opcode} at byte {offset} is not part of WebAssembly 3.0"),

    /**
     * Reports that validation stopped at a hard resource bound.
     */
    VALIDATION_LIMIT_EXCEEDED(
            "AN0764",
            Severity.ERROR,
            "validator limit exceeded",
            "validation stopped at byte {offset}: the {limit} ({actual}) exceeds the limit of {maximum}");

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
     * @param template the message pattern bound by a diagnostic
     * @throws NullPointerException if an argument is {@code null}
     */
    WasmCodes(@NotNull final String id, @NotNull final Severity severity, @NotNull final String summary,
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
