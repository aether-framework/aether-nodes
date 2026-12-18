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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticTag;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.TraceFrame;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.source.Span;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Builds one diagnostic while registering unfinished work with its owning collector.
 *
 * <p>An optional anchor becomes the first primary label. {@link #primaryLabel(String)} sets text on that anchor;
 * prepared labels and children are appended in call order. Exactly one terminal operation is permitted:
 * {@link #emit()}, {@link #emitError()}, {@link #toDiagnostic()} or {@link #cancel()}. Terminal operations reject use
 * after the owning collector finishes or joins. The builder unregisters even when immutable-diagnostic validation
 * fails, so a failed terminal operation never produces a false leaked-builder report.
 *
 * <p>A builder supplied to the decorating overload of
 * {@link Diagnostics#error(Span, String, java.util.function.Consumer)} is auto-emitting. Its terminal operations are
 * rejected because the collector emits it after the callback returns.
 *
 * <h2>Thread safety</h2>
 * Instances are mutable and confined to the owning collector's thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Diagnostics#build(Severity, Span, Message)
 */
@CheckReturnValue
public final class DiagnosticBuilder {

    /**
     * Collector that registered and eventually consumes this builder.
     */
    @NotNull
    private final Diagnostics owner;

    /**
     * Severity before reporting policy is applied.
     */
    @NotNull
    private final Severity declaredSeverity;

    /**
     * Optional stable code.
     */
    @Nullable
    private final DiagnosticCode code;

    /**
     * Optional primary source location.
     */
    @Nullable
    private final Span anchor;

    /**
     * Immutable diagnostic headline.
     */
    @NotNull
    private final Message message;

    /**
     * Whether the owning convenience call controls the terminal operation.
     */
    private final boolean autoOwned;

    /**
     * Optional replacement text for the anchor label.
     */
    @Nullable
    private Message primaryMessage;

    /**
     * Additional labels in insertion order.
     */
    @Nullable
    private List<Label> labels;

    /**
     * Flat child notes and help in insertion order.
     */
    @Nullable
    private List<Note> notes;

    /**
     * Suggestions in insertion order.
     */
    @Nullable
    private List<Suggestion> suggestions;

    /**
     * Trace frames in insertion order.
     */
    @Nullable
    private List<TraceFrame> trace;

    /**
     * Tags in call order; the immutable value canonicalizes enum order.
     */
    @Nullable
    private List<DiagnosticTag> tags;

    /**
     * Optional machine-readable payload.
     */
    @Nullable
    private String payload;

    /**
     * Current single-use state.
     */
    @NotNull
    private State state = State.OPEN;

    /**
     * Registers an ordinary user-controlled builder.
     *
     * @param owner the owning collector
     * @param declaredSeverity the severity before policy mapping
     * @param code the optional stable code
     * @param anchor the optional primary source location
     * @param message the immutable headline
     * @throws NullPointerException if {@code owner}, {@code declaredSeverity} or {@code message} is {@code null}
     */
    DiagnosticBuilder(@NotNull final Diagnostics owner, @NotNull final Severity declaredSeverity,
                      @Nullable final DiagnosticCode code, @Nullable final Span anchor,
                      @NotNull final Message message) {
        this(owner, declaredSeverity, code, anchor, message, false);
    }

    /**
     * Registers a builder and optionally reserves its terminal operation for an owning convenience call.
     *
     * @param owner the owning collector
     * @param declaredSeverity the severity before policy mapping
     * @param code the optional stable code
     * @param anchor the optional primary source location
     * @param message the immutable headline
     * @param autoOwned whether public terminal operations are forbidden
     * @throws NullPointerException if {@code owner}, {@code declaredSeverity} or {@code message} is {@code null}
     */
    DiagnosticBuilder(@NotNull final Diagnostics owner, @NotNull final Severity declaredSeverity,
                      @Nullable final DiagnosticCode code, @Nullable final Span anchor,
                      @NotNull final Message message, final boolean autoOwned) {
        this.owner = Objects.requireNonNull(owner, "owner");
        this.declaredSeverity = Objects.requireNonNull(declaredSeverity, "declaredSeverity");
        this.code = code;
        this.anchor = anchor;
        this.message = Objects.requireNonNull(message, "message");
        this.autoOwned = autoOwned;
        this.owner.registerBuilder(this);
    }

    /**
     * Sets literal text on the primary anchor label.
     *
     * @param message the exact primary-label text
     * @return this builder
     * @throws NullPointerException if {@code message} is {@code null}
     * @throws IllegalStateException if no anchor exists or the builder was consumed
     */
    @NotNull
    @Contract("_ -> this")
    public DiagnosticBuilder primaryLabel(@NotNull final String message) {
        this.checkOpen();
        Objects.requireNonNull(message, "message");
        return this.primaryLabel(Message.text(message));
    }

    /**
     * Sets structured text on the primary anchor label.
     *
     * @param message the structured primary-label text
     * @return this builder
     * @throws NullPointerException if {@code message} is {@code null}
     * @throws IllegalStateException if no anchor exists or the builder was consumed
     */
    @NotNull
    @Contract("_ -> this")
    public DiagnosticBuilder primaryLabel(@NotNull final Message message) {
        this.checkOpen();
        Objects.requireNonNull(message, "message");
        if (this.anchor == null) {
            throw new IllegalStateException("a primary label requires an anchor span");
        }
        this.primaryMessage = message;
        return this;
    }

    /**
     * Appends a prepared label after the optional anchor label.
     *
     * @param label the label to append
     * @return this builder
     * @throws NullPointerException if {@code label} is {@code null}
     * @throws IllegalStateException if the builder was consumed
     */
    @NotNull
    @Contract("_ -> this")
    public DiagnosticBuilder label(@NotNull final Label label) {
        this.checkOpen();
        if (this.labels == null) {
            this.labels = new ArrayList<>();
        }
        this.labels.add(Objects.requireNonNull(label, "label"));
        return this;
    }

    /**
     * Appends a secondary label with literal text.
     *
     * @param span the supporting source location
     * @param message the exact label text
     * @return this builder
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the builder was consumed
     */
    @NotNull
    @Contract("_, _ -> this")
    public DiagnosticBuilder secondary(@NotNull final Span span, @NotNull final String message) {
        this.checkOpen();
        return this.label(Label.secondary(span, message));
    }

    /**
     * Appends a locationless explanatory note.
     *
     * @param message the exact note text
     * @return this builder
     * @throws NullPointerException if {@code message} is {@code null}
     * @throws IllegalStateException if the builder was consumed
     */
    @NotNull
    @Contract("_ -> this")
    public DiagnosticBuilder note(@NotNull final String message) {
        this.checkOpen();
        return this.child(Note.note(message));
    }

    /**
     * Appends locationless help.
     *
     * @param message the exact help text
     * @return this builder
     * @throws NullPointerException if {@code message} is {@code null}
     * @throws IllegalStateException if the builder was consumed
     */
    @NotNull
    @Contract("_ -> this")
    public DiagnosticBuilder help(@NotNull final String message) {
        this.checkOpen();
        return this.child(Note.help(message));
    }

    /**
     * Appends an explanatory note with one supporting source location.
     *
     * @param span the supporting source location
     * @param message the exact note text
     * @return this builder
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the builder was consumed
     */
    @NotNull
    @Contract("_, _ -> this")
    public DiagnosticBuilder note(@NotNull final Span span, @NotNull final String message) {
        this.checkOpen();
        Objects.requireNonNull(span, "span");
        Objects.requireNonNull(message, "message");
        return this.child(Note.of(NoteKind.NOTE, Message.text(message), List.of(Label.secondary(span, ""))));
    }

    /**
     * Appends a prepared flat child.
     *
     * @param note the note or help child
     * @return this builder
     * @throws NullPointerException if {@code note} is {@code null}
     * @throws IllegalStateException if the builder was consumed
     */
    @NotNull
    @Contract("_ -> this")
    public DiagnosticBuilder child(@NotNull final Note note) {
        this.checkOpen();
        if (this.notes == null) {
            this.notes = new ArrayList<>();
        }
        this.notes.add(Objects.requireNonNull(note, "note"));
        return this;
    }

    /**
     * Appends a prepared fix suggestion.
     *
     * @param suggestion the alternative to append
     * @return this builder
     * @throws NullPointerException if {@code suggestion} is {@code null}
     * @throws IllegalStateException if the builder was consumed
     */
    @NotNull
    @Contract("_ -> this")
    public DiagnosticBuilder suggest(@NotNull final Suggestion suggestion) {
        this.checkOpen();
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
     * @param message the exact suggestion explanation
     * @return this builder
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the replacement is a no-op
     * @throws IllegalStateException if the builder was consumed
     */
    @NotNull
    @Contract("_, _, _ -> this")
    public DiagnosticBuilder suggestReplace(@NotNull final Span span, @NotNull final String replacement,
                                            @NotNull final String message) {
        this.checkOpen();
        return this.suggest(Suggestion.replace(span, replacement, message));
    }

    /**
     * Appends an innermost-first trace frame.
     *
     * @param frame the frame to append
     * @return this builder
     * @throws NullPointerException if {@code frame} is {@code null}
     * @throws IllegalStateException if the builder was consumed
     */
    @NotNull
    @Contract("_ -> this")
    public DiagnosticBuilder trace(@NotNull final TraceFrame frame) {
        this.checkOpen();
        if (this.trace == null) {
            this.trace = new ArrayList<>();
        }
        this.trace.add(Objects.requireNonNull(frame, "frame"));
        return this;
    }

    /**
     * Adds a standardized tag idempotently in the immutable diagnostic.
     *
     * @param tag the tag to add
     * @return this builder
     * @throws NullPointerException if {@code tag} is {@code null}
     * @throws IllegalStateException if the builder was consumed
     */
    @NotNull
    @Contract("_ -> this")
    public DiagnosticBuilder tag(@NotNull final DiagnosticTag tag) {
        this.checkOpen();
        if (this.tags == null) {
            this.tags = new ArrayList<>();
        }
        this.tags.add(Objects.requireNonNull(tag, "tag"));
        return this;
    }

    /**
     * Sets or clears optional machine-readable payload text.
     *
     * @param payload the payload, or {@code null} to clear it
     * @return this builder
     * @throws IllegalStateException if the builder was consumed
     */
    @NotNull
    @Contract("_ -> this")
    public DiagnosticBuilder payload(@Nullable final String payload) {
        this.checkOpen();
        this.payload = payload;
        return this;
    }

    /**
     * Builds and emits the diagnostic through the owning collector.
     *
     * @return a proof when policy accepts an effective error or bug, otherwise {@code null}
     * @throws IllegalArgumentException if immutable diagnostic validation fails
     * @throws IllegalStateException if the builder was consumed, is auto-emitting or the collector is not open
     */
    @Nullable
    public ErrorReported emit() {
        this.checkPublicTerminal();
        return this.owner.emit(this.consumeToDiagnostic());
    }

    /**
     * Builds and emits a diagnostic declared as an error or bug.
     *
     * @return the non-null proof minted by the owning collector
     * @throws IllegalArgumentException if immutable diagnostic validation fails
     * @throws IllegalStateException if the declared severity is not an error, the builder was consumed, the builder is
     *         auto-emitting or the collector is not open
     */
    @NotNull
    public ErrorReported emitError() {
        this.checkPublicTerminal();
        if (!this.declaredSeverity.isError()) {
            throw new IllegalStateException("emitError requires declared ERROR or BUG severity");
        }
        final ErrorReported proof = this.owner.emit(this.consumeToDiagnostic());
        return Objects.requireNonNull(proof, "an emitted error always returns a proof");
    }

    /**
     * Unregisters the builder without constructing or emitting a diagnostic.
     *
     * @throws IllegalStateException if the builder was consumed, is auto-emitting or the collector is not open
     */
    public void cancel() {
        this.checkPublicTerminal();
        this.consumeWithoutDiagnostic();
    }

    /**
     * Builds and unregisters without emitting through the collector.
     *
     * @return the immutable diagnostic
     * @throws IllegalArgumentException if immutable diagnostic validation fails
     * @throws IllegalStateException if the builder was consumed, is auto-emitting or the collector is not open
     */
    @NotNull
    public Diagnostic toDiagnostic() {
        this.checkPublicTerminal();
        return this.consumeToDiagnostic();
    }

    /**
     * Emits an auto-owned builder after its decorating callback returns.
     *
     * @return the collector proof, always non-null for the error convenience call
     * @throws IllegalStateException if the builder is not owned by an auto-emitting operation or was consumed
     */
    @NotNull
    ErrorReported emitOwnedError() {
        if (!this.autoOwned) {
            throw new IllegalStateException("builder is not owned by an auto-emitting operation");
        }
        final ErrorReported proof = this.owner.emit(this.consumeToDiagnostic());
        return Objects.requireNonNull(proof, "an emitted error always returns a proof");
    }

    /**
     * Cancels an auto-owned builder after its callback throws.
     *
     * @throws IllegalStateException if the builder is not owned by an auto-emitting operation
     */
    void cancelOwned() {
        if (!this.autoOwned) {
            throw new IllegalStateException("builder is not owned by an auto-emitting operation");
        }
        if (this.state == State.OPEN) {
            this.consumeWithoutDiagnostic();
        }
    }

    /**
     * Returns a bounded state summary without rendering accumulated children.
     *
     * @return declared severity and current single-use state
     */
    @NotNull
    @Override
    public String toString() {
        return "DiagnosticBuilder[" + this.declaredSeverity.label() + ", "
                + this.state.name().toLowerCase(java.util.Locale.ROOT) + "]";
    }

    /**
     * Builds one immutable diagnostic and always unregisters this builder.
     *
     * @return the validated diagnostic
     * @throws IllegalArgumentException if the immutable builder rejects accumulated state
     * @throws IllegalStateException if this builder was consumed
     */
    @NotNull
    private Diagnostic consumeToDiagnostic() {
        this.owner.requireOpen();
        this.checkOpen();
        this.state = State.CONSUMED;
        try {
            return this.buildDiagnostic();
        } finally {
            this.owner.unregisterBuilder(this);
        }
    }

    /**
     * Marks the builder consumed and unregisters it without constructing a value.
     *
     * @throws IllegalStateException if this builder was consumed
     */
    private void consumeWithoutDiagnostic() {
        this.owner.requireOpen();
        this.checkOpen();
        this.state = State.CONSUMED;
        this.owner.unregisterBuilder(this);
    }

    /**
     * Replays accumulated parts into the immutable value builder with the anchor first.
     *
     * @return the validated immutable diagnostic
     */
    @NotNull
    @SuppressWarnings("CheckReturnValue")
    private Diagnostic buildDiagnostic() {
        final Diagnostic.Builder builder = this.code == null
                ? Diagnostic.builder(this.declaredSeverity, this.message)
                : Diagnostic.builder(this.code, this.message);
        if (this.anchor != null) {
            builder.label(this.primaryMessage == null
                    ? Label.primary(this.anchor)
                    : Label.primary(this.anchor, this.primaryMessage));
        }
        if (this.labels != null) {
            for (final Label label : this.labels) {
                builder.label(label);
            }
        }
        if (this.notes != null) {
            for (final Note note : this.notes) {
                builder.child(note);
            }
        }
        if (this.suggestions != null) {
            for (final Suggestion suggestion : this.suggestions) {
                builder.suggest(suggestion);
            }
        }
        if (this.trace != null) {
            for (final TraceFrame frame : this.trace) {
                builder.trace(frame);
            }
        }
        if (this.tags != null) {
            for (final DiagnosticTag tag : this.tags) {
                builder.tag(tag);
            }
        }
        builder.payload(this.payload);
        return builder.build();
    }

    /**
     * Rejects public terminal operations controlled by an owning convenience call.
     *
     * @throws IllegalStateException if this builder is auto-owned or consumed
     */
    private void checkPublicTerminal() {
        this.checkOpen();
        if (this.autoOwned) {
            throw new IllegalStateException("the decorating error call owns this builder's terminal operation");
        }
    }

    /**
     * Rejects every operation after the first terminal operation.
     *
     * @throws IllegalStateException if the builder was consumed
     */
    private void checkOpen() {
        if (this.state != State.OPEN) {
            throw new IllegalStateException("diagnostic builder already consumed");
        }
    }

    /**
     * Describes the single-use lifecycle without exposing operation details.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum State {

        /**
         * Mutators and one terminal operation remain legal.
         */
        OPEN,

        /**
         * A terminal operation already consumed the builder.
         */
        CONSUMED
    }
}
