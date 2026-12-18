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

package de.splatgames.aether.nodes.kit.config.value;

import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Represents a value computed on demand during configuration resolution.
 *
 * <p>Resolution decides when a computation runs. A definition retained only in a resolved leaf's overridden provenance
 * is never computed, each forced definition is computed at most once per resolution, and a result may itself be
 * deferred. {@link de.splatgames.aether.nodes.kit.config.ResolveOptions.Builder#forceDeferred(boolean)} set to
 * {@code false} keeps a deferred winner in the resolved entry unless a merge strategy or lookup needs its value.
 * Equality uses computation identity and includes the optional site; {@link #sameAs(ConfigValue)} uses computation
 * identity while ignoring the site. Neither operation invokes the computation.
 *
 * <p>The identity-based hash is required by identity equality. Identity hashes are never included in deterministic text
 * output or used to order output. Values are immutable and thread-safe when their computation satisfies the
 * {@link DeferredComputation} contract.
 *
 * <p>The following compiled example derives a URL from two other leaves.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=configDeferred :
 * final DeferredValue url = DeferredValue.of(context -> {
 *     final ConfigValue host = context.lookup(ConfigPath.of("server", "host"));
 *     final ConfigValue port = context.lookup(ConfigPath.of("server", "port"));
 *     if (host instanceof StringValue(final String h) && port instanceof IntegerValue(final long p)) {
 *         return StringValue.of("http://" + h + ":" + p);
 *     }
 *     return UnknownValue.of("server.host or server.port is not available");
 * });
 * }
 * <!-- @formatter:on -->
 *
 * @param computation the non-null computation, compared by identity
 * @param site the source site that introduced the deferred value, or {@code null}
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DeferredComputation
 */
public record DeferredValue(@NotNull DeferredComputation computation, @Nullable Span site) implements ConfigValue {

    /**
     * Validates and creates a deferred value.
     *
     * @throws NullPointerException if {@code computation} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public DeferredValue {
        Objects.requireNonNull(computation, "computation");
    }

    /**
     * Creates a deferred value without a provenance site.
     *
     * @param computation the non-null computation
     * @return a new deferred value with a {@code null} site
     * @throws NullPointerException if {@code computation} is {@code null}
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    public static DeferredValue of(@NotNull final DeferredComputation computation) {
        return new DeferredValue(computation, null);
    }

    /**
     * Returns the built-in deferred type name.
     *
     * @return {@code deferred}
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String typeName() {
        return "deferred";
    }

    /**
     * Compares computation identity while ignoring provenance sites.
     *
     * @param other the value to compare with
     * @return {@code true} when {@code other} carries the identical computation object
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @Override
    @Contract(pure = true)
    public boolean sameAs(@NotNull final ConfigValue other) {
        Objects.requireNonNull(other, "other");
        return other instanceof final DeferredValue deferred && this.computation == deferred.computation;
    }

    /**
     * Compares computation identity and the optional source site.
     *
     * @param other the candidate value
     * @return {@code true} when both values carry the identical computation and equal sites
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof final DeferredValue deferred
                && this.computation == deferred.computation
                && Objects.equals(this.site, deferred.site);
    }

    /**
     * Returns the hash consistent with computation identity and site equality.
     *
     * @return the identity-based structural hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return 31 * System.identityHashCode(this.computation) + Objects.hashCode(this.site);
    }

    /**
     * Returns a deterministic rendering that omits computation identity.
     *
     * @return text in the form {@code DeferredValue[site=#0:4..9]} or {@code DeferredValue[site=null]}
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String toString() {
        return "DeferredValue[site=" + this.site + "]";
    }
}
