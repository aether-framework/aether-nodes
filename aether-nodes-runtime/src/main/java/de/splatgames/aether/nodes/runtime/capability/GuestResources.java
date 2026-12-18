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

package de.splatgames.aether.nodes.runtime.capability;

import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Grants guest code access to external resources through a host-selected resolver and its policy.
 *
 * <p>The resolver controls canonical identity, sandbox roots, symbolic-link policy, size limits and its own environment
 * allow-list. Language code calls {@link de.splatgames.aether.nodes.runtime.ExecutionContext#checkpoint()} immediately
 * before a potentially blocking resolver operation, then supplies its own
 * {@link de.splatgames.aether.nodes.control.Cancellation} to resolver loading or listing. The evaluator watchdog can
 * thereby interrupt blocking host work without exposing its cancellation object through the execution context.
 *
 * <h2>Thread safety</h2>
 * The standard wrapper is immutable and thread-safe. {@link ResourceResolver} requires the wrapped resolver itself to
 * be thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ResourceResolver
 * @see CapabilitySet
 */
@FunctionalInterface
public interface GuestResources extends Capability {

    /**
     * Returns the resolver and policy granted to the guest.
     *
     * @return the non-null resolver supplied by the host
     */
    @NotNull
    ResourceResolver resolver();

    /**
     * Wraps a resolver as a guest capability without changing its policy.
     *
     * @param resolver the resolver to grant
     * @return a new immutable wrapper around the same resolver instance
     * @throws NullPointerException if {@code resolver} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static GuestResources of(@NotNull final ResourceResolver resolver) {
        return new StandardCapabilities.ResolverResources(Objects.requireNonNull(resolver, "resolver"));
    }
}
