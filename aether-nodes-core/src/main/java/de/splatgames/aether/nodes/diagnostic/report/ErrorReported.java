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

import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Proves that an error was accepted by a collector or is guaranteed to surface when it finishes.
 *
 * <p>The public API cannot construct a proof. The value is a correctness guard rather than a security boundary:
 * reflection or another class loaded into the same package can bypass Java visibility. A proof from a discarded
 * speculation, a stolen stash entry or a replaced stash entry is no longer vouched for by its collector.
 *
 * <h2>Typed failure values</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=codedPoison :
 * final ErrorReported proof = diagnostics.error(span, "unknown name");
 * final NameResult result = new NameResult.Error(proof);
 * return result instanceof NameResult.Error error
 *         && diagnostics.vouchesFor(error.proof());
 * }
 * <!-- @formatter:on -->
 *
 * <p>Equality is deliberately type-based: all proof instances compare equal and use the stable hash
 * {@code 1163022927}. This keeps memoized poisoned values equal across revisions while collector-specific validity is
 * checked by {@link Diagnostics#vouchesFor(ErrorReported)}.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Diagnostics#findErrorProof()
 */
public final class ErrorReported {

    /**
     * Stable type hash corresponding to the ASCII marker {@code ERRO}.
     */
    private static final int HASH = 0x4552524F;

    /**
     * Scope used only for collector-specific vouching.
     */
    @NotNull
    private final ProofScope scope;

    /**
     * Mints one package-controlled proof for a scope.
     *
     * @param scope the validity scope
     * @throws NullPointerException if {@code scope} is {@code null}
     */
    private ErrorReported(@NotNull final ProofScope scope) {
        this.scope = Objects.requireNonNull(scope, "scope");
    }

    /**
     * Mints a proof on behalf of its package-private scope owner.
     *
     * @param scope the validity scope
     * @return a new proof
     * @throws NullPointerException if {@code scope} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static ErrorReported create(@NotNull final ProofScope scope) {
        return new ErrorReported(scope);
    }

    /**
     * Returns the package-private scope used for collector-specific validation.
     *
     * @return the immutable scope reference
     */
    @NotNull
    @Contract(pure = true)
    ProofScope scope() {
        return this.scope;
    }

    /**
     * Compares proof values by type rather than collector identity.
     *
     * @param other the candidate value
     * @return {@code true} for every {@code ErrorReported} instance
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof ErrorReported;
    }

    /**
     * Returns the stable type hash shared by every proof.
     *
     * @return {@code 1163022927}
     */
    @Override
    public int hashCode() {
        return HASH;
    }

    /**
     * Returns the stable type name without exposing scope identity.
     *
     * @return {@code ErrorReported}
     */
    @NotNull
    @Override
    public String toString() {
        return "ErrorReported";
    }
}
