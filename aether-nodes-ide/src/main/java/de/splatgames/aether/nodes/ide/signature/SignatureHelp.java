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

import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Holds the signatures of one call, the one that fits it and the parameter that is being written.
 *
 * <p>The active parameter is an index into the parameters of the active signature. It is absent when the caret is at
 * no parameter, for example behind more arguments than the signature takes. An index for "one too many" does not
 * exist, because clients read an index outside the list as the first parameter.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see SignatureHelpProvider
 */
public final class SignatureHelp {

    /**
     * Signatures in display order, at least one.
     */
    @NotNull
    @Unmodifiable
    private final List<Signature> signatures;

    /**
     * Index of the signature that fits the call.
     */
    private final int activeSignature;

    /**
     * Index of the parameter being written, or {@code null} for none.
     */
    @Nullable
    private final Integer activeParameter;

    /**
     * Stores validated components.
     *
     * @param signatures immutable non-empty signatures
     * @param activeSignature index into the signatures
     * @param activeParameter index into the parameters of the active signature, or {@code null}
     */
    private SignatureHelp(@NotNull @Unmodifiable final List<Signature> signatures, final int activeSignature,
                          @Nullable final Integer activeParameter) {
        this.signatures = signatures;
        this.activeSignature = activeSignature;
        this.activeParameter = activeParameter;
    }

    /**
     * Creates help without an active parameter.
     *
     * @param signatures the signatures in display order, at least one; copied
     * @param activeSignature index of the signature that fits the call
     * @return a new value
     * @throws NullPointerException if {@code signatures} or an element is {@code null}
     * @throws IllegalArgumentException if there is no signature or the index is outside the list
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static SignatureHelp of(@NotNull final List<Signature> signatures,
                                   @Range(from = 0, to = Integer.MAX_VALUE) final int activeSignature) {
        final List<Signature> copy = List.copyOf(Objects.requireNonNull(signatures, "signatures"));
        if (copy.isEmpty()) {
            throw new IllegalArgumentException("signature help needs at least one signature");
        }
        if (activeSignature < 0 || activeSignature >= copy.size()) {
            throw new IllegalArgumentException(
                    "active signature " + activeSignature + " is outside 0.." + (copy.size() - 1));
        }
        return new SignatureHelp(copy, activeSignature, null);
    }

    /**
     * Marks the parameter that is being written.
     *
     * @param index index into the parameters of the active signature
     * @return a copy with the active parameter
     * @throws IllegalArgumentException if the active signature has no such parameter
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public SignatureHelp withActiveParameter(@Range(from = 0, to = Integer.MAX_VALUE) final int index) {
        final int count = this.signatures.get(this.activeSignature).parameters().size();
        if (index < 0 || index >= count) {
            throw new IllegalArgumentException("active parameter " + index + " does not exist in a signature with "
                    + count + " parameters; leave it out for none");
        }
        return new SignatureHelp(this.signatures, this.activeSignature, index);
    }

    /**
     * Returns the signatures.
     *
     * @return the signatures in display order, at least one
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<Signature> signatures() {
        return this.signatures;
    }

    /**
     * Returns the index of the signature that fits the call.
     *
     * @return an index into {@link #signatures()}
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    @Contract(pure = true)
    public int activeSignature() {
        return this.activeSignature;
    }

    /**
     * Returns the index of the parameter that is being written.
     *
     * @return an index into the parameters of the active signature, or {@code null} for none
     */
    @Nullable
    @Contract(pure = true)
    public Integer activeParameter() {
        return this.activeParameter;
    }

    /**
     * Compares signatures and both indexes.
     *
     * @param object the value to compare
     * @return whether all components are equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object object) {
        return this == object || object instanceof SignatureHelp other
                && this.activeSignature == other.activeSignature
                && Objects.equals(this.activeParameter, other.activeParameter)
                && this.signatures.equals(other.signatures);
    }

    /**
     * Hashes signatures and both indexes.
     *
     * @return the combined hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return Objects.hash(this.signatures, this.activeSignature, this.activeParameter);
    }

    /**
     * Summarizes the help without the texts of the signatures.
     *
     * @return the number of signatures and both indexes
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "SignatureHelp[signatures=" + this.signatures.size() + ", activeSignature=" + this.activeSignature
                + ", activeParameter=" + this.activeParameter + ']';
    }
}
