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

import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.source.Span;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies diagnostic builder invariants, immutable copies, equality and bounded summaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DiagnosticTest {

    @Test
    @DisplayName("locationless diagnostics are legal but secondary-only labels are rejected")
    void validatesPrimaryLabelInvariant() {
        final Diagnostic locationless = Diagnostic.builder(Severity.ERROR, Message.text("failed")).build();

        assertAll(
                () -> assertThat(locationless.labels()).isEmpty(),
                () -> assertThat(locationless.anchor()).isNull(),
                () -> assertThat(locationless.anchorSpan()).isNull(),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Diagnostic
                        .builder(Severity.ERROR, Message.text("failed"))
                        .secondary(Span.of(0, 1, 2), "support")
                        .build()).withMessageContaining("primary"));
    }

    @Test
    @DisplayName("the first primary label anchors while later labels retain insertion order")
    void selectsFirstPrimaryAnchor() {
        final Label first = Label.primary(Span.of(0, 5, 6), "first");
        final Label secondary = Label.secondary(Span.of(0, 1, 2), "secondary");
        final Label second = Label.primary(Span.of(1, 3, 4), "second");
        final Diagnostic diagnostic = Diagnostic.builder(Severity.WARNING, Message.text("message"))
                .label(first).label(secondary).label(second).build();

        assertAll(
                () -> assertThat(diagnostic.anchor()).isSameAs(first),
                () -> assertThat(diagnostic.anchorSpan()).isEqualTo(Span.of(0, 5, 6)),
                () -> assertThat(diagnostic.labels()).containsExactly(first, secondary, second));
    }

    @Test
    @DisplayName("error and warning factories build one unlabeled primary anchor")
    void createsConvenienceDiagnostics() {
        final Span span = Span.of(2, 3, 4);

        assertAll(
                () -> assertThat(Diagnostic.error(span, "bad").severity()).isEqualTo(Severity.ERROR),
                () -> assertThat(Diagnostic.warning(span, "bad").severity()).isEqualTo(Severity.WARNING),
                () -> assertThat(Diagnostic.error(span, "bad").labels()).containsExactly(Label.primary(span)),
                () -> assertThat(Diagnostic.error(span, "bad").message()).isEqualTo(Message.text("bad")));
    }

    @Test
    @DisplayName("retired codes cannot be emitted")
    void rejectsRetiredCodes() {
        assertThatIllegalArgumentException().isThrownBy(() -> Diagnostic
                .builder(RetiredCode.RETIRED, Message.text("retired"))
                .build()).withMessageContaining("MC9000");
    }

    @Test
    @DisplayName("payload accepts exactly the documented bound and rejects one over")
    void validatesPayloadBound() {
        final Diagnostic accepted = Diagnostic.builder(Severity.INFO, Message.text("payload"))
                .payload("x".repeat(65_536)).build();

        assertAll(
                () -> assertThat(accepted.payload()).hasSize(65_536),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Diagnostic
                        .builder(Severity.INFO, Message.text("payload"))
                        .payload("x".repeat(65_537)).build()).withMessageContaining("65537"));
    }

    @Test
    @DisplayName("every builder operation rejects reuse after build")
    void consumesBuilderExactlyOnce() {
        final Diagnostic.Builder builder = Diagnostic.builder(Severity.ERROR, Message.text("failed"));
        final Diagnostic built = builder.build();
        assertThat(built.message()).isEqualTo(Message.text("failed"));
        final Span span = Span.of(0, 0, 1);

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(builder::build).withMessage("builder already used"),
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.label(Label.primary(span))),
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.primary(span, null)),
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.secondary(span, "x")),
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.note("x")),
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.help("x")),
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.note(span, "x")),
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.child(Note.note("x"))),
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.suggest(
                        Suggestion.replace(span, "x", "fix"))),
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.suggestReplace(span, "x", "fix")),
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.trace(
                        new TraceFrame(Message.text("frame"), null))),
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.tag(DiagnosticTag.DEPRECATED)),
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.payload(null)),
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.code(null)),
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.primary(null, null)),
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.suggestReplace(null, null, null)),
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.creationSite(null)));
    }

    @Test
    @DisplayName("a failed build still consumes the builder")
    void consumesBuilderAfterFailedBuild() {
        final Diagnostic.Builder builder = Diagnostic.builder(Severity.ERROR, Message.text("failed"))
                .secondary(Span.of(0, 0, 1), "support");

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(builder::build),
                () -> assertThatIllegalStateException().isThrownBy(builder::build)
                        .withMessage("builder already used"));
    }

    @Test
    @DisplayName("with copies preserve source values and revalidate label invariants")
    void createsImmutableCopies() {
        final Span span = Span.of(0, 1, 2);
        final Diagnostic locationless = Diagnostic.builder(Severity.INFO, Message.text("message")).build();
        final Diagnostic located = locationless.withLabel(Label.primary(span));
        final Diagnostic noted = located.withNote(Note.help("help"));
        final Suggestion suggestion = Suggestion.replace(span, "x", "fix");
        final Diagnostic changed = noted.withSeverity(Severity.WARNING).withSuggestions(List.of(suggestion));

        assertAll(
                () -> assertThat(locationless.labels()).isEmpty(),
                () -> assertThat(located.anchorSpan()).isEqualTo(span),
                () -> assertThat(noted.notes()).containsExactly(Note.help("help")),
                () -> assertThat(changed.severity()).isEqualTo(Severity.WARNING),
                () -> assertThat(changed.suggestions()).containsExactly(suggestion),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> locationless.withLabel(Label.secondary(span, "secondary"))));
    }

    @Test
    @DisplayName("withCreationSite copies debug provenance without changing semantic identity")
    void copiesCreationSite() {
        final Diagnostic original = Diagnostic.builder(Severity.ERROR, Message.text("failed")).build();
        final Diagnostic located = original.withCreationSite("Compiler.java:10");
        final Diagnostic cleared = located.withCreationSite(null);

        assertAll(
                () -> assertThat(located.creationSite()).isEqualTo("Compiler.java:10"),
                () -> assertThat(located).isEqualTo(original).hasSameHashCodeAs(original),
                () -> assertThat(cleared.creationSite()).isNull(),
                () -> assertThat(cleared).isEqualTo(original));
    }

    @Test
    @DisplayName("toBuilder reproduces every semantic part and the creation site")
    void roundTripsThroughBuilder() {
        final Span span = Span.of(0, 1, 2);
        final Diagnostic original = Diagnostic.builder(Severity.ERROR, Message.text("failed"))
                .primary(span, null)
                .note("context")
                .tag(DiagnosticTag.DEPRECATED)
                .payload("data")
                .creationSite("Compiler.java:10")
                .build();
        final Diagnostic rebuilt = original.toBuilder().build();

        assertAll(
                () -> assertThat(rebuilt).isEqualTo(original).hasSameHashCodeAs(original),
                () -> assertThat(rebuilt.creationSite()).isEqualTo("Compiler.java:10"));
    }

    @Test
    @DisplayName("creation site is excluded from equality and deterministic hashing")
    void ignoresCreationSiteInIdentity() {
        final Diagnostic without = Diagnostic.builder(Severity.ERROR, Message.text("failed")).build();
        final Diagnostic with = Diagnostic.builder(Severity.ERROR, Message.text("failed"))
                .creationSite("Compiler.java:10").build();

        assertThat(with).isEqualTo(without).hasSameHashCodeAs(without);
    }

    @Test
    @DisplayName("a computed zero hash is stored and returned as one")
    void storesZeroHashAsOne() {
        final String payload = new String(new char[]{29, 15, 1, 30, 14, 7});
        final Diagnostic diagnostic = Diagnostic.builder(Severity.HINT, Message.text("x"))
                .payload(payload).build();

        assertAll(
                () -> assertThat(diagnostic.hashCode()).isOne(),
                () -> assertThat(diagnostic.hashCode()).isOne());
    }

    @Test
    @DisplayName("tags iterate by enum order and ignore duplicate additions")
    void ordersTagsByDeclaration() {
        final DiagnosticTag[] tags = DiagnosticTag.values();
        for (final DiagnosticTag tag : tags) {
            final Diagnostic individual = Diagnostic.builder(Severity.INFO, Message.text("message"))
                    .tag(tag)
                    .build();
            assertThat(individual.tags()).containsExactly(tag);
        }
        final Diagnostic.Builder builder = Diagnostic.builder(Severity.INFO, Message.text("message"));
        for (int index = tags.length - 1; index >= 0; index--) {
            assertThat(builder.tag(tags[index])).isSameAs(builder);
        }
        final Diagnostic diagnostic = builder.tag(DiagnosticTag.DEPRECATED).build();

        assertAll(
                () -> assertThat(diagnostic.tags()).containsExactly(tags),
                () -> assertThatThrownBy(() -> diagnostic.tags().clear())
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("compact string includes foreign code raw message anchor and non-zero counts")
    void rendersCompactString() {
        final DiagnosticCode code = CodeSpace.numeric("MC").build()
                .declare("MC2004", Severity.ERROR, "invalid port");
        final Message message = MessageTemplate.of("{key}, found {found}").bind(
                Arg.code("key", "port"), Arg.text("found", "80:tcp"));
        final Diagnostic diagnostic = Diagnostic.builder(code, message)
                .primary(Span.of(0, 5, 6), null)
                .secondary(Span.of(0, 1, 2), "declaration")
                .note("first")
                .help("second")
                .build();
        final Diagnostic repeated = diagnostic.toBuilder().build();

        assertAll(
                () -> assertThat(diagnostic.toString()).isEqualTo(
                        "error[MC2004] {key=\"port\",found=\"80:tcp\"} @#0:5..6 (+1 label, 2 notes)"),
                () -> assertThat(repeated).isEqualTo(diagnostic).hasSameHashCodeAs(diagnostic),
                () -> assertThat(repeated.toString()).isEqualTo(diagnostic.toString()));
    }

    @Test
    @DisplayName("compact string bounds a huge message without splitting the surrogate pair at its cut")
    void boundsCompactString() {
        final String message = "x".repeat(245) + "😀" + "y".repeat(1_000_000);
        final String rendered = Diagnostic.builder(Severity.ERROR, Message.text(message)).build().toString();

        assertThat(rendered).isEqualTo("error \"" + "x".repeat(245) + "...");
    }

    @Test
    @DisplayName("a located note keeps explanatory text out of its secondary label")
    void createsLocatedNoteWithoutDuplicatingLabelText() {
        final Span span = Span.of(0, 1, 2);
        final Note note = Diagnostic.builder(Severity.ERROR, Message.text("failed"))
                .note(span, "see here")
                .build()
                .notes()
                .getFirst();

        assertAll(
                () -> assertThat(note.kind()).isEqualTo(NoteKind.NOTE),
                () -> assertThat(note.message()).isEqualTo(Message.text("see here")),
                () -> assertThat(note.labels()).containsExactly(Label.secondary(span, "")));
    }

    @Test
    @DisplayName("public factories and mutators reject null mandatory values")
    void rejectsNullMandatoryValues() {
        final Span span = Span.of(0, 0, 1);
        final Diagnostic diagnostic = Diagnostic.error(span, "failed");
        final List<Suggestion> suggestions = new ArrayList<>();
        suggestions.add(null);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Diagnostic.builder((Severity) null, Message.text("x")))
                        .withMessage("severity"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Diagnostic.builder(Severity.ERROR, null)).withMessage("message"),
                () -> assertThatNullPointerException().isThrownBy(() -> diagnostic.withSeverity(null))
                        .withMessage("severity"),
                () -> assertThatNullPointerException().isThrownBy(() -> diagnostic.withSuggestions(null))
                        .withMessage("suggestions"),
                () -> assertThatNullPointerException().isThrownBy(() -> diagnostic.withSuggestions(suggestions))
                        .withMessage("suggestions[0]"));
    }

    /**
     * Supplies a code that remains declared but cannot be emitted.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum RetiredCode implements DiagnosticCode {

        /**
         * Retired example id.
         */
        RETIRED;

        /**
         * Shared example code space.
         */
        @NotNull
        private static final CodeSpace SPACE = CodeSpace.numeric("MC").build();

        /**
         * Returns the retired example id.
         *
         * @return {@code MC9000}
         */
        @NotNull
        @Override
        public String id() {
            return "MC9000";
        }

        /**
         * Returns the example space.
         *
         * @return the shared test space
         */
        @NotNull
        @Override
        public CodeSpace space() {
            return SPACE;
        }

        /**
         * Returns the historical default severity.
         *
         * @return error severity
         */
        @NotNull
        @Override
        public Severity defaultSeverity() {
            return Severity.ERROR;
        }

        /**
         * Returns the short retired-code summary.
         *
         * @return {@code retired}
         */
        @NotNull
        @Override
        public String summary() {
            return "retired";
        }

        /**
         * Marks the code as unavailable for new diagnostics.
         *
         * @return always {@code true}
         */
        @Override
        public boolean retired() {
            return true;
        }

        /**
         * Returns the retired wire id.
         *
         * @return the same value as {@link #id()}
         */
        @NotNull
        @Override
        public String toString() {
            return this.id();
        }
    }
}
