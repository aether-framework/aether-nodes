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
package de.splatgames.aether.nodes.lsp;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Declares diagnostics produced by the Language Server Protocol layer.
 *
 * <p>Constants are immutable and thread-safe. Additional LSP diagnostics may be added in later releases, so a switch
 * over the enum requires a {@code default} branch when it must remain source-compatible.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum LspCodes implements DiagnosticCode {

    /**
     * Reports a document range whose line lies outside the document or whose endpoints are reversed.
     */
    RANGE_CLAMPED("AN0970", Severity.WARNING, "document change outside the document",
            "change to {uri} has a range outside the document; it was clamped"),

    /**
     * Reports a change or close notification for a document without an open overlay.
     */
    DOCUMENT_NOT_OPEN("AN0971", Severity.WARNING, "change to a document that is not open",
            "change to {uri} ignored because the document is not open"),

    /**
     * Reports a document version that did not increase.
     */
    VERSION_NOT_NEWER("AN0972", Severity.WARNING, "document version did not increase",
            "version {version} of {uri} is not newer than {current}"),

    /**
     * Reports the process associated with a client terminating.
     */
    CLIENT_EXITED("AN0973", Severity.ERROR, "client process exited",
            "client process {pid} exited; the server stops"),

    /**
     * Reports a typed request that exceeded its configured deadline.
     */
    REQUEST_DEADLINE("AN0974", Severity.WARNING, "request exceeded its deadline",
            "request {method} exceeded the deadline of {deadline}"),

    /**
     * Reports an unexpected typed request failure.
     */
    REQUEST_FAILED("AN0975", Severity.BUG, "request handler failed",
            "request {method} failed: {exception}"),

    /**
     * Reports a malformed or unsupported document URI.
     */
    INVALID_URI("AN0976", Severity.WARNING, "invalid document URI",
            "{uri} is not a valid document URI"),

    /**
     * Reports invalid command-line server arguments.
     */
    INVALID_ARGUMENTS("AN0977", Severity.ERROR, "invalid server arguments",
            "invalid server arguments: {reason}");

    /**
     * Stable framework wire id.
     */
    @NotNull
    private final String id;

    /**
     * Default severity.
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
     * @param id stable framework id
     * @param severity default severity
     * @param summary lower-case summary without a trailing period
     * @param template message pattern bound at the report site
     * @throws NullPointerException if an argument is {@code null}
     */
    LspCodes(@NotNull final String id, @NotNull final Severity severity,
             @NotNull final String summary, @NotNull final String template) {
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
     * Returns the default severity.
     *
     * @return the declaring constant's configured severity
     */
    @NotNull
    @Override
    public Severity defaultSeverity() {
        return this.severity;
    }

    /**
     * Returns the stable short condition summary.
     *
     * @return the declaring constant's configured summary
     */
    @NotNull
    @Override
    public String summary() {
        return this.summary;
    }

    /**
     * Returns the parsed report template.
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
