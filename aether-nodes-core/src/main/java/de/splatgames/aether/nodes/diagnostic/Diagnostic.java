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

import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.source.Span;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Debug;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Carries one immutable diagnostic with structured text, locations, children, fixes and metadata.
 *
 * <p>A diagnostic may be locationless. Once any labels are present, at least one must be primary; the first primary
 * label is the anchor used for sorting and compact display. Codes are optional and retired codes cannot be emitted.
 * Notes are flat child messages and each suggestion represents one fix alternative.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=reportError :
 * final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("expected a number"))
 *         .primary(span, "not a number")
 *         .help("write an integer literal")
 *         .build();
 * return diagnostic.toString();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Payload and identity</h2>
 * An optional payload contains at most 65,536 UTF-16 units. Equality includes severity, code, message, ordered child
 * collections, tags and payload, but excludes {@link #creationSite()} because that value is debugging provenance. The
 * cached hash uses the code id rather than an enum identity hash and is deterministic across runs.
 *
 * <h2>Thread safety and cost</h2>
 * Built instances are immutable and thread-safe. Collection accessors expose unmodifiable snapshots. Anchor lookup is
 * linear in the usually small label count. {@link #toString()} is bounded to 256 UTF-16 units and never dumps children.
 * A {@link Builder} is single-use and confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DiagnosticList
 * @see Reportable
 */
@Debug.Renderer(text = "toString()")
public final class Diagnostic {

    /**
     * Maximum payload length in UTF-16 units.
     */
    private static final int MAX_PAYLOAD_LENGTH = 65_536;

    /**
     * Maximum compact debug string length.
     */
    private static final int MAX_TO_STRING_LENGTH = 256;

    /**
     * Effective severity after policy application.
     */
    @NotNull
    private final Severity severity;

    /**
     * Optional stable code.
     */
    @Nullable
    private final DiagnosticCode code;

    /**
     * Structured headline.
     */
    @NotNull
    private final Message message;

    /**
     * Labels in insertion order.
     */
    @NotNull
    private final List<Label> labels;

    /**
     * Flat note and help children in insertion order.
     */
    @NotNull
    private final List<Note> notes;

    /**
     * Fix alternatives in insertion order.
     */
    @NotNull
    private final List<Suggestion> suggestions;

    /**
     * Evaluation frames in innermost-first insertion order.
     */
    @NotNull
    private final List<TraceFrame> trace;

    /**
     * Standardized tags in enum declaration order.
     */
    @NotNull
    private final Set<DiagnosticTag> tags;

    /**
     * Optional machine-readable payload.
     */
    @Nullable
    private final String payload;

    /**
     * Optional debug-only construction site excluded from equality.
     */
    @Nullable
    private final String creationSite;

    /**
     * Lazily computed deterministic hash, with zero meaning not computed.
     */
    private volatile int hash;

    /**
     * Copies a validated builder into final compact collection forms.
     *
     * @param builder the consumed builder
     */
    private Diagnostic(@NotNull final Builder builder) {
        this.severity = builder.severity;
        this.code = builder.code;
        this.message = builder.message;
        this.labels = immutableList(builder.labels);
        this.notes = immutableList(builder.notes);
        this.suggestions = immutableList(builder.suggestions);
        this.trace = immutableList(builder.trace);
        this.tags = immutableTags(builder.tags);
        this.payload = builder.payload;
        this.creationSite = builder.creationSite;
    }

    /**
     * Starts a locationless diagnostic with an explicit severity.
     *
     * @param severity the effective severity
     * @param message the structured headline
     * @return a new single-use builder
     * @throws NullPointerException if {@code severity} or {@code message} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_, _ -> new", pure = true)
    public static Builder builder(@NotNull final Severity severity, @NotNull final Message message) {
        return new Builder(severity, null, message);
    }

    /**
     * Starts a locationless diagnostic using a code's default severity.
     *
     * @param code the optional-code declaration to emit
     * @param message the structured headline
     * @return a new single-use builder carrying the code
     * @throws NullPointerException if {@code code} or {@code message} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_, _ -> new", pure = true)
    public static Builder builder(@NotNull final DiagnosticCode code, @NotNull final Message message) {
        Objects.requireNonNull(code, "code");
        return new Builder(code.defaultSeverity(), code, message);
    }

    /**
     * Creates an error anchored by one unlabeled primary span.
     *
     * @param span the primary source location
     * @param message the literal headline
     * @return a new error diagnostic
     * @throws NullPointerException if {@code span} or {@code message} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static Diagnostic error(@NotNull final Span span, @NotNull final String message) {
        return builder(Severity.ERROR, Message.text(message)).label(Label.primary(span)).build();
    }

    /**
     * Creates a warning anchored by one unlabeled primary span.
     *
     * @param span the primary source location
     * @param message the literal headline
     * @return a new warning diagnostic
     * @throws NullPointerException if {@code span} or {@code message} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static Diagnostic warning(@NotNull final Span span, @NotNull final String message) {
        return builder(Severity.WARNING, Message.text(message)).label(Label.primary(span)).build();
    }

    /**
     * Returns the effective diagnostic severity.
     *
     * @return the immutable severity
     */
    @NotNull
    @Contract(pure = true)
    public Severity severity() {
        return this.severity;
    }

    /**
     * Returns the optional stable diagnostic code.
     *
     * @return the code, or {@code null} for an uncoded diagnostic
     */
    @Nullable
    @Contract(pure = true)
    public DiagnosticCode code() {
        return this.code;
    }

    /**
     * Returns the structured headline.
     *
     * @return the immutable message
     */
    @NotNull
    @Contract(pure = true)
    public Message message() {
        return this.message;
    }

    /**
     * Returns labels in insertion order.
     *
     * @return an unmodifiable list, empty for a locationless diagnostic
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Label> labels() {
        return this.labels;
    }

    /**
     * Finds the first primary label.
     *
     * @return the anchor label, or {@code null} for a locationless diagnostic
     */
    @Nullable
    @Contract(pure = true)
    public Label anchor() {
        for (final Label label : this.labels) {
            if (label.isPrimary()) {
                return label;
            }
        }
        return null;
    }

    /**
     * Finds the span of the first primary label.
     *
     * @return the anchor span, or {@code null} for a locationless diagnostic
     */
    @Nullable
    @Contract(pure = true)
    public Span anchorSpan() {
        final Label anchor = this.anchor();
        return anchor == null ? null : anchor.span();
    }

    /**
     * Returns flat note and help children in insertion order.
     *
     * @return an unmodifiable list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Note> notes() {
        return this.notes;
    }

    /**
     * Returns fix alternatives in insertion order.
     *
     * @return an unmodifiable list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Suggestion> suggestions() {
        return this.suggestions;
    }

    /**
     * Returns evaluation frames in innermost-first insertion order.
     *
     * @return an unmodifiable list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<TraceFrame> trace() {
        return this.trace;
    }

    /**
     * Returns tags in enum declaration order regardless of insertion order.
     *
     * @return an unmodifiable enum-set-backed set
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable Set<DiagnosticTag> tags() {
        return this.tags;
    }

    /**
     * Returns optional machine-readable producer data.
     *
     * @return the payload of at most 65,536 UTF-16 units, or {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public String payload() {
        return this.payload;
    }

    /**
     * Returns optional debug-only construction provenance.
     *
     * @return a construction-site description, or {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public String creationSite() {
        return this.creationSite;
    }

    /**
     * Returns a copy with a different effective severity.
     *
     * @param severity the replacement severity
     * @return a new diagnostic preserving every other part
     * @throws NullPointerException if {@code severity} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public Diagnostic withSeverity(@NotNull final Severity severity) {
        final Builder builder = this.toBuilder();
        builder.severity = Objects.requireNonNull(severity, "severity");
        return builder.build();
    }

    /**
     * Returns a copy with different optional debug-only construction provenance.
     *
     * <p>The creation site remains excluded from equality and hashing. Collectors use this copy operation when their
     * reporting policy enables creation-site tracking.
     *
     * @param site the replacement construction site, or {@code null} to clear it
     * @return a new diagnostic preserving every semantic part
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public Diagnostic withCreationSite(@Nullable final String site) {
        return this.toBuilder().creationSite(site).build();
    }

    /**
     * Returns a copy with one flat child appended.
     *
     * @param note the child to append
     * @return a new diagnostic preserving previous child order
     * @throws NullPointerException if {@code note} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public Diagnostic withNote(@NotNull final Note note) {
        return this.toBuilder().child(note).build();
    }

    /**
     * Returns a copy with one label appended and revalidates the primary-label invariant.
     *
     * @param label the label to append
     * @return a new diagnostic
     * @throws NullPointerException if {@code label} is {@code null}
     * @throws IllegalArgumentException if the resulting non-empty list has no primary label
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public Diagnostic withLabel(@NotNull final Label label) {
        return this.toBuilder().label(label).build();
    }

    /**
     * Returns a copy whose complete suggestion list is replaced.
     *
     * @param suggestions fix alternatives in presentation order
     * @return a new diagnostic
     * @throws NullPointerException if {@code suggestions} or an element is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public Diagnostic withSuggestions(@NotNull final List<Suggestion> suggestions) {
        Objects.requireNonNull(suggestions, "suggestions");
        final Builder builder = this.toBuilder();
        builder.suggestions = new ArrayList<>(suggestions.size());
        for (int index = 0; index < suggestions.size(); index++) {
            builder.suggestions.add(Objects.requireNonNull(suggestions.get(index), "suggestions[" + index + "]"));
        }
        return builder.build();
    }

    /**
     * Creates a single-use builder prefilled with every retained part, including the creation site.
     *
     * @return a new independent builder
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "-> new", pure = true)
    public Builder toBuilder() {
        final Builder builder = new Builder(this.severity, this.code, this.message);
        builder.labels = mutableCopy(this.labels);
        builder.notes = mutableCopy(this.notes);
        builder.suggestions = mutableCopy(this.suggestions);
        builder.trace = mutableCopy(this.trace);
        builder.tags = this.tags.isEmpty() ? null : EnumSet.copyOf(this.tags);
        builder.payload = this.payload;
        builder.creationSite = this.creationSite;
        return builder;
    }

    /**
     * Compares all semantic parts while excluding creation-site debugging provenance.
     *
     * @param other the candidate value
     * @return {@code true} when every semantic part is equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final Diagnostic diagnostic
                && this.severity == diagnostic.severity
                && Objects.equals(this.code, diagnostic.code)
                && this.message.equals(diagnostic.message)
                && this.labels.equals(diagnostic.labels)
                && this.notes.equals(diagnostic.notes)
                && this.suggestions.equals(diagnostic.suggestions)
                && this.trace.equals(diagnostic.trace)
                && this.tags.equals(diagnostic.tags)
                && Objects.equals(this.payload, diagnostic.payload));
    }

    /**
     * Returns a lazily cached deterministic structural hash excluding the creation site.
     *
     * @return a stable non-zero membership hash
     */
    @Override
    @SuppressWarnings("EnumOrdinal")
    public int hashCode() {
        int result = this.hash;
        if (result != 0) {
            return result;
        }
        result = this.severity.ordinal();
        result = 31 * result + (this.code == null ? 0 : this.code.id().hashCode());
        result = 31 * result + this.message.hashCode();
        result = 31 * result + this.labels.hashCode();
        result = 31 * result + this.notes.hashCode();
        result = 31 * result + this.suggestions.hashCode();
        result = 31 * result + this.trace.hashCode();
        result = 31 * result + tagHash(this.tags);
        result = 31 * result + Objects.hashCode(this.payload);
        if (result == 0) {
            result = 1;
        }
        this.hash = result;
        return result;
    }

    /**
     * Returns a bounded summary with severity, optional code, raw headline, anchor and child counts.
     *
     * @return a summary of at most 256 UTF-16 units that never splits a surrogate pair
     */
    @NotNull
    @Override
    public String toString() {
        final StringBuilder result = new StringBuilder();
        result.append(this.severity.label());
        if (this.code != null) {
            result.append('[').append(this.code.id()).append(']');
        }
        result.append(' ').append(this.message.toRawString());
        final Span anchor = this.anchorSpan();
        if (anchor != null) {
            result.append(" @").append(anchor);
        }
        final List<String> counts = new ArrayList<>(5);
        final int additionalLabels = this.labels.size() - (anchor == null ? 0 : 1);
        if (additionalLabels != 0) {
            counts.add("+" + additionalLabels + " label" + (additionalLabels == 1 ? "" : "s"));
        }
        addCount(counts, this.notes.size(), "note");
        addCount(counts, this.suggestions.size(), "suggestion");
        addCount(counts, this.trace.size(), "frame");
        addCount(counts, this.tags.size(), "tag");
        if (!counts.isEmpty()) {
            result.append(" (").append(String.join(", ", counts)).append(')');
        }
        return truncate(result.toString(), MAX_TO_STRING_LENGTH);
    }

    /**
     * Adds one non-zero singular or plural count phrase.
     *
     * @param counts the phrase list
     * @param count the item count
     * @param singular the singular noun
     */
    private static void addCount(@NotNull final List<String> counts, final int count,
                                 @NotNull final String singular) {
        if (count != 0) {
            counts.add(count + " " + singular + (count == 1 ? "" : "s"));
        }
    }

    /**
     * Hashes standardized tags in declaration order without enum identity hashes.
     *
     * @param tags the standardized tags
     * @return a deterministic structural tag hash
     */
    private static int tagHash(@NotNull final Set<DiagnosticTag> tags) {
        int result = 0;
        for (final DiagnosticTag tag : tags) {
            result = 31 * result + tag.name().hashCode();
        }
        return result;
    }

    /**
     * Copies tags into an unmodifiable enum-set-backed representation.
     *
     * @param tags the mutable builder tags, or {@code null} when none were added
     * @return an unmodifiable enum-set-backed copy
     */
    @NotNull
    private static Set<DiagnosticTag> immutableTags(@Nullable final EnumSet<DiagnosticTag> tags) {
        final EnumSet<DiagnosticTag> copy = tags == null ? EnumSet.noneOf(DiagnosticTag.class) : EnumSet.copyOf(tags);
        return Collections.unmodifiableSet(copy);
    }

    /**
     * Creates the compact immutable representation selected by list cardinality.
     *
     * @param <T> the element type
     * @param values a mutable list or {@code null} when no value was added
     * @return a shared empty list, singleton list or copied larger list
     */
    @NotNull
    private static <T> List<T> immutableList(@Nullable final List<T> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        if (values.size() == 1) {
            return List.of(values.getFirst());
        }
        return List.copyOf(values);
    }

    /**
     * Copies a non-empty immutable list for a builder while preserving lazy allocation for empty input.
     *
     * @param <T> the element type
     * @param values the immutable values
     * @return a mutable copy, or {@code null} when empty
     */
    @Nullable
    private static <T> List<T> mutableCopy(@NotNull final List<T> values) {
        return values.isEmpty() ? null : new ArrayList<>(values);
    }

    /**
     * Truncates text with three ASCII dots without splitting a surrogate pair.
     *
     * @param value the text to bound
     * @param maximum the maximum result length
     * @return the unchanged value or a bounded prefix ending in {@code ...}
     */
    @NotNull
    private static String truncate(@NotNull final String value, final int maximum) {
        if (value.length() <= maximum) {
            return value;
        }
        int end = maximum - 3;
        if (Character.isHighSurrogate(value.charAt(end - 1)) && Character.isLowSurrogate(value.charAt(end))) {
            end--;
        }
        return value.substring(0, end) + "...";
    }

    /**
     * Accumulates one diagnostic and consumes itself exactly once at {@link #build()}.
     *
     * <p>Lists allocate lazily. Every mutator and a repeated build throw after the first build call, including when the
     * first call reports an invariant violation. Instances are confined to one thread.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @CheckReturnValue
    public static final class Builder {

        /**
         * Effective severity, replaced internally by immutable copy operations.
         */
        @NotNull
        private Severity severity;

        /**
         * Optional code, validated for retirement at build time.
         */
        @Nullable
        private DiagnosticCode code;

        /**
         * Immutable headline.
         */
        @NotNull
        private final Message message;

        /**
         * Lazily allocated labels.
         */
        @Nullable
        private List<Label> labels;

        /**
         * Lazily allocated note and help children.
         */
        @Nullable
        private List<Note> notes;

        /**
         * Lazily allocated fix alternatives.
         */
        @Nullable
        private List<Suggestion> suggestions;

        /**
         * Lazily allocated trace frames.
         */
        @Nullable
        private List<TraceFrame> trace;

        /**
         * Lazily allocated idempotent standardized tags.
         */
        @Nullable
        private EnumSet<DiagnosticTag> tags;

        /**
         * Optional machine-readable payload.
         */
        @Nullable
        private String payload;

        /**
         * Optional debug-only construction site.
         */
        @Nullable
        private String creationSite;

        /**
         * Whether build has consumed the builder.
         */
        private boolean used;

        /**
         * Creates the initial locationless state.
         *
         * @param severity the effective severity
         * @param code the optional code
         * @param message the structured headline
         * @throws NullPointerException if {@code severity} or {@code message} is {@code null}
         */
        private Builder(@NotNull final Severity severity, @Nullable final DiagnosticCode code,
                        @NotNull final Message message) {
            this.severity = Objects.requireNonNull(severity, "severity");
            this.code = code;
            this.message = Objects.requireNonNull(message, "message");
        }

        /**
         * Appends a prepared label.
         *
         * @param label the label to append
         * @return this builder
         * @throws NullPointerException if {@code label} is {@code null}
         * @throws IllegalStateException if the builder was already used
         */
        @NotNull
        @Contract("_ -> this")
        public Builder label(@NotNull final Label label) {
            this.checkUnused();
            if (this.labels == null) {
                this.labels = new ArrayList<>();
            }
            this.labels.add(Objects.requireNonNull(label, "label"));
            return this;
        }

        /**
         * Appends a primary label with optional literal text.
         *
         * @param span the primary source location
         * @param message the literal label text, or {@code null} for no label text
         * @return this builder
         * @throws NullPointerException if {@code span} is {@code null}
         * @throws IllegalStateException if the builder was already used
         */
        @NotNull
        @Contract("_, _ -> this")
        public Builder primary(@NotNull final Span span, @Nullable final String message) {
            this.checkUnused();
            return this.label(message == null ? Label.primary(span) : Label.primary(span, message));
        }

        /**
         * Appends a secondary label with required literal text.
         *
         * @param span the supporting source location
         * @param message the literal label text
         * @return this builder
         * @throws NullPointerException if {@code span} or {@code message} is {@code null}
         * @throws IllegalStateException if the builder was already used
         */
        @NotNull
        @Contract("_, _ -> this")
        public Builder secondary(@NotNull final Span span, @NotNull final String message) {
            this.checkUnused();
            return this.label(Label.secondary(span, message));
        }

        /**
         * Appends a locationless explanatory note.
         *
         * @param message the literal note text
         * @return this builder
         * @throws NullPointerException if {@code message} is {@code null}
         * @throws IllegalStateException if the builder was already used
         */
        @NotNull
        @Contract("_ -> this")
        public Builder note(@NotNull final String message) {
            this.checkUnused();
            return this.child(Note.note(message));
        }

        /**
         * Appends locationless help.
         *
         * @param message the literal help text
         * @return this builder
         * @throws NullPointerException if {@code message} is {@code null}
         * @throws IllegalStateException if the builder was already used
         */
        @NotNull
        @Contract("_ -> this")
        public Builder help(@NotNull final String message) {
            this.checkUnused();
            return this.child(Note.help(message));
        }

        /**
         * Appends an explanatory note with one secondary location and no separate label caption.
         *
         * @param span the supporting source location
         * @param message the literal note text
         * @return this builder
         * @throws NullPointerException if {@code span} or {@code message} is {@code null}
         * @throws IllegalStateException if the builder was already used
         */
        @NotNull
        @Contract("_, _ -> this")
        public Builder note(@NotNull final Span span, @NotNull final String message) {
            this.checkUnused();
            return this.child(Note.of(NoteKind.NOTE, Message.text(message),
                    List.of(Label.secondary(span, ""))));
        }

        /**
         * Appends a prepared flat note or help child.
         *
         * @param note the child to append
         * @return this builder
         * @throws NullPointerException if {@code note} is {@code null}
         * @throws IllegalStateException if the builder was already used
         */
        @NotNull
        @Contract("_ -> this")
        public Builder child(@NotNull final Note note) {
            this.checkUnused();
            if (this.notes == null) {
                this.notes = new ArrayList<>();
            }
            this.notes.add(Objects.requireNonNull(note, "note"));
            return this;
        }

        /**
         * Appends a prepared fix alternative.
         *
         * @param suggestion the suggestion to append
         * @return this builder
         * @throws NullPointerException if {@code suggestion} is {@code null}
         * @throws IllegalStateException if the builder was already used
         */
        @NotNull
        @Contract("_ -> this")
        public Builder suggest(@NotNull final Suggestion suggestion) {
            this.checkUnused();
            if (this.suggestions == null) {
                this.suggestions = new ArrayList<>();
            }
            this.suggestions.add(Objects.requireNonNull(suggestion, "suggestion"));
            return this;
        }

        /**
         * Appends a one-edit maybe-incorrect replacement suggestion.
         *
         * @param span the source region to replace
         * @param replacement the exact replacement text
         * @param message the literal suggestion explanation
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if the replacement is a no-op
         * @throws IllegalStateException if the builder was already used
         */
        @NotNull
        @Contract("_, _, _ -> this")
        public Builder suggestReplace(@NotNull final Span span, @NotNull final String replacement,
                                      @NotNull final String message) {
            this.checkUnused();
            return this.suggest(Suggestion.replace(span, replacement, message));
        }

        /**
         * Appends an innermost-first trace frame.
         *
         * @param frame the frame to append
         * @return this builder
         * @throws NullPointerException if {@code frame} is {@code null}
         * @throws IllegalStateException if the builder was already used
         */
        @NotNull
        @Contract("_ -> this")
        public Builder trace(@NotNull final TraceFrame frame) {
            this.checkUnused();
            if (this.trace == null) {
                this.trace = new ArrayList<>();
            }
            this.trace.add(Objects.requireNonNull(frame, "frame"));
            return this;
        }

        /**
         * Adds a tag idempotently.
         *
         * @param tag the standardized tag
         * @return this builder
         * @throws NullPointerException if {@code tag} is {@code null}
         * @throws IllegalStateException if the builder was already used
         */
        @NotNull
        @Contract("_ -> this")
        public Builder tag(@NotNull final DiagnosticTag tag) {
            this.checkUnused();
            if (this.tags == null) {
                this.tags = EnumSet.noneOf(DiagnosticTag.class);
            }
            this.tags.add(Objects.requireNonNull(tag, "tag"));
            return this;
        }

        /**
         * Sets or clears the optional machine-readable payload.
         *
         * @param payload the payload, or {@code null} to clear it
         * @return this builder
         * @throws IllegalStateException if the builder was already used
         */
        @NotNull
        @Contract("_ -> this")
        public Builder payload(@Nullable final String payload) {
            this.checkUnused();
            this.payload = payload;
            return this;
        }

        /**
         * Sets or clears the optional diagnostic code.
         *
         * @param code the code, or {@code null} to clear it
         * @return this builder
         * @throws IllegalStateException if the builder was already used
         */
        @NotNull
        @Contract("_ -> this")
        public Builder code(@Nullable final DiagnosticCode code) {
            this.checkUnused();
            this.code = code;
            return this;
        }

        /**
         * Sets debug-only construction provenance for a later collector.
         *
         * @param site the construction site, or {@code null} to clear it
         * @return this builder
         * @throws IllegalStateException if the builder was already used
         */
        @NotNull
        @Contract("_ -> this")
        Builder creationSite(@Nullable final String site) {
            this.checkUnused();
            this.creationSite = site;
            return this;
        }

        /**
         * Validates invariants, consumes the builder and returns an immutable diagnostic.
         *
         * @return a new diagnostic
         * @throws IllegalArgumentException if non-empty labels have no primary, the code is retired, or the payload is
         *         longer than 65,536 UTF-16 units
         * @throws IllegalStateException if the builder was already used
         */
        @NotNull
        @CheckReturnValue
        @Contract("-> new")
        public Diagnostic build() {
            this.checkUnused();
            this.used = true;
            if (this.labels != null && !this.labels.isEmpty()) {
                boolean primary = false;
                for (final Label label : this.labels) {
                    if (label.isPrimary()) {
                        primary = true;
                        break;
                    }
                }
                if (!primary) {
                    throw new IllegalArgumentException("a diagnostic with labels requires a primary label");
                }
            }
            if (this.code != null && this.code.retired()) {
                throw new IllegalArgumentException("retired diagnostic code cannot be emitted: " + this.code.id());
            }
            if (this.payload != null && this.payload.length() > MAX_PAYLOAD_LENGTH) {
                throw new IllegalArgumentException(
                        "diagnostic payload length " + this.payload.length() + " exceeds " + MAX_PAYLOAD_LENGTH);
            }
            return new Diagnostic(this);
        }

        /**
         * Rejects every operation after the first build call.
         *
         * @throws IllegalStateException if the builder has been consumed
         */
        private void checkUnused() {
            if (this.used) {
                throw new IllegalStateException("builder already used");
            }
        }
    }
}
