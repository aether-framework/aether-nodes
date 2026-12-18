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

package de.splatgames.aether.nodes.diagnostic.report;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Declares stable framework diagnostics produced by collection and reporting infrastructure.
 *
 * <p>Ids are permanent API and are never renumbered or reused. Error and warning constants have class-path explanation
 * resources. Bug constants report host-program defects and do not require an explanation resource. The render-failure
 * constant is consumed by the human renderer rather than by the collector.
 *
 * <p>The enum is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Diagnostics
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum ReportingCodes implements DiagnosticCode {

    /**
     * Reports the first error hidden after the configured visible-error limit.
     */
    ERROR_LIMIT_REACHED("AN1101", Severity.ERROR, "the configured error limit was reached",
            "too many errors (limit {limit}); further errors are counted but not shown"),

    /**
     * Reports the first warning hidden after the configured visible-warning limit.
     */
    WARNING_LIMIT_REACHED("AN1102", Severity.WARNING, "the configured warning limit was reached",
            "too many warnings (limit {limit}); further warnings are counted but not shown"),

    /**
     * Reports diagnostic builders that were never emitted, converted or cancelled.
     */
    UNEMITTED_BUILDERS("AN1110", Severity.BUG, "diagnostic builders were created but never emitted",
            "{count} diagnostic builders were created but never emitted or cancelled"),

    /**
     * Reports one speculation frame that remained open when collection finished.
     */
    UNCLOSED_SPECULATION("AN1111", Severity.BUG, "a diagnostic speculation was never closed",
            "a diagnostic speculation was never closed; {count} buffered diagnostics were discarded"),

    /**
     * Reports a delayed host defect when no ordinary error explains the failed path.
     */
    DELAYED_BUG("AN1112", Severity.BUG, "a delayed bug was recorded without a reported error",
            "delayed bug: {reason}"),

    /**
     * Reports an unexpected throwable converted at a framework boundary.
     */
    INTERNAL_ERROR("AN1113", Severity.BUG, "an unexpected exception was reported as a diagnostic",
            "unexpected exception {type}: {message}"),

    /**
     * Reports child collectors that were not joined before their parent finished.
     */
    UNJOINED_FORKS("AN1114", Severity.BUG, "forked diagnostic contexts were never joined",
            "{count} forked diagnostic contexts were never joined"),

    /**
     * Declares the bug emitted when rendering one diagnostic fails.
     */
    RENDER_FAILURE("AN1120", Severity.BUG, "rendering one diagnostic failed",
            "failed to render a diagnostic: {type}: {message}");

    /**
     * Stable wire id.
     */
    @NotNull
    private final String id;

    /**
     * Declared default severity.
     */
    @NotNull
    private final Severity severity;

    /**
     * Stable short description.
     */
    @NotNull
    private final String summary;

    /**
     * Reusable structured headline template.
     */
    @NotNull
    private final MessageTemplate template;

    /**
     * Captures immutable declaration metadata without dereferencing enum static fields.
     *
     * @param id the stable framework id
     * @param severity the declared severity
     * @param summary the stable short description
     * @param template the validated headline pattern
     */
    ReportingCodes(@NotNull final String id, @NotNull final Severity severity, @NotNull final String summary,
                   @NotNull final String template) {
        this.id = id;
        this.severity = severity;
        this.summary = summary;
        this.template = MessageTemplate.of(template);
    }

    /**
     * Returns the permanent framework wire id.
     *
     * @return an id in the diagnostics-infrastructure allocation range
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
     * Returns the severity declared for the reporting condition.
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
     * Returns the wire id for logs and debugger views.
     *
     * @return the same value as {@link #id()}
     */
    @NotNull
    @Override
    public String toString() {
        return this.id;
    }
}
