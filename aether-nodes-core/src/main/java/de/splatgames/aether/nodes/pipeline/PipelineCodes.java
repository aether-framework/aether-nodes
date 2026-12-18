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

package de.splatgames.aether.nodes.pipeline;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Declares stable diagnostics produced by pipeline orchestration.
 *
 * <p>Phase and listener failures are framework bugs rather than malformed-program errors. Dump failures are warnings:
 * the phase artifact exists and execution continues. Pipeline diagnostics are locationless because orchestration owns
 * no source span.
 *
 * <h2>Thread safety</h2>
 * Constants and parsed templates are immutable and thread-safe. Argument factories create independent arrays.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Pipeline#run(Object)
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum PipelineCodes implements DiagnosticCode {

    /**
     * Reports an unexpected phase exception or a null phase result.
     */
    PHASE_FAILED(
            "AN0500",
            Severity.BUG,
            "a pipeline phase threw an unexpected exception",
            "phase {phase} threw {exception}: {message}"),

    /**
     * Reports a requested dump that could not be written without stopping execution.
     */
    DUMP_FAILED(
            "AN0501",
            Severity.WARNING,
            "an artifact dump could not be written",
            "could not dump the artifact of phase {phase}: {message}"),

    /**
     * Reports a listener hook that failed before the final result was built.
     *
     * <p>A listener that fails in {@link PipelineListener#afterPipeline(PipelineResult)} is disabled but cannot add a
     * diagnostic because the result already owns its final diagnostic list.
     */
    LISTENER_FAILED(
            "AN0502",
            Severity.BUG,
            "a pipeline listener threw and was disabled",
            "pipeline listener {listener} threw {exception} in {hook}; the listener is disabled for this run"),

    /**
     * Reports a phase that returned without producing an artifact it declared.
     */
    ARTIFACT_NOT_PRODUCED(
            "AN0503",
            Severity.BUG,
            "a phase did not produce an artifact it declared",
            "phase {phase} completed without producing artifact {artifact}"),

    /**
     * Reports a query that depends transitively on its own running memo slot.
     */
    QUERY_CYCLE(
            "AN0510",
            Severity.ERROR,
            "a query depends on itself through a cycle",
            "cycle detected while {description}"),

    /**
     * Reports a fixpoint cycle strategy that did not converge within its configured limit.
     */
    QUERY_FIXPOINT_LIMIT(
            "AN0511",
            Severity.ERROR,
            "a fixpoint query did not converge",
            "fixpoint iteration for {query} did not converge after {iterations} iterations"),

    /**
     * Reports a query dependency chain that exceeded the evaluator's nesting limit.
     */
    QUERY_DEPTH_EXCEEDED(
            "AN0512",
            Severity.ERROR,
            "query nesting exceeded its limit",
            "query nesting exceeded the limit of {limit} while {description}"),

    /**
     * Reports a query provider that threw unexpectedly or returned {@code null}.
     */
    QUERY_FAILED(
            "AN0513",
            Severity.BUG,
            "a query provider threw or returned null",
            "query {query} threw {exception}: {message}");

    /**
     * Permanent framework wire id.
     */
    @NotNull
    private final String id;

    /**
     * Declared default severity.
     */
    @NotNull
    private final Severity severity;

    /**
     * Stable lower-case English condition summary.
     */
    @NotNull
    private final String summary;

    /**
     * Parsed reusable message shape.
     */
    @NotNull
    private final MessageTemplate template;

    /**
     * Creates one immutable pipeline-code declaration.
     *
     * @param id the stable framework id
     * @param severity the declared severity
     * @param summary the lower-case summary without a trailing period
     * @param template the message pattern bound by pipeline machinery
     * @throws NullPointerException if an argument is {@code null}
     */
    PipelineCodes(@NotNull final String id, @NotNull final Severity severity, @NotNull final String summary,
                  @NotNull final String template) {
        this.id = Objects.requireNonNull(id, "id");
        this.severity = Objects.requireNonNull(severity, "severity");
        this.summary = Objects.requireNonNull(summary, "summary");
        this.template = MessageTemplate.of(Objects.requireNonNull(template, "template"));
    }

    /**
     * Returns the permanent framework wire id.
     *
     * @return an id from {@code AN0500} through {@code AN0513}, excluding reserved ids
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
     * Returns the severity assigned to this orchestration condition.
     *
     * @return {@link Severity#WARNING} for dump failure, otherwise {@link Severity#BUG}
     */
    @NotNull
    @Override
    @Contract(pure = true)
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
    @Contract(pure = true)
    public String summary() {
        return this.summary;
    }

    /**
     * Returns the reusable structured message template.
     *
     * @return the parsed template for this code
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

    /**
     * Creates arguments for an unexpected phase failure.
     *
     * @param phase the failing phase name
     * @param failure the unexpected throwable
     * @return a new argument array in template order
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    static Arg[] phaseFailure(@NotNull final String phase, @NotNull final Throwable failure) {
        Objects.requireNonNull(phase, "phase");
        Objects.requireNonNull(failure, "failure");
        return new Arg[]{
                Arg.code("phase", phase),
                Arg.code("exception", failure.getClass().getName()),
                Arg.text("message", messageOf(failure))
        };
    }

    /**
     * Creates arguments for an artifact dump failure.
     *
     * @param phase the phase whose output was being dumped
     * @param failure the dumper throwable
     * @return a new argument array in template order
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    static Arg[] dumpFailure(@NotNull final String phase, @NotNull final Throwable failure) {
        Objects.requireNonNull(phase, "phase");
        Objects.requireNonNull(failure, "failure");
        return new Arg[]{Arg.code("phase", phase), Arg.text("message", messageOf(failure))};
    }

    /**
     * Creates arguments for a listener hook failure.
     *
     * @param listener the disabled listener instance
     * @param failure the hook throwable
     * @param hook the exact callback method name
     * @return a new argument array in template order
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    static Arg[] listenerFailure(@NotNull final PipelineListener listener, @NotNull final Throwable failure,
                                 @NotNull final String hook) {
        Objects.requireNonNull(listener, "listener");
        Objects.requireNonNull(failure, "failure");
        Objects.requireNonNull(hook, "hook");
        return new Arg[]{
                Arg.code("listener", listener.getClass().getName()),
                Arg.code("exception", failure.getClass().getName()),
                Arg.code("hook", hook)
        };
    }

    /**
     * Creates arguments for a missing declared artifact.
     *
     * @param phase the phase that returned
     * @param key the missing artifact key
     * @return a new argument array in template order
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    static Arg[] missingArtifact(@NotNull final String phase, @NotNull final ArtifactKey<?> key) {
        Objects.requireNonNull(phase, "phase");
        Objects.requireNonNull(key, "key");
        return new Arg[]{Arg.code("phase", phase), Arg.code("artifact", key.name())};
    }

    /**
     * Returns a non-null throwable message suitable for a diagnostic template.
     *
     * @param failure the throwable to summarize
     * @return its message, or {@code "no message"} when absent
     * @throws NullPointerException if {@code failure} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    static String messageOf(@NotNull final Throwable failure) {
        Objects.requireNonNull(failure, "failure");
        final String message = failure.getMessage();
        return message == null ? "no message" : message;
    }
}
