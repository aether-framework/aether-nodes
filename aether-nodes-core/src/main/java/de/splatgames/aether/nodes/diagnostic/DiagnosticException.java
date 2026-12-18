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

package de.splatgames.aether.nodes.diagnostic;

import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.nodes.source.text.LineColumn;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Converts diagnostic failure into the single unchecked exception used at embedding boundaries.
 *
 * <p>Code outside the package creates the exception with {@link #of(DiagnosticList, SourceMap)}. Subclasses in other
 * modules use the protected constructors to retain a more specific catch type while preserving diagnostics and message
 * formatting. ParseResult, Outcome and LanguageResult use this failure family; cancellation remains a distinct
 * CancelledException rather than a diagnostic failure. Specialized boundary types such as JsonSyntaxException,
 * EvaluationFailedException, JvmEmitException, PipelineException and InvalidSignatureException subclass this type.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=failFast :
 * final DiagnosticList diagnostics = DiagnosticList.of(List.of(
 *         Diagnostic.error(span, "invalid port")));
 * try {
 *     diagnostics.throwIfErrors(sources);
 *     return "ok";
 * } catch (final DiagnosticException exception) {
 *     return exception.getMessage();
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Message stability</h2>
 * The one-line message is computed eagerly because a source map may later sweep units. It selects the first error or
 * bug, otherwise the first diagnostic. Known source locations use a one-based code-point line and column; unknown,
 * removed or out-of-bounds units use raw spans. Headline line breaks become spaces and the headline is bounded to 512
 * UTF-16 units without splitting a surrogate pair.
 *
 * <h2>Stack traces and thread safety</h2>
 * The exception is an ordinary stack-capturing runtime exception, not a stackless abort. Its retained values and eager
 * message are safe to read from multiple threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DiagnosticList#throwIfErrors(SourceMap)
 */
public class DiagnosticException extends RuntimeException {

    /**
     * Serialization id for the stable exception shape.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Maximum single-line headline length.
     */
    private static final int MAX_HEADLINE_LENGTH = 512;

    /**
     * Retained immutable diagnostic batch.
     */
    @NotNull
    @SuppressWarnings("serial")
    private final DiagnosticList diagnostics;

    /**
     * Eager non-null message independent of later source-map mutation.
     */
    @NotNull
    private final String message;

    /**
     * Creates a subclassable boundary exception without a cause.
     *
     * @param diagnostics the immutable diagnostic batch
     * @param sources the matching source lineage, or {@code null} for raw spans
     * @throws NullPointerException if {@code diagnostics} is {@code null}
     */
    protected DiagnosticException(@NotNull final DiagnosticList diagnostics, @Nullable final SourceMap sources) {
        this(diagnostics, sources, null);
    }

    /**
     * Creates a subclassable boundary exception with an optional cause.
     *
     * @param diagnostics the immutable diagnostic batch
     * @param sources the matching source lineage, or {@code null} for raw spans
     * @param cause the underlying boundary failure, or {@code null}
     * @throws NullPointerException if {@code diagnostics} is {@code null}
     */
    protected DiagnosticException(@NotNull final DiagnosticList diagnostics, @Nullable final SourceMap sources,
                                  @Nullable final Throwable cause) {
        this(diagnostics, cause, buildMessage(diagnostics, sources));
    }

    /**
     * Stores a message computed before construction enters the superclass.
     *
     * @param diagnostics the immutable diagnostic batch
     * @param cause the underlying boundary failure, or {@code null}
     * @param message the eager non-null message
     * @throws NullPointerException if {@code diagnostics} or {@code message} is {@code null}
     */
    private DiagnosticException(@NotNull final DiagnosticList diagnostics, @Nullable final Throwable cause,
                                @NotNull final String message) {
        super(message, cause);
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        this.message = Objects.requireNonNull(message, "message");
    }

    /**
     * Creates the ordinary fail-fast exception used by public result values.
     *
     * @param diagnostics the immutable diagnostic batch
     * @param sources the matching source lineage, or {@code null} for raw spans
     * @return a new stack-capturing exception
     * @throws NullPointerException if {@code diagnostics} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static DiagnosticException of(@NotNull final DiagnosticList diagnostics,
                                         @Nullable final SourceMap sources) {
        return new DiagnosticException(diagnostics, sources);
    }

    /**
     * Returns every diagnostic carried across the boundary.
     *
     * @return the immutable diagnostic list
     */
    @NotNull
    @Contract(pure = true)
    public DiagnosticList diagnostics() {
        return this.diagnostics;
    }

    /**
     * Returns the eagerly computed one-line failure summary.
     *
     * @return the same non-null string on every call
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String getMessage() {
        return this.message;
    }

    /**
     * Computes a message while the optional source map still contains its current units.
     *
     * @param diagnostics the required diagnostic list
     * @param sources the optional matching source map
     * @return a stable one-line message
     * @throws NullPointerException if {@code diagnostics} is {@code null}
     */
    @NotNull
    private static String buildMessage(@NotNull final DiagnosticList diagnostics,
                                       @Nullable final SourceMap sources) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        if (diagnostics.isEmpty()) {
            return "compilation failed without diagnostics";
        }
        Diagnostic head = diagnostics.get(0);
        for (final Diagnostic diagnostic : diagnostics) {
            if (diagnostic.severity().isError()) {
                head = diagnostic;
                break;
            }
        }
        final int errorCount = diagnostics.count(Severity.ERROR) + diagnostics.count(Severity.BUG);
        final int remaining = errorCount > 0 ? errorCount - 1 : diagnostics.size() - 1;
        final StringBuilder result = new StringBuilder();
        appendLocation(result, head.anchorSpan(), sources);
        result.append(head.severity().label());
        if (head.code() != null) {
            result.append('[').append(head.code().id()).append(']');
        }
        result.append(": ").append(truncateHeadline(singleLine(head.message().toPlainString())));
        if (remaining != 0) {
            final String noun = errorCount > 0 ? "error" : "diagnostic";
            result.append(" (and ").append(remaining).append(" more ").append(noun);
            if (remaining != 1) {
                result.append('s');
            }
            result.append(')');
        }
        return result.toString();
    }

    /**
     * Appends a source name with one-based line and code-point column, or a raw span fallback.
     *
     * @param target the message destination
     * @param span the optional anchor span
     * @param sources the optional matching source map
     */
    private static void appendLocation(@NotNull final StringBuilder target, @Nullable final Span span,
                                       @Nullable final SourceMap sources) {
        if (span == null) {
            return;
        }
        final SourceUnit unit = sources == null ? null : sources.findUnit(span.unit());
        if (unit != null && span.start() <= unit.text().length()) {
            final LineColumn position = unit.text().lines().lineColumn(span.start(), ColumnUnit.CODE_POINT);
            target.append(unit.name()).append(':').append(position.line() + 1).append(':')
                    .append(position.column() + 1).append(": ");
        } else {
            target.append('(').append(span.unit()).append(' ').append(span.start()).append("..")
                    .append(span.end()).append("): ");
        }
    }

    /**
     * Replaces each supported line terminator with one space while keeping all other text verbatim.
     *
     * @param value the plain headline
     * @return a one-line value
     */
    @NotNull
    private static String singleLine(@NotNull final String value) {
        return value.replace("\r\n", " ").replace('\n', ' ').replace('\r', ' ');
    }

    /**
     * Bounds the headline to 512 UTF-16 units with three ASCII dots.
     *
     * @param value the one-line headline
     * @return the unchanged or truncated headline
     */
    @NotNull
    private static String truncateHeadline(@NotNull final String value) {
        if (value.length() <= MAX_HEADLINE_LENGTH) {
            return value;
        }
        int end = MAX_HEADLINE_LENGTH - 3;
        if (Character.isHighSurrogate(value.charAt(end - 1)) && Character.isLowSurrogate(value.charAt(end))) {
            end--;
        }
        return value.substring(0, end) + "...";
    }
}
