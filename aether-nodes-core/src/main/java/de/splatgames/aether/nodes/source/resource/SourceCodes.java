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

package de.splatgames.aether.nodes.source.resource;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Declares stable framework diagnostics for source loading, source limits and resource access.
 *
 * <h2>Usage</h2>
 * Explanations are packaged with the declaring artifact and can be retrieved through the shared code space:
 * <!-- @formatter:off -->
 * {@snippet lang=java id=explainSourceCode :
 * final String explanation = Objects.requireNonNull(
 *         SourceCodes.CANNOT_READ.space().explanation(SourceCodes.CANNOT_READ));
 * return explanation.lines().findFirst().orElseThrow();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Allocation</h2>
 * Loading uses {@code AN0001}-{@code AN0006}, source limits use {@code AN0010}-{@code AN0015}, and resource access
 * uses {@code AN0020}-{@code AN0025}. Ids are permanent and are never reused. Additional source diagnostics may be
 * added in later releases, so a switch over the enum requires a {@code default} branch when it must remain
 * source-compatible.
 *
 * <h2>Thread safety</h2>
 * Enum constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SourceReports
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum SourceCodes implements DiagnosticCode {

    /**
     * Reports a source that could not be read.
     */
    CANNOT_READ("AN0001", Severity.ERROR, "a source could not be read",
            "cannot read {name}: {reason}"),

    /**
     * Reports source input that exceeds its configured byte or text capacity.
     */
    SOURCE_TOO_LARGE("AN0002", Severity.ERROR, "a source exceeds the configured size limit",
            "{name} is too large: {reason}"),

    /**
     * Reports a malformed byte sequence in the selected charset.
     */
    MALFORMED_INPUT("AN0003", Severity.ERROR, "source bytes are not valid in the selected charset",
            "{name} contains malformed input at byte {offset}: {reason}"),

    /**
     * Reports source bytes that the selected charset cannot map to text.
     */
    UNMAPPABLE_CHARACTER("AN0004", Severity.ERROR,
            "source bytes cannot be mapped to text by the selected charset",
            "{name} contains a character that cannot be decoded at byte {offset}: {reason}"),

    /**
     * Reports malformed bytes replaced during decoding.
     */
    MALFORMED_INPUT_REPLACED("AN0005", Severity.WARNING,
            "malformed source bytes were replaced during decoding",
            "{name} contains malformed {charset} input that was replaced"),

    /**
     * Reports a byte-order mark that contradicts the selected charset.
     */
    UNEXPECTED_BYTE_ORDER_MARK("AN0006", Severity.ERROR,
            "a byte order mark contradicts the selected charset",
            "{name} starts with an unexpected byte order mark: {reason}"),

    /**
     * Reports a source map at its maximum live-unit count.
     */
    TOO_MANY_SOURCE_UNITS("AN0010", Severity.ERROR,
            "the source map holds the maximum number of live units",
            "too many source units (limit {limit})"),

    /**
     * Reports one source unit that exceeds its configured length.
     */
    SOURCE_UNIT_TOO_LONG("AN0011", Severity.ERROR,
            "a source unit exceeds the unit length limit",
            "source unit is too long ({actual} characters, limit {limit})"),

    /**
     * Reports a source lineage whose live text exceeds its configured length.
     */
    TOTAL_SOURCE_TOO_LONG("AN0012", Severity.ERROR,
            "the lineage exceeds the total text length limit",
            "total source text is too long ({actual} characters, limit {limit})"),

    /**
     * Reports an include whose proposed depth exceeds its configured limit.
     */
    INCLUDE_DEPTH_EXCEEDED("AN0013", Severity.ERROR,
            "the include depth limit was reached",
            "include depth limit of {limit} reached"),

    /**
     * Reports an expansion whose proposed depth exceeds its configured limit.
     */
    EXPANSION_DEPTH_EXCEEDED("AN0014", Severity.ERROR,
            "the expansion depth limit was reached",
            "expansion depth limit of {limit} reached"),

    /**
     * Reports a source map that has allocated its last available unit id.
     */
    SOURCE_IDS_EXHAUSTED("AN0015", Severity.ERROR,
            "the source map allocated its last unit id",
            "source unit ids exhausted: {limit} ids allocated in this source map"),

    /**
     * Reports a resource request for which no candidate exists.
     */
    RESOURCE_NOT_FOUND("AN0020", Severity.ERROR,
            "a resource request matched no resource",
            "cannot find {request}"),

    /**
     * Reports sandbox policy refusing a resource request.
     */
    RESOURCE_DENIED("AN0021", Severity.ERROR,
            "sandbox policy refused a resource request",
            "access to {request} is denied: {reason}"),

    /**
     * Reports a request that cannot name a resource.
     */
    INVALID_RESOURCE_REQUEST("AN0022", Severity.ERROR,
            "a resource request cannot name a resource",
            "invalid resource request {request}: {reason}"),

    /**
     * Reports a directory listing that could not be produced.
     */
    LISTING_FAILED("AN0023", Severity.ERROR,
            "a directory listing failed",
            "cannot list {resource}: {reason}"),

    /**
     * Reports sandbox policy refusing a directory listing.
     */
    LISTING_DENIED("AN0024", Severity.ERROR,
            "sandbox policy refused a directory listing",
            "listing {resource} is denied: {reason}"),

    /**
     * Reports sandbox policy refusing an environment variable.
     */
    ENVIRONMENT_DENIED("AN0025", Severity.ERROR,
            "sandbox policy refused an environment variable",
            "environment variable {name} is not accessible: {reason}");

    /**
     * Stores the stable framework wire id.
     */
    @NotNull
    private final String id;

    /**
     * Stores the default severity used before reporting policy.
     */
    @NotNull
    private final Severity severity;

    /**
     * Stores the short stable English condition summary.
     */
    @NotNull
    private final String summary;

    /**
     * Stores the parsed reusable message shape.
     */
    @NotNull
    private final MessageTemplate template;

    /**
     * Creates one immutable source code declaration.
     *
     * @param id the stable framework id
     * @param severity the declared default severity
     * @param summary the lower-case summary without a trailing period
     * @param template the structured headline pattern
     * @throws NullPointerException if an argument is {@code null}
     */
    SourceCodes(@NotNull final String id, @NotNull final Severity severity, @NotNull final String summary,
                @NotNull final String template) {
        this.id = Objects.requireNonNull(id, "id");
        this.severity = Objects.requireNonNull(severity, "severity");
        this.summary = Objects.requireNonNull(summary, "summary");
        this.template = MessageTemplate.of(Objects.requireNonNull(template, "template"));
    }

    /**
     * Returns the permanent framework wire id.
     *
     * @return an id allocated to source loading, limits or resources
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String id() {
        return this.id;
    }

    /**
     * Returns the shared framework code space.
     *
     * @return {@link CodeSpace#FRAMEWORK}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public CodeSpace space() {
        return CodeSpace.FRAMEWORK;
    }

    /**
     * Returns the severity declared for the source condition.
     *
     * @return the immutable default severity
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public Severity defaultSeverity() {
        return this.severity;
    }

    /**
     * Returns the stable short English description.
     *
     * @return a lower-case summary without a trailing period
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String summary() {
        return this.summary;
    }

    /**
     * Returns the structured headline template for the code.
     *
     * @return the reusable validated template
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public MessageTemplate template() {
        return this.template;
    }

    /**
     * Returns the stable wire id for logs and compact displays.
     *
     * @return the same value as {@link #id()}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return this.id;
    }
}
