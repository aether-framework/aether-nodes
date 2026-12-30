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

import java.util.Objects;

/**
 * Describes one parameter by its place in the label of its signature.
 *
 * <p>The range counts UTF-16 code units of {@link Signature#label()}, not of the document. It is never empty and is
 * computed by {@link Signature.Builder#parameter(String)}.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see Signature
 */
public final class SignatureParameter {

    /**
     * Non-empty range of the parameter in the label of the signature.
     */
    @NotNull
    private final TextRange label;

    /**
     * What the parameter means, or {@code null}.
     */
    @Nullable
    private final Markup documentation;

    /**
     * Stores validated components.
     *
     * @param label non-empty range in the label of the signature
     * @param documentation what the parameter means, or {@code null}
     */
    private SignatureParameter(@NotNull final TextRange label, @Nullable final Markup documentation) {
        this.label = label;
        this.documentation = documentation;
    }

    /**
     * Creates a parameter without documentation.
     *
     * @param label the place of the parameter in the label of the signature
     * @return a new parameter
     * @throws NullPointerException if {@code label} is {@code null}
     * @throws IllegalArgumentException if {@code label} is empty
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static SignatureParameter of(@NotNull final TextRange label) {
        if (Objects.requireNonNull(label, "label").isEmpty()) {
            throw new IllegalArgumentException("the label of a parameter must not be empty");
        }
        return new SignatureParameter(label, null);
    }

    /**
     * Copies the parameter with documentation.
     *
     * @param documentation what the parameter means
     * @return a new parameter with the documentation
     * @throws NullPointerException if {@code documentation} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public SignatureParameter withDocumentation(@NotNull final Markup documentation) {
        return new SignatureParameter(this.label, Objects.requireNonNull(documentation, "documentation"));
    }

    /**
     * Returns the place of the parameter in the label of the signature.
     *
     * @return a non-empty range in {@link Signature#label()}
     */
    @NotNull
    @Contract(pure = true)
    public TextRange label() {
        return this.label;
    }

    /**
     * Returns what the parameter means.
     *
     * @return the documentation, or {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public Markup documentation() {
        return this.documentation;
    }

    /**
     * Compares label and documentation.
     *
     * @param object the value to compare
     * @return whether both components are equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object object) {
        return this == object || object instanceof SignatureParameter other
                && this.label.equals(other.label)
                && Objects.equals(this.documentation, other.documentation);
    }

    /**
     * Hashes label and documentation.
     *
     * @return a deterministic component hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return this.label.hashCode() * 31 + Objects.hashCode(this.documentation);
    }

    /**
     * Returns the place, never the documentation.
     *
     * @return a description such as {@code SignatureParameter[4, 14)}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "SignatureParameter[" + this.label.start() + ", " + this.label.end() + ')';
    }
}
