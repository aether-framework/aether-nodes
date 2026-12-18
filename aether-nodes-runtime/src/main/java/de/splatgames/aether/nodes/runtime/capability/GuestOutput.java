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

import de.splatgames.aether.nodes.runtime.EvaluationAbort;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.OutputLimitExceeded;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Delivers guest text to a host sink after charging the evaluation's output budget.
 *
 * <p>Language code calls {@link #write(CharSequence, ExecutionContext)}, never {@link #deliver(CharSequence)}. Charging
 * occurs before delivery and counts UTF-16 units. A rejected charge reports {@code AN0655} and delivers nothing; a sink
 * failure after an accepted charge does not refund it. Discarded output is charged by the same rule.
 *
 * <h2>Granting standard capabilities</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=grantStandardCapabilities :
 * final StringBuilder sink = new StringBuilder();
 * final CapabilitySet capabilities = CapabilitySet.builder()
 *         .grant(GuestClock.class, GuestClock.fixed(Instant.EPOCH))
 *         .grant(GuestRandom.class, GuestRandom.seeded(42L))
 *         .grant(GuestOutput.class, GuestOutput.to(sink))
 *         .grant(GuestEnvironment.class, GuestEnvironment.of(Map.of("MODE", "test")))
 *         .grant(GuestResources.class, GuestResources.of(ResourceResolvers.denyAll()))
 *         .build();
 * final ExecutionContext context = ExecutionContext.builder().capabilities(capabilities).build();
 * context.capabilities().require(GuestOutput.class).write("ok", context);
 * return sink + " " + capabilities.types().size();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * The discarding implementation is immutable and thread-safe. An appendable-backed implementation has the thread-safety
 * contract of its target and performs no synchronization. A user implementation defines its own contract.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExecutionContext#output(long)
 * @see CapabilitySet
 */
@FunctionalInterface
public interface GuestOutput extends Capability {

    /**
     * Delivers text to the host sink without performing output accounting.
     *
     * <p>The default {@link #write(CharSequence, ExecutionContext)} method is the sole language-facing entry point.
     * Calling the callback directly bypasses output accounting.
     *
     * @param text the non-null text supplied by the accounting wrapper
     */
    @ApiStatus.OverrideOnly
    void deliver(@NotNull final CharSequence text);

    /**
     * Charges and then delivers guest output as one ordered operation.
     *
     * <p>The caller must not mutate a mutable {@link CharSequence} between entry and return. The length is read once,
     * charged, and then the same sequence object is delivered. An exception from the sink propagates after the charge
     * has been counted and the charge is not refunded.
     *
     * @param text the guest text to deliver
     * @param context the execution context charged for its UTF-16 length
     * @throws NullPointerException if {@code text} or {@code context} is {@code null}
     * @throws OutputLimitExceeded if the charge would exceed the output limit
     * @throws EvaluationAbort if the context was already poisoned
     * @throws java.io.UncheckedIOException if an appendable-backed sink reports an I/O failure
     * @throws RuntimeException if another host sink rejects the text
     */
    default void write(@NotNull final CharSequence text, @NotNull final ExecutionContext context) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(context, "context");
        final int length = text.length();
        context.output(length);
        this.deliver(text);
    }

    /**
     * Creates an output sink backed by an {@link Appendable}.
     *
     * <p>An {@link java.io.IOException} from the target is exposed as an {@link java.io.UncheckedIOException} with the
     * message {@code guest output could not be written}. The wrapper never includes the target's contents in its string
     * representation.
     *
     * @param target the host appendable receiving each delivered sequence
     * @return a new appendable-backed output capability
     * @throws NullPointerException if {@code target} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static GuestOutput to(@NotNull final Appendable target) {
        return new StandardCapabilities.AppendableOutput(Objects.requireNonNull(target, "target"));
    }

    /**
     * Returns the shared sink that discards delivered text after accounting.
     *
     * @return the shared discarding output capability
     */
    @NotNull
    @Contract(pure = true)
    static GuestOutput discarding() {
        return StandardCapabilities.DiscardingOutput.INSTANCE;
    }
}
