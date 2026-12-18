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

package de.splatgames.aether.nodes;

import de.splatgames.aether.nodes.diagnostic.DiagnosticException;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.render.DiagnosticRenderer;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.parse.InputStatus;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.util.Objects;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Carries the value, source lineage, tokens and finished diagnostics of one level-one language call.
 *
 * <p>Loading and source-limit failures are values: {@link #unit()}, {@link #tokens()} and {@link #value()} are then
 * {@code null}, {@link #status()} is {@link InputStatus#INVALID}, and diagnostics describe the failure. A successful
 * tree call has a non-null value whenever it has a unit, even when malformed input made the status invalid. A value
 * grammar may deliberately return {@code null}.
 *
 * <h2>Fail-fast conversion</h2>
 * {@link #valueOrThrow()} uses the collector's verdict captured after finalization. It therefore throws even when a
 * reporting policy did not retain the error in {@link #diagnostics()}. A null value without any reported error is a
 * grammar contract problem and throws {@link IllegalStateException}, not {@link DiagnosticException}.
 *
 * <h2>Rendering</h2>
 * {@link #render()} and {@link #renderTo(Appendable)} use the language's deterministic explicit renderer:
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=renderedDiagnostics :
 * final LanguageResult<SyntaxTree> result = TINY.parse("?");
 * return result.render();
 * }
 * <!-- @formatter:on -->
 *
 * {@link #printDiagnostics()} instead uses terminal settings when the framework renderer is active. A custom renderer
 * receives the complete diagnostic list unchanged, including an empty list, for both destinations.
 *
 * <h2>Identity and thread safety</h2>
 * Instances use identity equality. Stored fields and diagnostic lists are immutable. {@link #sources()} is the live
 * lineage required for rendering; callers must treat it as read-only after return. Concurrent reads are safe while the
 * lineage and configured collaborators are not mutated externally.
 *
 * @param <T> the syntax-tree or grammar value type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Language
 * @see DiagnosticException
 */
public final class LanguageResult<T> {

    /**
     * Language definition that produced the call.
     */
    @NotNull
    private final Language language;

    /**
     * Fresh level-one source lineage, possibly empty after an early failure.
     */
    @NotNull
    private final SourceMap sources;

    /**
     * Sole root source unit, absent after loading or source-limit failure.
     */
    @Nullable
    private final SourceUnit unit;

    /**
     * Effective parser token buffer, absent exactly when the unit is absent.
     */
    @Nullable
    private final TokenBuffer tokens;

    /**
     * Tree or grammar value, optionally absent according to the call contract.
     */
    @Nullable
    private final T value;

    /**
     * Collector output captured once after finalization.
     */
    @NotNull
    private final DiagnosticList diagnostics;

    /**
     * Collector error verdict captured after finalization.
     */
    private final boolean hasErrors;

    /**
     * Collector proof corresponding to the captured error verdict.
     */
    @Nullable
    private final ErrorReported errorProof;

    /**
     * Parser input classification or invalid early-failure sentinel.
     */
    @NotNull
    private final InputStatus status;

    /**
     * Creates one facade-owned immutable result after collector finalization.
     *
     * @param language the producing language
     * @param sources the private level-one lineage
     * @param unit the sole root unit, or {@code null} after an early failure
     * @param tokens the effective token buffer, or {@code null} after an early failure
     * @param value the optional tree or grammar value
     * @param diagnostics the finished diagnostics in emission order
     * @param hasErrors the collector verdict captured after finishing
     * @param errorProof the corresponding collector proof, or {@code null}
     * @param status the parser classification or invalid early-failure status
     * @throws NullPointerException if a required argument is {@code null}
     */
    LanguageResult(@NotNull final Language language, @NotNull final SourceMap sources,
                   @Nullable final SourceUnit unit, @Nullable final TokenBuffer tokens,
                   @Nullable final T value, @NotNull final DiagnosticList diagnostics,
                   final boolean hasErrors, @Nullable final ErrorReported errorProof,
                   @NotNull final InputStatus status) {
        this.language = Objects.requireNonNull(language, "language");
        this.sources = Objects.requireNonNull(sources, "sources");
        this.unit = unit;
        this.tokens = tokens;
        this.value = value;
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        this.hasErrors = hasErrors;
        this.errorProof = errorProof;
        this.status = Objects.requireNonNull(status, "status");
    }

    /**
     * Returns the exact language definition that produced the result.
     *
     * @return the producing language identity
     */
    @NotNull
    @Contract(pure = true)
    public Language language() {
        return this.language;
    }

    /**
     * Returns the fresh source lineage created for the level-one call.
     *
     * <p>The map has one root unit after source registration or zero units after loading or source-limit failure. It is
     * live because diagnostic rendering resolves spans through it; callers must not add, supersede or remove units.
     *
     * @return the call's source map
     */
    @NotNull
    @Contract(pure = true)
    public SourceMap sources() {
        return this.sources;
    }

    /**
     * Returns the source unit parsed by the call.
     *
     * @return the sole root unit, or {@code null} after loading or source-limit failure
     */
    @Nullable
    @Contract(pure = true)
    public SourceUnit unit() {
        return this.unit;
    }

    /**
     * Returns the effective token buffer consumed by parser events.
     *
     * <p>When parser-directed relexing replaced the original buffer, the replacement is returned.
     *
     * @return the parsed token buffer, or {@code null} exactly when {@link #unit()} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public TokenBuffer tokens() {
        return this.tokens;
    }

    /**
     * Returns the syntax tree or grammar-produced value when one exists.
     *
     * @return the value, or {@code null} after an early failure or from a null-returning value grammar
     */
    @Nullable
    @Contract(pure = true)
    public T value() {
        return this.value;
    }

    /**
     * Returns the value or converts the captured failure state into an exception.
     *
     * <p>Warnings do not prevent a non-null value from being returned. Hidden errors still throw even when the retained
     * diagnostic list is empty.
     *
     * @return the non-null syntax tree or grammar value
     * @throws DiagnosticException if the finalized collector reported an error or bug
     * @throws IllegalStateException if no value exists and no error was reported
     */
    @NotNull
    public T valueOrThrow() {
        if (this.hasErrors) {
            throw DiagnosticException.of(this.diagnostics, this.sources);
        }
        if (this.value == null) {
            throw new IllegalStateException("the parse produced no value and reported no error");
        }
        return this.value;
    }

    /**
     * Returns diagnostics captured once after the collector finished.
     *
     * <p>Ordering is deterministic: loading reports first, then lexer reports and then parser reports. Diagnostics
     * emitted by collector finalization follow those entries.
     *
     * @return the same immutable list instance on every call
     */
    @NotNull
    @Contract(pure = true)
    public DiagnosticList diagnostics() {
        return this.diagnostics;
    }

    /**
     * Reports the collector's error verdict after finalization.
     *
     * @return {@code true} when an error or bug was accepted, including an error hidden by policy limits
     */
    @Contract(pure = true)
    public boolean hasErrors() {
        return this.hasErrors;
    }

    /**
     * Returns the proof associated with finalized failed state.
     *
     * @return the collector proof, or {@code null} exactly when {@link #hasErrors()} is false
     */
    @Nullable
    @Contract(pure = true)
    public ErrorReported errorProof() {
        return this.errorProof;
    }

    /**
     * Returns the parser's input-completeness classification.
     *
     * @return complete, incomplete, invalid or empty; early loading and source-limit failures are invalid
     */
    @NotNull
    @Contract(pure = true)
    public InputStatus status() {
        return this.status;
    }

    /**
     * Renders all retained diagnostics with the language's explicit renderer.
     *
     * <p>The returned text is exactly what the configured renderer emits for the complete list. The framework renderer
     * emits an empty string for an empty list, while a custom renderer may define its own empty-list output.
     *
     * @return the configured renderer's complete deterministic output
     * @throws UncheckedIOException if a custom renderer reports an I/O failure while writing the string
     */
    @NotNull
    public String render() {
        return this.language.render(this.diagnostics, this.sources);
    }

    /**
     * Writes all retained diagnostics with the language's explicit renderer.
     *
     * @param out the appendable receiving complete output
     * @throws NullPointerException if {@code out} is {@code null}
     * @throws IOException if {@code out} rejects a write
     */
    @Blocking
    public void renderTo(@NotNull final Appendable out) throws IOException {
        Objects.requireNonNull(out, "out");
        this.language.render(this.diagnostics, this.sources, out);
    }

    /**
     * Prints retained diagnostics to standard error and flushes the captured stream.
     *
     * <p>The framework's default configuration uses an eagerly created terminal renderer with environment-sensitive
     * glyphs, width and colour. A custom renderer receives the complete list unchanged, including an empty list. The
     * framework renderer writes no characters for an empty list; a custom renderer may define its own empty-list
     * output. The captured stream is flushed in every case.
     *
     * @throws UncheckedIOException if a custom renderer reports an I/O failure
     */
    @Blocking
    public void printDiagnostics() {
        final PrintStream out = System.err;
        final DiagnosticRenderer renderer = this.language.printRenderer();
        try {
            renderer.renderAll(this.diagnostics, this.sources, out);
        } catch (final IOException exception) {
            throw new UncheckedIOException("failed to write diagnostics to standard error", exception);
        } finally {
            out.flush();
        }
    }

    /**
     * Returns a bounded deterministic result summary without source contents or value rendering.
     *
     * @return status, retained diagnostic count and value presence
     */
    @NotNull
    @Override
    public String toString() {
        return "LanguageResult[status=" + this.status + ", diagnostics=" + this.diagnostics.size()
                + ", value=" + (this.value == null ? "absent" : "present") + "]";
    }
}
