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

package de.splatgames.aether.nodes.json.rpc;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Declares diagnostics produced by JSON-RPC message decoding and framed transports.
 *
 * <p>Constants are immutable and thread-safe. Additional JSON-RPC diagnostics may be added in later releases, so a
 * switch over the enum requires a {@code default} branch when it must remain source-compatible.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum RpcCodes implements DiagnosticCode {

    /**
     * Reports framing bytes that cannot be interpreted or resynchronized.
     */
    MALFORMED_FRAME(
            "AN0940",
            Severity.ERROR,
            "malformed message frame",
            "malformed message frame: {reason}"),

    /**
     * Reports a complete content-length header section without the required length.
     */
    MISSING_CONTENT_LENGTH(
            "AN0941",
            Severity.ERROR,
            "message header has no Content-Length",
            "message header has no Content-Length"),

    /**
     * Reports a complete frame discarded because its payload exceeds the configured bound.
     */
    MESSAGE_TOO_LARGE(
            "AN0942",
            Severity.ERROR,
            "message exceeds the size limit",
            "message of {size} bytes exceeds the limit of {limit} bytes"),

    /**
     * Reports a complete frame discarded because it declares a non-UTF-8 character set.
     */
    UNSUPPORTED_CHARSET(
            "AN0943",
            Severity.ERROR,
            "unsupported message charset",
            "unsupported message charset {charset}"),

    /**
     * Reports a parsed JSON value that does not satisfy the JSON-RPC 2.0 message shape.
     */
    INVALID_MESSAGE(
            "AN0944",
            Severity.WARNING,
            "invalid JSON-RPC message",
            "invalid JSON-RPC message: {reason}"),

    /**
     * Reports a response whose id does not identify a pending outgoing request.
     */
    UNKNOWN_RESPONSE_ID(
            "AN0945",
            Severity.WARNING,
            "response for an unknown request id",
            "response for unknown request id {id}"),

    /**
     * Reports a peer that did not answer a heartbeat within its configured timeout.
     */
    HEARTBEAT_TIMEOUT(
            "AN0946",
            Severity.ERROR,
            "peer did not answer a heartbeat",
            "peer did not answer a heartbeat within {timeout}"),

    /**
     * Reports outgoing requests abandoned when an endpoint terminates.
     */
    PENDING_REQUESTS_ABANDONED(
            "AN0947",
            Severity.WARNING,
            "connection closed with pending requests",
            "connection closed with {count}"),

    /**
     * Reports a handler, filter, mapper, or asynchronous task failure.
     */
    HANDLER_FAILED(
            "AN0948",
            Severity.BUG,
            "request handler failed",
            "handler for {method} failed: {exception}"),

    /**
     * Reports reuse of a request id that is still being processed.
     */
    DUPLICATE_REQUEST_ID(
            "AN0949",
            Severity.WARNING,
            "duplicate request id",
            "duplicate request id {id}");

    /**
     * Stores the stable framework wire id.
     */
    @NotNull
    private final String id;

    /**
     * Stores the default diagnostic severity.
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
     * @param template the message pattern bound by the decoder or transport
     * @throws NullPointerException if an argument is {@code null}
     */
    RpcCodes(@NotNull final String id,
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
