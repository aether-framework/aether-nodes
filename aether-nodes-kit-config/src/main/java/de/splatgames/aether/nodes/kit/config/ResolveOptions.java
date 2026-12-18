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

package de.splatgames.aether.nodes.kit.config;

import de.splatgames.aether.nodes.kit.config.merge.MergePolicy;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Selects merge behavior and resource limits for one layered-configuration resolution.
 *
 * <p>The shared default uses {@link MergePolicy#defaults()} and {@link ConfigLimits#defaults()}. Options are
 * immutable and
 * thread-safe. Builders are reusable and confined to one thread; later changes never affect an already built instance.
 * Instances retain identity equality.
 *
 * <p>The following compiled example retains a deferred winner for tooling that only needs provenance.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=configProvenanceOnly :
 * final DeferredValue url = DeferredValue.of(context -> {
 *     final ConfigValue host = context.lookup(ConfigPath.of("server", "host"));
 *     final ConfigValue port = context.lookup(ConfigPath.of("server", "port"));
 *     if (host instanceof StringValue(final String h) && port instanceof IntegerValue(final long p)) {
 *         return StringValue.of("http://" + h + ":" + p);
 *     }
 *     return UnknownValue.of("server.host or server.port is not available");
 * });
 * final ResolveOptions options = ResolveOptions.builder().forceDeferred(false).build();
 * final ResolvedConfig resolved = LayeredConfig.builder()
 *         .set(Layer.DEFAULT, ConfigPath.of("server", "url"), url, null)
 *         .set(Layer.DEFAULT, ConfigPath.of("server", "host"), StringValue.of("localhost"), null)
 *         .set(Layer.DEFAULT, ConfigPath.of("server", "port"), IntegerValue.of(8080), null)
 *         .build()
 *         .resolve(options)
 *         .configOrThrow();
 * // resolved.value(ConfigPath.of("server", "url")) -> DeferredValue[site=null]
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LayeredConfig#resolve(ResolveOptions)
 */
public final class ResolveOptions {

    /**
     * Shared default options.
     */
    @NotNull
    private static final ResolveOptions DEFAULTS =
            new ResolveOptions(MergePolicy.defaults(), ConfigLimits.defaults(), true);

    /**
     * Merge policy selected for leaf resolution.
     */
    @NotNull
    private final MergePolicy mergePolicy;

    /**
     * Resource limits selected for resolution.
     */
    @NotNull
    private final ConfigLimits limits;

    /**
     * Whether resolution forces deferred winners.
     */
    private final boolean forceDeferred;

    /**
     * Creates options from validated builder state.
     *
     * @param mergePolicy the merge policy
     * @param limits the resolution limits
     * @param forceDeferred whether to force deferred winners
     */
    private ResolveOptions(@NotNull final MergePolicy mergePolicy,
            @NotNull final ConfigLimits limits,
            final boolean forceDeferred
    ) {
        this.mergePolicy = mergePolicy;
        this.limits = limits;
        this.forceDeferred = forceDeferred;
    }

    /**
     * Returns the shared default options.
     *
     * @return the immutable default instance
     */
    @Contract(pure = true)
    @NotNull
    public static ResolveOptions defaults() {
        return DEFAULTS;
    }

    /**
     * Creates a reusable builder initialized to the default policy and limits.
     *
     * @return a new single-thread-confined builder
     */
    @Contract(value = "-> new", pure = true)
    @NotNull
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns the policy used to choose a merge strategy for each leaf.
     *
     * @return the immutable merge policy
     */
    @Contract(pure = true)
    @NotNull
    public MergePolicy mergePolicy() {
        return this.mergePolicy;
    }

    /**
     * Returns the limits enforced by resolution.
     *
     * @return the immutable limits
     */
    @Contract(pure = true)
    @NotNull
    public ConfigLimits limits() {
        return this.limits;
    }

    /**
     * Reports whether resolution forces deferred winner values.
     *
     * <p>When enabled, every resolved entry whose leaf value is a deferred value holds the result of forcing its
     * deferred chain. Deferred values nested inside literal list or table values remain opaque elements. When disabled,
     * a deferred winner or deferred value returned directly by a merge strategy remains deferred in the resolved entry.
     * A merge strategy may still force candidates through
     * {@link de.splatgames.aether.nodes.kit.config.merge.MergeContext#valueOf} when it needs their values, and
     * {@link de.splatgames.aether.nodes.kit.config.value.ForceContext#lookup} always forces the value it returns. Each
     * forced result is memoized by definition identity for one resolution.
     *
     * @return {@code true} when deferred winners are forced; defaults to {@code true}
     */
    @Contract(pure = true)
    public boolean forceDeferred() {
        return this.forceDeferred;
    }

    /**
     * Returns a bounded summary of the policy, limits, and deferred-forcing setting.
     *
     * @return text in the form {@code ResolveOptions[policy=..., limits=..., forceDeferred=...]}
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String toString() {
        return "ResolveOptions[policy=" + this.mergePolicy + ", limits=" + this.limits
                + ", forceDeferred=" + this.forceDeferred + "]";
    }

    /**
     * Accumulates reusable options for immutable resolution settings.
     *
     * <p>A builder starts with the shared default policy and limits. It is confined to one thread and may build any
     * number
     * of independent option instances.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see ResolveOptions
     */
    public static final class Builder {

        /**
         * Current merge policy.
         */
        @NotNull
        private MergePolicy mergePolicy = MergePolicy.defaults();

        /**
         * Current resolution limits.
         */
        @NotNull
        private ConfigLimits limits = ConfigLimits.defaults();

        /**
         * Whether built options force deferred winners.
         */
        private boolean forceDeferred = true;

        /**
         * Creates a builder initialized to defaults.
         */
        private Builder() {
        }

        /**
         * Selects the merge policy.
         *
         * @param policy the policy to use
         * @return this builder
         * @throws NullPointerException if {@code policy} is {@code null}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder mergePolicy(@NotNull final MergePolicy policy) {
            this.mergePolicy = Objects.requireNonNull(policy, "policy");
            return this;
        }

        /**
         * Selects the resolution limits.
         *
         * @param limits the limits to use
         * @return this builder
         * @throws NullPointerException if {@code limits} is {@code null}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder limits(@NotNull final ConfigLimits limits) {
            this.limits = Objects.requireNonNull(limits, "limits");
            return this;
        }

        /**
         * Selects whether resolved deferred winners are forced.
         *
         * <p>Disabling winner forcing does not prevent a merge strategy or a deferred lookup from forcing a candidate
         * it needs to inspect.
         *
         * @param enabled whether to force deferred winners
         * @return this builder
         */
        @Contract("_ -> this")
        @NotNull
        public Builder forceDeferred(final boolean enabled) {
            this.forceDeferred = enabled;
            return this;
        }

        /**
         * Creates a new immutable options instance from the current state.
         *
         * @return a new options instance
         */
        @CheckReturnValue
        @Contract("-> new")
        @NotNull
        public ResolveOptions build() {
            return new ResolveOptions(this.mergePolicy, this.limits, this.forceDeferred);
        }
    }
}
