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

package de.splatgames.aether.nodes.format;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Declares diagnostics produced by formatter verification and syntax-error policies.
 *
 * <p>Constants are immutable and thread-safe. Additional format diagnostics may be added in later releases, so a switch
 * over the enum requires a {@code default} branch when it must remain source-compatible. Other identifiers in the
 * format code range are not declared by this version.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum FormatCodes implements DiagnosticCode {

    /**
     * Reports a placed comment absent from at least one possible document layout.
     *
     * <p>{@link de.splatgames.aether.nodes.format.comment.CommentMap#verifyEmitted(Doc)} binds {@code excerpt} as an
     * {@code Arg.code} value.
     */
    COMMENT_DROPPED(
            "AN0901",
            Severity.BUG,
            "formatter dropped a comment",
            "formatter dropped comment {excerpt}"),

    /**
     * Reports a placed comment emitted more than once in at least one possible document layout.
     *
     * <p>{@link de.splatgames.aether.nodes.format.comment.CommentMap#verifyEmitted(Doc)} binds {@code excerpt} as an
     * {@code Arg.code} value and {@code count} as an {@code Arg.number} value.
     */
    COMMENT_DUPLICATED(
            "AN0902",
            Severity.BUG,
            "formatter emitted a comment more than once",
            "formatter emitted comment {excerpt} {count} times"),

    /**
     * Reports syntax-error regions retained without reformatting.
     *
     * <p>{@link de.splatgames.aether.nodes.format.cst.Formatter#format(
     * de.splatgames.aether.nodes.syntax.SyntaxTree)} binds {@code regions} as an {@code Arg.count} value.
     */
    VERBATIM_ERRORS(
            "AN0903",
            Severity.INFO,
            "formatting kept regions with syntax errors unchanged",
            "formatting kept {regions} with syntax errors unchanged"),

    /**
     * Reports output that changes when formatted a second time.
     *
     * <p>{@link de.splatgames.aether.nodes.format.cst.Formatter#format(
     * de.splatgames.aether.nodes.syntax.SyntaxTree)} binds {@code line} as an {@code Arg.number} value.
     */
    NOT_IDEMPOTENT(
            "AN0904",
            Severity.BUG,
            "formatter output is not stable",
            "formatter output is not stable: formatting it again changes line {line}"),

    /**
     * Reports output whose reparsed token sequence differs from the input tree.
     *
     * <p>{@link de.splatgames.aether.nodes.format.cst.Formatter#format(
     * de.splatgames.aether.nodes.syntax.SyntaxTree)} binds {@code offset} as an {@code Arg.number} value and
     * {@code expected} and {@code found} as {@code Arg.text} values.
     */
    TOKENS_CHANGED(
            "AN0905",
            Severity.BUG,
            "formatter changed the token sequence",
            "formatter changed the tokens at offset {offset}: expected {expected}, found {found}"),

    /**
     * Reports a file left unchanged because its tree contains syntax-error kinds.
     *
     * <p>{@link de.splatgames.aether.nodes.format.cst.Formatter#format(
     * de.splatgames.aether.nodes.syntax.SyntaxTree)} binds no message arguments.
     */
    SKIPPED_ERRORS(
            "AN0906",
            Severity.WARNING,
            "file was not formatted because of syntax errors",
            "file was not formatted because it contains syntax errors");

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
     * @param template the message pattern bound by the producing formatter operation
     * @throws NullPointerException if an argument is {@code null}
     */
    FormatCodes(@NotNull final String id, @NotNull final Severity severity, @NotNull final String summary,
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
