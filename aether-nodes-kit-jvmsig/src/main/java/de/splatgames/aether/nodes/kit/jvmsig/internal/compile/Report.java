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

package de.splatgames.aether.nodes.kit.jvmsig.internal.compile;

import de.splatgames.aether.nodes.diagnostic.EditDistance;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticBuilder;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kit.jvmsig.KitJvmsigCodes;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Centralizes kit diagnostic spans, bounded source renderings, help text, and suggestions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class Report {

    /**
     * Open per-call collector.
     */
    @NotNull
    private final Diagnostics diagnostics;

    /**
     * Unit whose offsets are used by parsed syntax.
     */
    @NotNull
    private final SourceUnit unit;

    /**
     * Creates a diagnostic reporter for one source unit.
     *
     * @param diagnostics open per-call collector
     * @param unit signature source unit
     * @throws NullPointerException if an argument is {@code null}
     */
    public Report(@NotNull final Diagnostics diagnostics, @NotNull final SourceUnit unit) {
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        this.unit = Objects.requireNonNull(unit, "unit");
    }

    /**
     * Reports whether an error or bug has already been accepted.
     *
     * @return {@code true} when the collector currently contains an error
     */
    public boolean hasErrors() {
        return this.diagnostics.hasErrors();
    }

    /**
     * Emits one coded diagnostic on an exact source range.
     *
     * @param code diagnostic code
     * @param start inclusive unit offset
     * @param end exclusive unit offset
     * @param args complete message arguments
     * @throws NullPointerException if a reference argument is {@code null}
     */
    public void emit(@NotNull final KitJvmsigCodes code,
            final int start,
            final int end,
            @NotNull final Arg... args) {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(args, "args");
        this.diagnostics.report(code, this.span(start, end), args);
    }

    /**
     * Emits {@code AN1075} and attaches import guidance and an optional spelling suggestion.
     *
     * @param name written type name
     * @param start inclusive name offset
     * @param end exclusive name offset
     * @param candidates deterministic candidate spellings
     * @throws NullPointerException if {@code name} or {@code candidates} is {@code null}
     */
    @SuppressWarnings("CheckReturnValue")
    public void unresolved(@NotNull final String name,
            final int start,
            final int end,
            @NotNull final Iterable<String> candidates) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(candidates, "candidates");
        final Span span = this.span(start, end);
        final DiagnosticBuilder builder = this.diagnostics.build(
                        KitJvmsigCodes.UNRESOLVED_TYPE,
                        span,
                        KitJvmsigCodes.UNRESOLVED_TYPE.template().bind(Arg.type("name", name)))
                .help("import it or write its fully qualified name");
        final String suggestion = EditDistance.bestMatch(name, candidates);
        if (suggestion != null && !suggestion.equals(name)) {
            builder.suggestReplace(span, suggestion, "a type with a similar name exists");
        }
        builder.emit();
    }

    /**
     * Emits {@code AN1076} with the class-oracle configuration guidance.
     *
     * @param sourceName written dotted name
     * @param binaryName inferred dotted binary name
     * @param start inclusive name offset
     * @param end exclusive name offset
     * @throws NullPointerException if {@code sourceName} or {@code binaryName} is {@code null}
     */
    @SuppressWarnings("CheckReturnValue")
    public void assumed(@NotNull final String sourceName,
            @NotNull final String binaryName,
            final int start,
            final int end) {
        final Span span = this.span(start, end);
        this.diagnostics.build(
                        KitJvmsigCodes.ASSUMED_CLASS,
                        span,
                        KitJvmsigCodes.ASSUMED_CLASS.template().bind(
                                Arg.type("name", Objects.requireNonNull(sourceName, "sourceName")),
                                Arg.type("binary", Objects.requireNonNull(binaryName, "binaryName"))))
                .help("configure a ClassOracle that knows this class, or write nested classes with $")
                .emit();
    }

    /**
     * Emits {@code AN1070} with the JVM slot-accounting note.
     *
     * @param slots total slots required
     * @param start first overflowing parameter start
     * @param end first overflowing parameter end
     */
    @SuppressWarnings("CheckReturnValue")
    public void tooManyParameterSlots(final long slots, final int start, final int end) {
        this.diagnostics.build(
                        KitJvmsigCodes.TOO_MANY_PARAMETER_SLOTS,
                        this.span(start, end),
                        KitJvmsigCodes.TOO_MANY_PARAMETER_SLOTS.template().bind(Arg.number("slots", slots)))
                .note("long and double parameters use two slots; instance methods and constructors also pass this")
                .emitError();
    }

    /**
     * Emits {@code AN1090} with configuration guidance.
     *
     * @param className dotted declaring-class name
     * @param start signature start
     * @param end signature end
     * @throws NullPointerException if {@code className} is {@code null}
     */
    @SuppressWarnings("CheckReturnValue")
    public void unknownConstructorShape(@NotNull final String className,
            final int start,
            final int end) {
        this.diagnostics.build(
                        KitJvmsigCodes.UNKNOWN_CONSTRUCTOR_SHAPE,
                        this.span(start, end),
                        KitJvmsigCodes.UNKNOWN_CONSTRUCTOR_SHAPE.template().bind(
                                Arg.type("class", Objects.requireNonNull(className, "className"))))
                .help("set the constructor shape in the signature context")
                .emit();
    }

    /**
     * Emits {@code AN1083} with the first declaration as a secondary label.
     *
     * @param name repeated formal name
     * @param start repeated-name start
     * @param end repeated-name end
     * @param firstStart first declaration start
     * @param firstEnd first declaration end
     */
    @SuppressWarnings("CheckReturnValue")
    public void duplicateTypeParameter(@NotNull final String name,
            final int start,
            final int end,
            final int firstStart,
            final int firstEnd) {
        this.diagnostics.build(
                        KitJvmsigCodes.DUPLICATE_TYPE_PARAMETER,
                        this.span(start, end),
                        KitJvmsigCodes.DUPLICATE_TYPE_PARAMETER.template().bind(Arg.type("name", name)))
                .secondary(this.span(firstStart, firstEnd), "first declared here")
                .emitError();
    }

    /**
     * Emits one cyclic-bound diagnostic with the remaining cycle members as secondary labels.
     *
     * @param name declaration-order first member name
     * @param start first member start
     * @param end first member end
     * @param otherRanges remaining member ranges as alternating start/end values
     * @throws NullPointerException if {@code name} or {@code otherRanges} is {@code null}
     */
    @SuppressWarnings("CheckReturnValue")
    public void cyclicTypeParameter(@NotNull final String name,
            final int start,
            final int end,
            @NotNull final List<Integer> otherRanges) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(otherRanges, "otherRanges");
        final DiagnosticBuilder builder = this.diagnostics.build(
                KitJvmsigCodes.CYCLIC_TYPE_PARAMETER_BOUNDS,
                this.span(start, end),
                KitJvmsigCodes.CYCLIC_TYPE_PARAMETER_BOUNDS.template().bind(Arg.type("name", name)));
        for (int index = 0; index + 1 < otherRanges.size(); index += 2) {
            builder.secondary(this.span(otherRanges.get(index), otherRanges.get(index + 1)), "part of the cycle");
        }
        builder.emitError();
    }

    /**
     * Emits {@code AN1097} with actionable direct-supertype guidance.
     *
     * @param typeText bounded written type
     * @param help correction guidance
     * @param start inclusive type start
     * @param end exclusive type end
     * @throws NullPointerException if {@code typeText} or {@code help} is {@code null}
     */
    @SuppressWarnings("CheckReturnValue")
    public void invalidSupertype(@NotNull final String typeText,
            @NotNull final String help,
            final int start,
            final int end) {
        this.diagnostics.build(
                        KitJvmsigCodes.INVALID_SUPERTYPE,
                        this.span(start, end),
                        KitJvmsigCodes.INVALID_SUPERTYPE.template().bind(
                                Arg.type("type", Objects.requireNonNull(typeText, "typeText"))))
                .help(Objects.requireNonNull(help, "help"))
                .emitError();
    }

    /**
     * Emits {@code AN1098} for a class/interface placement mismatch.
     *
     * @param typeText bounded written type
     * @param actual actual kind phrase
     * @param required required kind phrase
     * @param start inclusive type start
     * @param end exclusive type end
     * @throws NullPointerException if a text argument is {@code null}
     */
    public void supertypeKind(@NotNull final String typeText,
            @NotNull final String actual,
            @NotNull final String required,
            final int start,
            final int end) {
        this.emit(KitJvmsigCodes.SUPERTYPE_KIND_MISMATCH, start, end,
                Arg.type("type", Objects.requireNonNull(typeText, "typeText")),
                Arg.text("actual", Objects.requireNonNull(actual, "actual")),
                Arg.text("required", Objects.requireNonNull(required, "required")));
    }

    /**
     * Emits {@code AN1099} with the first erased-equivalent interface as a secondary label.
     *
     * @param typeText bounded repeated type
     * @param start repeated type start
     * @param end repeated type end
     * @param firstStart first type start
     * @param firstEnd first type end
     * @throws NullPointerException if {@code typeText} is {@code null}
     */
    @SuppressWarnings("CheckReturnValue")
    public void duplicateSuperinterface(@NotNull final String typeText,
            final int start,
            final int end,
            final int firstStart,
            final int firstEnd) {
        this.diagnostics.build(
                        KitJvmsigCodes.DUPLICATE_SUPERINTERFACE,
                        this.span(start, end),
                        KitJvmsigCodes.DUPLICATE_SUPERINTERFACE.template().bind(
                                Arg.type("type", Objects.requireNonNull(typeText, "typeText"))))
                .secondary(this.span(firstStart, firstEnd), "first listed here")
                .emitError();
    }

    /**
     * Returns bounded Java-like source text for a syntax range.
     *
     * @param start inclusive unit offset
     * @param end exclusive unit offset
     * @return whitespace-collapsed text no longer than 128 UTF-16 code units
     */
    @NotNull
    public String typeText(final int start, final int end) {
        final String source = this.unit.text().slice(start, end);
        final StringBuilder collapsed = new StringBuilder(Math.min(source.length(), 128));
        boolean whitespace = false;
        boolean truncated = false;
        for (int index = 0; index < source.length();) {
            final int codePoint = source.codePointAt(index);
            final int codePointLength = Character.charCount(codePoint);
            if (Character.isWhitespace(codePoint)) {
                whitespace = collapsed.length() > 0;
                index += codePointLength;
                continue;
            }
            final int required = codePointLength + (whitespace ? 1 : 0);
            if (collapsed.length() + required > 128) {
                truncated = true;
                break;
            }
            if (whitespace) {
                collapsed.append(' ');
            }
            collapsed.appendCodePoint(codePoint);
            whitespace = false;
            index += codePointLength;
        }
        if (truncated) {
            final int lastCodePoint = collapsed.offsetByCodePoints(collapsed.length(), -1);
            collapsed.delete(lastCodePoint, collapsed.length());
            collapsed.append('…');
        }
        return collapsed.toString();
    }

    /**
     * Joins candidates with English list punctuation in their existing order.
     *
     * @param candidates candidates to join
     * @return empty text, one item, or an {@code and}-joined list
     * @throws NullPointerException if {@code candidates} is {@code null}
     */
    @NotNull
    public static String candidateList(@NotNull final List<String> candidates) {
        Objects.requireNonNull(candidates, "candidates");
        if (candidates.isEmpty()) {
            return "";
        }
        if (candidates.size() == 1) {
            return candidates.getFirst();
        }
        final List<String> head = new ArrayList<>(candidates.subList(0, candidates.size() - 1));
        return String.join(", ", head) + " and " + candidates.getLast();
    }

    /**
     * Creates one exact primary span.
     *
     * @param start inclusive unit offset
     * @param end exclusive unit offset
     * @return a span in the reporter's unit
     */
    @NotNull
    private Span span(final int start, final int end) {
        return Span.of(this.unit.id(), start, end);
    }
}
