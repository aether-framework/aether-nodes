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

package de.splatgames.aether.nodes.syntax;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Declares diagnostics produced by lossless syntax-tree verification.
 *
 * <p>Constants are immutable and thread-safe. Additional syntax diagnostics may be added in later releases, so a
 * switch over the enum requires a {@code default} branch when it must remain source-compatible.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SyntaxVerifier
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum SyntaxCodes implements DiagnosticCode {

    /**
     * Reports tree text that does not reproduce the expected text.
     */
    LOSSLESS_MISMATCH(
            "AN0301",
            Severity.BUG,
            "tree text differs from the source text",
            "tree text differs from the source text at offset {offset}: expected {expected}, found {found}"),

    /**
     * Reports a tree token whose semantic range differs from the raw-token buffer.
     */
    TOKEN_BOUNDARY_MISMATCH(
            "AN0302",
            Severity.BUG,
            "token boundary differs from the token buffer",
            "token {index} ({kind}) spans {treeRange} in the tree but {bufferRange} in the token buffer"),

    /**
     * Reports an edited tree that differs structurally from a fresh parse of its own text.
     */
    REPARSE_MISMATCH(
            "AN0303",
            Severity.ERROR,
            "edited tree differs from a fresh parse",
            "edited tree differs from a fresh parse at {path}: expected {expected}, found {found}"),

    /**
     * Reports a token or trivia boundary between the halves of a surrogate pair.
     */
    SPLIT_SURROGATE(
            "AN0304",
            Severity.BUG,
            "token boundary splits a surrogate pair",
            "token boundary at offset {offset} splits a surrogate pair");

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
     * Parsed reusable message shape.
     */
    @NotNull
    private final MessageTemplate template;

    /**
     * Creates one immutable framework code declaration.
     *
     * @param id the stable framework id
     * @param severity the default severity
     * @param summary the lower-case summary without a trailing period
     * @param template the message pattern bound by the producer
     * @throws NullPointerException if an argument is {@code null}
     */
    SyntaxCodes(@NotNull final String id,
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
     * @return an id from {@code AN0301} through {@code AN0304}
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
     * Returns the severity used by default for the condition.
     *
     * @return the declared severity
     */
    @NotNull
    @Override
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
    public String summary() {
        return this.summary;
    }

    /**
     * Returns the parsed template used by syntax verification.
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
