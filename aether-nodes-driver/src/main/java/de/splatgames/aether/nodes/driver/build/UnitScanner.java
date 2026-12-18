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

package de.splatgames.aether.nodes.driver.build;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.driver.input.UnitId;
import de.splatgames.aether.nodes.source.SourceUnit;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;

import java.util.SortedSet;

/**
 * Discovers compile-time unit dependencies from one loaded source.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=unitScanner :
 * final UnitScanner scanner = (unit, resolver, diagnostics) -> {
 *     final SortedSet<UnitId> dependencies = new java.util.TreeSet<>();
 *     for (final String line : unit.text().asString().lines().toList()) {
 *         if (!line.startsWith("import ")) {
 *             continue;
 *         }
 *         final UnitId dependency = resolver.resolve(unit, line.substring("import ".length()));
 *         if (dependency != null) {
 *             dependencies.add(dependency);
 *         }
 *     }
 *     return dependencies;
 * };
 * return scanner;
 * }
 * <!-- @formatter:on -->
 *
 * <p>The resolver associates {@code unit} with its planned identity, so scanners resolve references with
 * {@link UnitResolver#resolve(SourceUnit, String)} instead of deriving an identity from a display name.
 * The returned set is read after the call and must contain stable unit ids in natural order. The driver ignores
 * the source unit itself and ids that are not planned inputs. Language diagnostics go to the private collector and are
 * delivered to the build collector in scan order. Throwing or returning {@code null} is an internal compiler error for
 * the scanned unit.
 *
 * <p>The driver may call one instance concurrently for different source units. Implementations are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see UnitResolver
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface UnitScanner {

    /**
     * Returns source dependencies in natural unit-id order.
     *
     * @param unit loaded source unit
     * @param resolver resolver restricted to planned units
     * @param diagnostics private collector for scan diagnostics
     * @return non-null sorted dependency ids
     * @throws Exception if scanner infrastructure fails unexpectedly; the driver converts it to diagnostics
     */
    @Blocking
    @NotNull
    SortedSet<UnitId> dependencies(@NotNull final SourceUnit unit,
            @NotNull final UnitResolver resolver,
            @NotNull final Diagnostics diagnostics) throws Exception;
}
