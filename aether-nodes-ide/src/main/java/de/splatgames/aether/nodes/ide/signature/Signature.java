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
package de.splatgames.aether.nodes.ide.signature;

import de.splatgames.aether.nodes.ide.navigation.Markup;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Describes one way to call something: the text a client shows and the parameters in it.
 *
 * <h2>Usage</h2>
 * The label is written piece by piece, in the order in which it reads. Each parameter remembers where it stands.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=signatureFromPieces :
 * final Signature signature = Signature.builder()
 *         .text("clamp(")
 *         .parameter("value: int")
 *         .text(", ")
 *         .parameter("maximum: int", Markup.markdown("The *largest* result."))
 *         .text("): int")
 *         .build();
 * final TextRange maximum = signature.parameters().get(1).label();
 * return signature.label() + " " + maximum.start() + ".." + maximum.end();
 * }
 * <!-- @formatter:on -->
 *
 * <p>Instances are immutable and thread-safe; builders are neither.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see SignatureHelp
 */
public final class Signature {

    /**
     * Complete text of the signature.
     */
    @NotNull
    private final String label;

    /**
     * What the call does, or {@code null}.
     */
    @Nullable
    private final Markup documentation;

    /**
     * Parameters in the order of the label.
     */
    @NotNull
    @Unmodifiable
    private final List<SignatureParameter> parameters;

    /**
     * Stores validated components.
     *
     * @param label non-empty text
     * @param documentation what the call does, or {@code null}
     * @param parameters immutable parameters inside the label
     */
    private Signature(@NotNull final String label, @Nullable final Markup documentation,
                      @NotNull @Unmodifiable final List<SignatureParameter> parameters) {
        this.label = label;
        this.documentation = documentation;
        this.parameters = parameters;
    }

    /**
     * Starts a signature with an empty label.
     *
     * @return a new builder
     */
    @NotNull
    @Contract("-> new")
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns the complete text of the signature.
     *
     * @return the non-empty label
     */
    @NotNull
    @Contract(pure = true)
    public String label() {
        return this.label;
    }

    /**
     * Returns what the call does.
     *
     * @return the documentation, or {@code null} when none was set
     */
    @Nullable
    @Contract(pure = true)
    public Markup documentation() {
        return this.documentation;
    }

    /**
     * Returns the parameters.
     *
     * @return the parameters in the order of the label
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<SignatureParameter> parameters() {
        return this.parameters;
    }

    /**
     * Compares label, documentation and parameters.
     *
     * @param object the value to compare
     * @return whether all components are equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object object) {
        return this == object || object instanceof Signature other
                && this.label.equals(other.label)
                && Objects.equals(this.documentation, other.documentation)
                && this.parameters.equals(other.parameters);
    }

    /**
     * Hashes label, documentation and parameters.
     *
     * @return the combined hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return Objects.hash(this.label, this.documentation, this.parameters);
    }

    /**
     * Summarizes the signature without its texts, which may come from the document.
     *
     * @return the length of the label and the number of parameters
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "Signature[labelLength=" + this.label.length() + ", parameters=" + this.parameters.size() + ']';
    }

    /**
     * Writes the label of a signature piece by piece.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public static final class Builder {

        /**
         * Label written so far.
         */
        @NotNull
        private final StringBuilder label = new StringBuilder();

        /**
         * Parameters written so far.
         */
        @NotNull
        private final List<SignatureParameter> parameters = new ArrayList<>();

        /**
         * What the call does, or {@code null}.
         */
        @Nullable
        private Markup documentation;

        /**
         * Creates an empty builder.
         */
        private Builder() {
        }

        /**
         * Appends text that belongs to no parameter, such as the name, a bracket or a separator.
         *
         * @param text the text to append; may be empty
         * @return this builder
         * @throws NullPointerException if {@code text} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder text(@NotNull final String text) {
            this.label.append(Objects.requireNonNull(text, "text"));
            return this;
        }

        /**
         * Appends a parameter without documentation.
         *
         * @param label the text of the parameter, for example {@code value: int}
         * @return this builder
         * @throws NullPointerException if {@code label} is {@code null}
         * @throws IllegalArgumentException if {@code label} is empty
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder parameter(@NotNull final String label) {
            return this.append(label, null);
        }

        /**
         * Appends a parameter with documentation.
         *
         * @param label the text of the parameter, for example {@code value: int}
         * @param documentation what the parameter means
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if {@code label} is empty
         */
        @NotNull
        @Contract(value = "_, _ -> this", mutates = "this")
        public Builder parameter(@NotNull final String label, @NotNull final Markup documentation) {
            return this.append(label, Objects.requireNonNull(documentation, "documentation"));
        }

        /**
         * Sets what the call does. A later call replaces the value.
         *
         * @param documentation the documentation
         * @return this builder
         * @throws NullPointerException if {@code documentation} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder documentation(@NotNull final Markup documentation) {
            this.documentation = Objects.requireNonNull(documentation, "documentation");
            return this;
        }

        /**
         * Creates the signature from the pieces written so far.
         *
         * @return a new signature
         * @throws IllegalArgumentException if the label is empty
         */
        @NotNull
        @CheckReturnValue
        @Contract("-> new")
        public Signature build() {
            if (this.label.isEmpty()) {
                throw new IllegalArgumentException("the label of a signature must not be empty");
            }
            return new Signature(this.label.toString(), this.documentation, List.copyOf(this.parameters));
        }

        /**
         * Appends a parameter and remembers its place.
         *
         * @param text the text of the parameter
         * @param markup what the parameter means, or {@code null}
         * @return this builder
         * @throws NullPointerException if {@code text} is {@code null}
         * @throws IllegalArgumentException if {@code text} is empty
         */
        @NotNull
        private Builder append(@NotNull final String text, @Nullable final Markup markup) {
            final int start = this.label.length();
            final int end = start + Objects.requireNonNull(text, "label").length();
            final SignatureParameter parameter = SignatureParameter.of(TextRange.of(start, end));
            this.parameters.add(markup == null ? parameter : parameter.withDocumentation(markup));
            this.label.append(text);
            return this;
        }
    }
}
