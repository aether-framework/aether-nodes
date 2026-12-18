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

package de.splatgames.aether.nodes.tree;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Declares diagnostics produced by shape-generic tree utilities and attributes.
 *
 * <p>Constants are immutable and thread-safe. Additional tree diagnostics may be added in later releases, so a switch
 * over the enum requires a {@code default} branch when it must remain source-compatible.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AttributeCycleException
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum TreeCodes implements DiagnosticCode {

    /**
     * Reports a non-circular attribute dependency cycle.
     */
    ATTRIBUTE_CYCLE(
            "AN0310",
            Severity.ERROR,
            "attribute depends on itself",
            "attribute {attribute} depends on itself: {chain}"),

    /**
     * Reports a circular attribute that reached its iteration cap.
     */
    ATTRIBUTE_NOT_CONVERGED(
            "AN0311",
            Severity.ERROR,
            "circular attribute did not converge",
            "circular attribute {attribute} did not converge after {iterations} iterations");

    /**
     * Stores the stable framework wire id.
     */
    @NotNull
    private final String id;

    /**
     * Stores the default severity used by diagnostic conversion.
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
     * @param template the message pattern bound by the producer
     * @throws NullPointerException if an argument is {@code null}
     */
    TreeCodes(@NotNull final String id,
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
     * @return {@code AN0310} or {@code AN0311}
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
     * @return a non-blank lower-case summary without a trailing period
     */
    @NotNull
    @Override
    public String summary() {
        return this.summary;
    }

    /**
     * Returns the parsed template used by attribute failures.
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
