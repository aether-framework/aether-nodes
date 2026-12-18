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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.runtime.RuntimeCodes;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.Serial;
import java.util.Objects;

/**
 * Reports an attempted guest operation whose exact host capability was not granted.
 *
 * <p>The exception is stackless and suppression-free, but it is not an evaluation abort. A guest-language catch
 * construct may handle it and continue without poisoning its execution context.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=capabilityDenied :
 * try {
 *     return CapabilitySet.none().require(Greeter.class).greet("guest");
 * } catch (final CapabilityDeniedException denied) {
 *     return denied.capability().getSimpleName() + " denied";
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CapabilitySet#require(Class)
 */
public final class CapabilityDeniedException extends RuntimeException {

    /**
     * Preserves the serialized field form across releases.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Exact capability interface that was requested.
     */
    @NotNull
    private final Class<? extends Capability> capability;

    /**
     * Creates a stackless denial for an exact capability interface.
     *
     * @param capability the requested interface
     * @throws NullPointerException if {@code capability} is {@code null}
     */
    CapabilityDeniedException(@NotNull final Class<? extends Capability> capability) {
        super(null, null, false, false);
        this.capability = Objects.requireNonNull(capability, "capability");
    }

    /**
     * Returns the exact capability interface that was requested.
     *
     * @return the missing interface identity
     */
    @NotNull
    @Contract(pure = true)
    public Class<? extends Capability> capability() {
        return this.capability;
    }

    /**
     * Computes the denial message with the interface binary name rendered as code.
     *
     * @return the plain {@code AN0659} message
     */
    @NotNull
    @Override
    public String getMessage() {
        return RuntimeCodes.CAPABILITY_DENIED.template()
                .bind(Arg.code("capability", this.capability.getName()))
                .toPlainString();
    }

    /**
     * Converts the denial to an {@code AN0659} error diagnostic.
     *
     * @param span the guest operation location, or {@code null} for a locationless diagnostic
     * @return a new immutable error diagnostic
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    @SuppressWarnings("CheckReturnValue")
    public Diagnostic toDiagnostic(@Nullable final Span span) {
        final Diagnostic.Builder builder = Diagnostic.builder(
                RuntimeCodes.CAPABILITY_DENIED,
                RuntimeCodes.CAPABILITY_DENIED.template()
                        .bind(Arg.code("capability", this.capability.getName())));
        if (span != null) {
            builder.label(Label.primary(span));
        }
        return builder.build();
    }
}
