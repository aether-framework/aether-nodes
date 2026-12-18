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

package de.splatgames.aether.nodes.kit.jvmsig.oracle;

import de.splatgames.aether.nodes.kit.jvmsig.internal.JvmNames;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Implements an iterative, flattened chain of class oracles.
 *
 * <p>Flattening prevents call-stack growth and makes both associations of a chain use the same component order.
 *
 * <h2>Thread safety</h2>
 * <p>The immutable component list makes instances thread-safe when every component obeys the SPI contract.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ClassOracle#orElse(ClassOracle)
 */
final class ChainedOracle implements ClassOracle {

    /**
     * The flattened components in lookup order.
     */
    @NotNull
    private final List<ClassOracle> components;

    /**
     * Freezes an already flattened component list.
     *
     * @param components the components in lookup order
     */
    private ChainedOracle(@NotNull final List<ClassOracle> components) {
        this.components = List.copyOf(components);
    }

    /**
     * Flattens two oracles into a newly allocated chain.
     *
     * @param first the receiver-side oracle or chain
     * @param next the following oracle or chain
     * @return a new chain retaining every component in order
     */
    @NotNull
    static ClassOracle combine(@NotNull final ClassOracle first, @NotNull final ClassOracle next) {
        final List<ClassOracle> flattened = new ArrayList<>();
        append(flattened, first);
        append(flattened, next);
        return new ChainedOracle(flattened);
    }

    /**
     * Adds one oracle's flattened components without recursion.
     *
     * @param destination the list being assembled
     * @param oracle the oracle or already flattened chain
     */
    private static void append(@NotNull final List<ClassOracle> destination,
            @NotNull final ClassOracle oracle) {
        if (oracle instanceof final ChainedOracle chain) {
            destination.addAll(chain.components);
        } else {
            destination.add(oracle);
        }
    }

    /**
     * Returns the first present answer, otherwise the strongest aggregate status.
     *
     * @param internalName the name passed unchanged to every consulted component
     * @return the first present answer, an unknown value when any component was unsure, or an absent value
     * @throws NullPointerException if {@code internalName} is {@code null}
     * @throws IllegalStateException if a component returns {@code null} or answers for another name
     * @throws RuntimeException if a component fails
     */
    @Override
    @NotNull
    public ClassInfo lookup(@NotNull final String internalName) {
        Objects.requireNonNull(internalName, "internalName");
        final List<ClassInfo> unknownAnswers = new ArrayList<>();
        for (final ClassOracle component : this.components) {
            final ClassInfo answer = CachingOracle.requireAnswer(
                    component, internalName, component.lookup(internalName));
            if (answer.status() == LookupStatus.PRESENT) {
                return answer;
            }
            if (answer.status() == LookupStatus.UNKNOWN) {
                unknownAnswers.add(answer);
            }
        }
        return unknownAnswers.isEmpty() ? ClassInfo.absent(internalName) : ClassInfo.unknown(internalName);
    }

    /**
     * Returns a bounded rendering of flattened components in lookup order.
     *
     * @return text such as {@code ClassOracle.orElse[ClassOracle.none(), ClassOracle.of(1 classes)]}
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String toString() {
        return JvmNames.bounded("ClassOracle.orElse" + this.components);
    }
}
