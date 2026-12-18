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

package de.splatgames.aether.nodes.analysis.unify;

import de.splatgames.aether.nodes.analysis.AnalysisCodes;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticBuilder;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * Converts unification failures into framework analysis diagnostics.
 *
 * <p>Success emits nothing and returns {@code null}. Mismatches report {@code AN0540}; infinite types report
 * {@code AN0541}; and exhausted node limits report {@code AN0542}. A mismatch note is added only when the rendered
 * conflict differs from the rendered outer operands. The caller-supplied span anchors the primary label exactly; no
 * offsets are inferred by this helper.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=analysisUnifyDiagnostics :
 * final SourceMap sources = SourceMap.create();
 * final SourceUnit unit = sources.addRoot(SourceText.of("example.types", "value\n"));
 * final Diagnostics diagnostics = Diagnostics.create();
 * final UnifyResult<String> result = new UnifyResult.Mismatch<>(
 *         "Int", "Bool", "Pair<Int, ?1>", "Pair<Bool, ?1>");
 * UnifyDiagnostics.report(diagnostics, unit.span(0, 5), result, Function.identity());
 * final Diagnostic emitted = diagnostics.finish().all().getFirst();
 * final String answer = emitted.code().id();
 * }
 * <!-- @formatter:on -->
 *
 * <p>The printer is called once per required component. It is responsible for producing deterministic bounded output;
 * this helper does not truncate type text. The helper is stateless and thread-safe, while the supplied
 * {@link Diagnostics} collector remains confined to its owning thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class UnifyDiagnostics {

    /**
     * Primary label for a structural mismatch.
     */
    @NotNull
    private static final MessageTemplate MISMATCH_LABEL = MessageTemplate.of("types do not match");

    /**
     * Optional note exposing the first conflicting subterms.
     */
    @NotNull
    private static final MessageTemplate MISMATCH_NOTE =
            MessageTemplate.of("expected {innerExpected}, found {innerFound}");

    /**
     * Primary label for an occurs-check failure.
     */
    @NotNull
    private static final MessageTemplate INFINITE_LABEL = MessageTemplate.of("cyclic type of infinite size");

    /**
     * Primary label for node-limit exhaustion.
     */
    @NotNull
    private static final MessageTemplate TOO_LARGE_LABEL =
            MessageTemplate.of("this type exceeds the node limit");

    /**
     * Prevents utility-class instantiation.
     */
    private UnifyDiagnostics() {
    }

    /**
     * Emits one error for a failed unification result.
     *
     * <p>For mismatches the printer call order is outer expected, outer found, inner expected, inner found. Infinite
     * types print the variable and containing type in that order. Limit exhaustion does not invoke the printer.
     *
     * @param <T> the language's type representation
     * @param diagnostics the active collector
     * @param span the exact source span for the primary label
     * @param result the result to convert
     * @param printer the deterministic bounded type renderer
     * @return the emitted error token, or {@code null} for {@link UnifyResult.Unified}
     * @throws NullPointerException if an argument is {@code null} or the printer returns {@code null}
     * @throws IllegalStateException if {@code diagnostics} has already been finished
     */
    @Nullable
    public static <T> ErrorReported report(@NotNull final Diagnostics diagnostics, @NotNull final Span span,
                                           @NotNull final UnifyResult<T> result,
                                           @NotNull final Function<? super T, String> printer) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(span, "span");
        Objects.requireNonNull(result, "result");
        Objects.requireNonNull(printer, "printer");
        return switch (result) {
            case UnifyResult.Unified<T> ignored -> null;
            case UnifyResult.Mismatch<T> mismatch -> reportMismatch(diagnostics, span, mismatch, printer);
            case UnifyResult.InfiniteType<T> infinite -> reportInfinite(diagnostics, span, infinite, printer);
            case UnifyResult.TooLarge<T> tooLarge -> reportTooLarge(diagnostics, span, tooLarge);
        };
    }

    /**
     * Emits a mismatch with an optional inner-conflict note.
     *
     * @param <T> the language's type representation
     * @param diagnostics the active collector
     * @param span the primary span
     * @param mismatch the mismatch components
     * @param printer the type renderer
     * @return the emitted error token
     */
    @NotNull
    private static <T> ErrorReported reportMismatch(@NotNull final Diagnostics diagnostics,
                                                     @NotNull final Span span,
                                                     @NotNull final UnifyResult.Mismatch<T> mismatch,
                                                     @NotNull final Function<? super T, String> printer) {
        final String outerExpected = print(printer, mismatch.outerExpected());
        final String outerFound = print(printer, mismatch.outerFound());
        final String innerExpected = print(printer, mismatch.expected());
        final String innerFound = print(printer, mismatch.found());
        DiagnosticBuilder builder = diagnostics.build(
                AnalysisCodes.TYPE_MISMATCH,
                span,
                AnalysisCodes.TYPE_MISMATCH.template().bind(
                        Arg.type("expected", outerExpected), Arg.type("found", outerFound)))
                .primaryLabel(MISMATCH_LABEL.bind());
        if (!innerExpected.equals(outerExpected) || !innerFound.equals(outerFound)) {
            final Note note = Note.of(
                    NoteKind.NOTE,
                    MISMATCH_NOTE.bind(
                            Arg.type("innerExpected", innerExpected), Arg.type("innerFound", innerFound)),
                    List.of());
            builder = builder.child(note);
        }
        return builder.emitError();
    }

    /**
     * Emits an infinite-type diagnostic.
     *
     * @param <T> the language's type representation
     * @param diagnostics the active collector
     * @param span the primary span
     * @param infinite the variable and containing type
     * @param printer the type renderer
     * @return the emitted error token
     */
    @NotNull
    private static <T> ErrorReported reportInfinite(@NotNull final Diagnostics diagnostics,
                                                     @NotNull final Span span,
                                                     @NotNull final UnifyResult.InfiniteType<T> infinite,
                                                     @NotNull final Function<? super T, String> printer) {
        final String variable = print(printer, infinite.variable());
        final String type = print(printer, infinite.type());
        return diagnostics.build(
                AnalysisCodes.INFINITE_TYPE,
                span,
                AnalysisCodes.INFINITE_TYPE.template().bind(
                        Arg.type("variable", variable), Arg.type("type", type)))
                .primaryLabel(INFINITE_LABEL.bind())
                .emitError();
    }

    /**
     * Emits a node-limit diagnostic without invoking a type printer.
     *
     * @param <T> the unused result type argument
     * @param diagnostics the active collector
     * @param span the primary span
     * @param tooLarge the exhausted positive limit
     * @return the emitted error token
     */
    @NotNull
    private static <T> ErrorReported reportTooLarge(@NotNull final Diagnostics diagnostics,
                                                     @NotNull final Span span,
                                                     @NotNull final UnifyResult.TooLarge<T> tooLarge) {
        return diagnostics.build(
                AnalysisCodes.TYPE_TOO_LARGE,
                span,
                AnalysisCodes.TYPE_TOO_LARGE.template().bind(Arg.number("limit", tooLarge.limit())))
                .primaryLabel(TOO_LARGE_LABEL.bind())
                .emitError();
    }

    /**
     * Applies the printer and names a broken null-return contract.
     *
     * @param <T> the language's type representation
     * @param printer the type renderer
     * @param type the component to render
     * @return the non-null rendered text
     * @throws NullPointerException if the printer returns {@code null}
     */
    @NotNull
    private static <T> String print(@NotNull final Function<? super T, String> printer, @NotNull final T type) {
        final String rendered = printer.apply(type);
        if (rendered == null) {
            throw new NullPointerException("printer returned null");
        }
        return rendered;
    }
}
