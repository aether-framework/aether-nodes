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

package de.splatgames.aether.nodes.pipeline.query;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Identifies an ordered side channel whose values accompany query results.
 *
 * <p>Accumulator identity, rather than its name, selects a family. Values emitted by a provider are retained beside
 * its memo and can be collected transitively with {@link QueryEngine#accumulated(QueryDef, Object, Accumulator)}.
 * {@link #DIAGNOSTICS} receives every diagnostic accepted by a provider's collector.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. The numeric index is an internal process-wide implementation detail and
 * callers must not rely on its value or on the index assigned to {@link #DIAGNOSTICS}.
 *
 * @param <T> the side-channel value type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see QueryEngine
 */
@SuppressWarnings("UnusedTypeParameter")
public final class Accumulator<T> {

    /**
     * Process-wide dense accumulator-index source.
     */
    private static final AtomicInteger NEXT_INDEX = new AtomicInteger();

    /**
     * Built-in family for accepted provider diagnostics.
     */
    public static final Accumulator<Diagnostic> DIAGNOSTICS = Accumulator.of("diagnostics");

    /**
     * Stable display name.
     */
    @NotNull
    private final String name;

    /**
     * Dense process-wide internal index.
     */
    private final int index;

    /**
     * Creates one identity-compared accumulator family.
     *
     * @param name the non-blank display name
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is blank
     * @throws IllegalStateException if the process has exhausted non-negative indices
     */
    private Accumulator(@NotNull final String name) {
        this.name = requireName(name);
        this.index = nextIndex();
    }

    /**
     * Creates a distinct accumulator family with the supplied display name.
     *
     * @param <T> the side-channel value type
     * @param name the non-blank display name
     * @return a new identity-compared family
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is blank
     * @throws IllegalStateException if the process has exhausted non-negative indices
     */
    @NotNull
    @Contract("_ -> new")
    public static <T> Accumulator<T> of(@NotNull final String name) {
        return new Accumulator<>(name);
    }

    /**
     * Returns the stable display name used in diagnostics and debugger views.
     *
     * @return the name supplied at construction
     */
    @NotNull
    @Contract(pure = true)
    public String name() {
        return this.name;
    }

    /**
     * Returns the dense process-wide storage index.
     *
     * <p>The value is internal and has no stable meaning across process runs.
     *
     * @return a non-negative storage index
     */
    @ApiStatus.Internal
    @Contract(pure = true)
    public int index() {
        return this.index;
    }

    /**
     * Returns a bounded display form without accumulated values.
     *
     * @return the family name
     */
    @NotNull
    @Override
    public String toString() {
        return "Accumulator[" + this.name + "]";
    }

    /**
     * Validates a definition-style name without normalizing whitespace.
     *
     * @param name the candidate name
     * @return the original non-blank name
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is blank
     */
    @NotNull
    private static String requireName(@NotNull final String name) {
        final String checked = Objects.requireNonNull(name, "name");
        if (checked.isBlank()) {
            throw new IllegalArgumentException("an accumulator name must not be blank");
        }
        return checked;
    }

    /**
     * Allocates one non-negative dense process-wide index.
     *
     * @return the allocated index
     * @throws IllegalStateException if the process has exhausted non-negative indices
     */
    private static int nextIndex() {
        final int result = NEXT_INDEX.getAndIncrement();
        if (result < 0) {
            throw new IllegalStateException("too many accumulators");
        }
        return result;
    }
}
