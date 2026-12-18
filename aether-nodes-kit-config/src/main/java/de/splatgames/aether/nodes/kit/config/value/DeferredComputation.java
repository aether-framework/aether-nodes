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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Computes a deferred configuration value within an active resolution context.
 *
 * <p>A computation may query other values through {@link ForceContext#lookup} and may return another deferred value,
 * which is forced in turn and counts as another force-depth frame. It is called at most once per definition in one
 * resolution, and a definition recorded only as overridden provenance is not computed. Resolution starts leaf winners
 * in first-definition order; built-in strategies force candidates in their documented candidate order, and lookups run
 * in the order chosen by the computation. The implementation must be deterministic, side-effect free, safe for
 * concurrent calls from independent resolutions, and must not retain the context after returning.
 *
 * <p>Computations run on the resolving caller's Java stack. On JDK 25 Linux x86-64, the deepest shipped winner and
 * comparison chain needs 336 KiB at the default depth of 128, leaving the required 1.5x margin on a 512 KiB platform
 * thread stack. Raising the force-depth limit requires a correspondingly larger platform-thread stack.
 *
 * <p>Malformed configuration is reported through {@link ForceContext#diagnostics()}; the computation then returns an
 * {@link UnknownValue}, optionally carrying the proof returned by the diagnostic collector. Throwing is a contract
 * violation: exceptions propagate unchanged and abort resolution.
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
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DeferredValue
 * @see ForceContext
 */
@FunctionalInterface
public interface DeferredComputation {

    /**
     * Computes one value using a context valid only for the duration of this call.
     *
     * @param context the active, thread-confined force context
     * @return the computed non-null value, which may itself be deferred or unknown
     * @throws NullPointerException if {@code context} is {@code null}
     */
    @ApiStatus.OverrideOnly
    @NotNull
    ConfigValue compute(@NotNull final ForceContext context);
}
