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

package de.splatgames.aether.nodes.analysis;

import de.splatgames.aether.nodes.analysis.internal.SymbolContracts;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticBuilder;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * Converts name-resolution failures into bounded framework diagnostics.
 *
 * <h2>Usage</h2>
 * A language supplies source spans from its symbol model while the helpers provide stable codes, wording and child
 * ordering. Missing suggestions and user callbacks are evaluated before a diagnostic builder is registered. A throwing
 * lazy supplier, accessor or callback therefore leaves the collector unchanged rather than leaking a builder.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=analysisResolutionDiagnostics :
 * final SourceMap sources = SourceMap.create();
 * final SourceUnit unit = sources.addRoot(SourceText.of("main.calc", "length lenght"));
 * final Var length = new Var(Name.of("length"), Ns.VALUE);
 * final Resolution.NotFound<Var> missing =
 *         new Resolution.NotFound<>(Name.of("lenght"), List.of(length));
 * final Diagnostics diagnostics = Diagnostics.create();
 * final ErrorReported proof = ResolutionDiagnostics.notFound(
 *         diagnostics, unit.span(7, 13), Ns.VALUE, missing, symbol -> unit.span(0, 6));
 * final Diagnostic diagnostic = diagnostics.finish().all().getFirst();
 * return diagnostic.code() + " " + diagnostics.vouchesFor(proof);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Bounds and ordering</h2>
 * At most {@link #MAX_LISTED} suggestions or candidates receive individual labels and notes. Any remainder is reported
 * by one count note. Labels precede child notes, and both preserve result order.
 *
 * <h2>Thread safety</h2>
 * The helpers are stateless and thread-safe. The supplied collector remains confined to its owning thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Resolution
 */
public final class ResolutionDiagnostics {

    /**
     * Maximum suggestions or candidates described individually.
     */
    public static final int MAX_LISTED = 16;

    /**
     * Primary duplicate label.
     */
    @NotNull
    private static final MessageTemplate DUPLICATE_PRIMARY = MessageTemplate.of("{name} redefined here");

    /**
     * Previous duplicate declaration label.
     */
    @NotNull
    private static final MessageTemplate DUPLICATE_EXISTING =
            MessageTemplate.of("previous definition of {name} here");

    /**
     * Primary missing-name label.
     */
    @NotNull
    private static final MessageTemplate NOT_FOUND_PRIMARY = MessageTemplate.of("not found in this scope");

    /**
     * Location-bearing similar-name label.
     */
    @NotNull
    private static final MessageTemplate NOT_FOUND_SIMILAR =
            MessageTemplate.of("similarly named {namespace} {suggestion} defined here");

    /**
     * Similar-name help child.
     */
    @NotNull
    private static final MessageTemplate NOT_FOUND_HELP =
            MessageTemplate.of("a {namespace} with a similar name exists: {suggestion}");

    /**
     * Omitted similar-name count child.
     */
    @NotNull
    private static final MessageTemplate NOT_FOUND_MORE =
            MessageTemplate.of("and {count} more similar names");

    /**
     * Primary ambiguity label.
     */
    @NotNull
    private static final MessageTemplate AMBIGUOUS_PRIMARY = MessageTemplate.of("ambiguous name");

    /**
     * Location-bearing ambiguity child.
     */
    @NotNull
    private static final MessageTemplate AMBIGUOUS_LOCATED =
            MessageTemplate.of("{name} could refer to the {namespace} defined here");

    /**
     * Locationless ambiguity child.
     */
    @NotNull
    private static final MessageTemplate AMBIGUOUS_LOCATIONLESS =
            MessageTemplate.of("{name} could refer to a {namespace} without a source location");

    /**
     * Omitted ambiguity count child.
     */
    @NotNull
    private static final MessageTemplate AMBIGUOUS_MORE = MessageTemplate.of("and {count} more candidates");

    /**
     * Prevents construction of the static conversion container.
     */
    private ResolutionDiagnostics() {
    }

    /**
     * Emits {@code AN0520} for a rejected duplicate declaration.
     *
     * <p>The rejected span receives {@code {name} redefined here}; the existing span receives
     * {@code previous definition of {name} here}. Both labels are retained when the spans are equal.
     *
     * @param diagnostics the open collector
     * @param rejected the rejected declaration span
     * @param existing the prior declaration span
     * @param name the duplicate name
     * @return the non-null error proof
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the collector is finished
     */
    @NotNull
    public static ErrorReported duplicate(@NotNull final Diagnostics diagnostics,
            @NotNull final Span rejected,
            @NotNull final Span existing,
            @NotNull final Name name) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(rejected, "rejected");
        Objects.requireNonNull(existing, "existing");
        Objects.requireNonNull(name, "name");
        final String text = name.text();
        final Message headline = AnalysisCodes.DUPLICATE_DEFINITION.template().bind(Arg.code("name", text));
        final Message primary = DUPLICATE_PRIMARY.bind(Arg.code("name", text));
        final Label previous = Label.secondary(existing, DUPLICATE_EXISTING.bind(Arg.code("name", text)));

        return diagnostics.build(AnalysisCodes.DUPLICATE_DEFINITION, rejected, headline)
                .primaryLabel(primary)
                .label(previous)
                .emitError();
    }

    /**
     * Emits {@code AN0521} for an unresolved name.
     *
     * <p>The reference receives {@code not found in this scope}. Each listed suggestion receives a secondary label when
     * it has a span and always receives help naming its own namespace. Suggestions beyond {@link #MAX_LISTED} are
     * represented by one count note.
     *
     * @param <S> the symbol type
     * @param diagnostics the open collector
     * @param reference the unresolved reference span
     * @param namespace the namespace requested by lookup
     * @param result the missing-name result
     * @param spanOf the optional source-span lookup for suggested symbols
     * @return the non-null error proof
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if a namespace or symbol breaks its SPI contract or the collector is finished
     */
    @NotNull
    public static <S extends Symbol> ErrorReported notFound(@NotNull final Diagnostics diagnostics,
            @NotNull final Span reference,
            @NotNull final Namespace namespace,
            @NotNull final Resolution.NotFound<S> result,
            @NotNull final Function<? super S, @Nullable Span> spanOf) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(reference, "reference");
        Objects.requireNonNull(namespace, "namespace");
        Objects.requireNonNull(result, "result");
        Objects.requireNonNull(spanOf, "spanOf");
        final String requestedPhrase = namespacePhrase(namespace);
        final List<S> suggestions = List.copyOf(result.suggestions());
        final int listed = Math.min(suggestions.size(), MAX_LISTED);
        final List<Label> labels = new ArrayList<>(listed);
        final List<Note> notes = new ArrayList<>(listed + 1);
        for (int index = 0; index < listed; index++) {
            final S suggestion = suggestions.get(index);
            final Name suggestionName = SymbolContracts.requireName(suggestion);
            final Namespace suggestionNamespace = SymbolContracts.requireNamespace(suggestion);
            final String phrase = namespacePhrase(suggestionNamespace);
            final Span span = spanOf.apply(suggestion);
            if (span != null) {
                labels.add(Label.secondary(span, NOT_FOUND_SIMILAR.bind(
                        Arg.text("namespace", phrase),
                        Arg.code("suggestion", suggestionName.text()))));
            }
            notes.add(Note.of(NoteKind.HELP, NOT_FOUND_HELP.bind(
                    Arg.text("namespace", phrase),
                    Arg.code("suggestion", suggestionName.text())), List.of()));
        }
        if (suggestions.size() > MAX_LISTED) {
            notes.add(Note.of(NoteKind.NOTE, NOT_FOUND_MORE.bind(
                    Arg.number("count", suggestions.size() - MAX_LISTED)), List.of()));
        }
        final Message headline = AnalysisCodes.NAME_NOT_FOUND.template().bind(
                Arg.text("namespace", requestedPhrase), Arg.code("name", result.name().text()));
        final Message primary = NOT_FOUND_PRIMARY.bind();

        final DiagnosticBuilder builder = diagnostics.build(AnalysisCodes.NAME_NOT_FOUND, reference, headline)
                .primaryLabel(primary);
        for (final Label label : labels) {
            final DiagnosticBuilder sameBuilder = builder.label(label);
        }
        for (final Note note : notes) {
            final DiagnosticBuilder sameBuilder = builder.child(note);
        }
        return builder.emitError();
    }

    /**
     * Emits {@code AN0522} for equal-precedence declarations.
     *
     * <p>The reference receives {@code ambiguous name}. Each listed candidate receives a note with a primary source
     * label, or a locationless note stating that no source location exists. Remaining candidates share one count note.
     *
     * @param <S> the symbol type
     * @param diagnostics the open collector
     * @param reference the ambiguous reference span
     * @param result the ordered ambiguous candidates
     * @param spanOf the optional source-span lookup for candidate symbols
     * @return the non-null error proof
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if a symbol breaks its SPI contract or the collector is finished
     */
    @NotNull
    public static <S extends Symbol> ErrorReported ambiguous(@NotNull final Diagnostics diagnostics,
            @NotNull final Span reference,
            @NotNull final Resolution.Ambiguous<S> result,
            @NotNull final Function<? super S, @Nullable Span> spanOf) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(reference, "reference");
        Objects.requireNonNull(result, "result");
        Objects.requireNonNull(spanOf, "spanOf");
        final List<S> candidates = result.candidates();
        final int listed = Math.min(candidates.size(), MAX_LISTED);
        final List<Note> notes = new ArrayList<>(listed + 1);
        String firstName = null;
        for (int index = 0; index < listed; index++) {
            final S candidate = candidates.get(index);
            final Name candidateName = SymbolContracts.requireName(candidate);
            final Namespace candidateNamespace = SymbolContracts.requireNamespace(candidate);
            final String phrase = namespacePhrase(candidateNamespace);
            final Span span = spanOf.apply(candidate);
            if (firstName == null) {
                firstName = candidateName.text();
            }
            if (span == null) {
                notes.add(Note.of(NoteKind.NOTE, AMBIGUOUS_LOCATIONLESS.bind(
                        Arg.code("name", candidateName.text()), Arg.text("namespace", phrase)), List.of()));
            } else {
                notes.add(Note.of(NoteKind.NOTE, AMBIGUOUS_LOCATED.bind(
                        Arg.code("name", candidateName.text()), Arg.text("namespace", phrase)),
                        List.of(Label.primary(span))));
            }
        }
        if (candidates.size() > MAX_LISTED) {
            notes.add(Note.of(NoteKind.NOTE, AMBIGUOUS_MORE.bind(
                    Arg.number("count", candidates.size() - MAX_LISTED)), List.of()));
        }
        final Message headline = AnalysisCodes.AMBIGUOUS_NAME.template().bind(
                Arg.code("name", Objects.requireNonNull(firstName, "firstName")));
        final Message primary = AMBIGUOUS_PRIMARY.bind();

        final DiagnosticBuilder builder = diagnostics.build(AnalysisCodes.AMBIGUOUS_NAME, reference, headline)
                .primaryLabel(primary);
        for (final Note note : notes) {
            final DiagnosticBuilder sameBuilder = builder.child(note);
        }
        return builder.emitError();
    }

    /**
     * Emits {@code AN0523} for a declaration denied by visibility rules.
     *
     * <p>The reference receives an unlabeled primary location. The headline includes the symbol's namespace, name and
     * the language-provided denial reason.
     *
     * @param <S> the symbol type
     * @param diagnostics the open collector
     * @param reference the inaccessible reference span
     * @param result the inaccessible declaration and reason
     * @return the non-null error proof
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the symbol breaks its SPI contract or the collector is finished
     */
    @NotNull
    public static <S extends Symbol> ErrorReported inaccessible(@NotNull final Diagnostics diagnostics,
            @NotNull final Span reference,
            @NotNull final Resolution.Inaccessible<S> result) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(reference, "reference");
        Objects.requireNonNull(result, "result");
        final S symbol = result.symbol();
        final Name name = SymbolContracts.requireName(symbol);
        final Namespace namespace = SymbolContracts.requireNamespace(symbol);
        final String phrase = namespacePhrase(namespace);
        final Message headline = AnalysisCodes.INACCESSIBLE_NAME.template().bind(
                Arg.text("namespace", phrase),
                Arg.code("name", name.text()),
                Arg.text("reason", result.reason()));

        return diagnostics.build(AnalysisCodes.INACCESSIBLE_NAME, reference, headline).emitError();
    }

    /**
     * Reads and validates a namespace's human-readable phrase.
     *
     * @param namespace the namespace to inspect
     * @return the non-empty phrase
     * @throws IllegalStateException if the accessor returns {@code null} or an empty string
     */
    @NotNull
    private static String namespacePhrase(@NotNull final Namespace namespace) {
        final String phrase = namespace.displayName();
        if (phrase == null || phrase.isEmpty()) {
            throw new IllegalStateException(SymbolContracts.describe(namespace) + " returned an empty displayName()");
        }
        return phrase;
    }
}
