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

package de.splatgames.aether.nodes.preprocess.directive;

import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Describes how an engine continues after a directive handler returns.
 *
 * <p>The permitted set is closed forever, so exhaustive switches are safe. A directive line itself never reaches output
 * unless an outcome explicitly emits source or synthesized text. Engines validate callback-scoped constraints on
 * {@link EmitCopy} and {@link Enter}; violating them throws {@link IllegalStateException} naming the directive.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=directiveHandler :
 * final Directive<DirectiveContext> echo = (context, line) -> {
 *     if (line.argument().length() == 0) {
 *         final ErrorReported proof = context.diagnostics().error(
 *                 line.nameSpan(), "echo needs text");
 *         return new DirectiveOutcome.Failed(proof);
 *     }
 *     return new DirectiveOutcome.EmitCopy(line.argument());
 * };
 * return echo;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Every variant is immutable and thread-safe. A referenced source unit retains the source model's thread-safety.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Directive
 */
public sealed interface DirectiveOutcome permits DirectiveOutcome.Done, DirectiveOutcome.EmitCopy,
        DirectiveOutcome.EmitText, DirectiveOutcome.Enter, DirectiveOutcome.Failed {

    /**
     * Indicates that handling is complete and produces no output.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Done() implements DirectiveOutcome {

        /**
         * Stores the shared no-output result.
         */
        private static final Done INSTANCE = new Done();
    }

    /**
     * Requests a verbatim copy of a source span into the output.
     *
     * <p>The span must lie inside the handled {@link DirectiveLine#line()}. A text engine emits it with segment role
     * {@code ARGUMENT}; a token engine copies the already lexed tokens and does not re-lex the span. The engine throws
     * {@link IllegalStateException} naming the directive when the span lies outside the handled line.
     *
     * @param span the source span to copy
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record EmitCopy(@NotNull Span span) implements DirectiveOutcome {

        /**
         * Rejects a missing source span.
         *
         * @throws NullPointerException if {@code span} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public EmitCopy {
            Objects.requireNonNull(span, "span");
        }
    }

    /**
     * Requests synthesized text anchored at an input source span.
     *
     * <p>Empty text is valid and emits nothing. A token engine lexes non-empty text with the language's lexer; a text
     * engine appends it directly. The output is mapped to {@code anchor} as synthesized content.
     *
     * @param text the synthesized output text, possibly empty
     * @param anchor the source location responsible for the output
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record EmitText(@NotNull String text, @NotNull Span anchor) implements DirectiveOutcome {

        /**
         * Rejects missing output text or provenance.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public EmitText {
            Objects.requireNonNull(text, "text");
            Objects.requireNonNull(anchor, "anchor");
        }

        /**
         * Returns a bounded summary that never includes the synthesized text.
         *
         * @return the UTF-16 length and anchor span
         */
        @NotNull
        @Override
        public String toString() {
            return "EmitText[" + this.text.length() + " chars, anchor=" + this.anchor + ']';
        }
    }

    /**
     * Requests entry into a source unit returned by an include service.
     *
     * <p>The unit must be the exact unit returned by {@link TextualInclude.Enter} during the same handler call. The
     * engine throws {@link IllegalStateException} otherwise. Processing continues inside that unit and resumes after
     * the directive line when the unit exits. Equality compares source-unit identity and hashing uses its lineage-local
     * index.
     *
     * @param unit the included source unit to enter
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Enter(@NotNull SourceUnit unit) implements DirectiveOutcome {

        /**
         * Rejects a missing source unit.
         *
         * @throws NullPointerException if {@code unit} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Enter {
            Objects.requireNonNull(unit, "unit");
        }

        /**
         * Compares source-unit identity.
         *
         * @param other the candidate outcome
         * @return {@code true} when both outcomes hold the same unit instance
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return other instanceof Enter enter && this.unit == enter.unit;
        }

        /**
         * Hashes the source unit's stable lineage-local index.
         *
         * @return {@link SourceUnit#index()}
         */
        @Override
        public int hashCode() {
            return this.unit.index();
        }

        /**
         * Returns a bounded summary containing only the source id.
         *
         * @return the entered unit id
         */
        @NotNull
        @Override
        public String toString() {
            return "Enter[" + this.unit.id() + ']';
        }
    }

    /**
     * Indicates that the handler reported an error and produces no output.
     *
     * @param proof proof minted by the reported handler error
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Failed(@NotNull ErrorReported proof) implements DirectiveOutcome {

        /**
         * Rejects a missing diagnostic proof.
         *
         * @throws NullPointerException if {@code proof} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Failed {
            Objects.requireNonNull(proof, "proof");
        }
    }

    /**
     * Returns the shared successful no-output result.
     *
     * @return one shared {@link Done} instance
     */
    @NotNull
    @Contract(pure = true)
    static DirectiveOutcome done() {
        return Done.INSTANCE;
    }
}
