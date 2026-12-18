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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Exposes an explicit snapshot of selected environment variables to guest code.
 *
 * <p>A missing variable and a variable the host did not allow are deliberately indistinguishable: both return
 * {@code null}. {@link #of(Map)} snapshots supplied names and values, while {@link #fromProcess(Set)} reads only the
 * requested process names once. Name matching of a process snapshot follows {@link System#getenv(String)} on the host,
 * but later lookup uses the exact spelling supplied to the factory.
 *
 * <p>Standard implementations list at most 16 sorted names in {@link Object#toString()} and never include values
 * because values can contain secrets.
 *
 * <h2>Thread safety</h2>
 * Standard snapshots are immutable and thread-safe. A user implementation defines its own thread-safety contract.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CapabilitySet
 */
@FunctionalInterface
public interface GuestEnvironment extends Capability {

    /**
     * Finds one guest-visible environment value.
     *
     * @param name the exact variable name
     * @return the snapshotted value, or {@code null} when absent or not allowed
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    String variable(@NotNull final String name);

    /**
     * Creates an environment from a defensive snapshot of a map.
     *
     * <p>The input is traversed once into immutable entries before validation. Names are then ordered by natural
     * {@link String} order, which is UTF-16 code-unit order. Later changes to the input map or its entries are
     * invisible. Work and storage are linear in the number of supplied entries.
     *
     * @param variables the allowed names and their values
     * @return a new immutable environment snapshot
     * @throws NullPointerException if {@code variables}, a variable name or a value is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static GuestEnvironment of(@NotNull final Map<String, String> variables) {
        Objects.requireNonNull(variables, "variables");
        final List<Map.Entry<String, String>> snapshot = new ArrayList<>(variables.size());
        for (final Map.Entry<String, String> entry : variables.entrySet()) {
            snapshot.add(new AbstractMap.SimpleImmutableEntry<>(entry.getKey(), entry.getValue()));
        }
        final TreeMap<String, String> sorted = new TreeMap<>();
        for (final Map.Entry<String, String> entry : snapshot) {
            final String name = Objects.requireNonNull(entry.getKey(), "variable name");
            final String value = entry.getValue();
            if (value == null) {
                throw new NullPointerException("value of " + name);
            }
            sorted.put(name, value);
        }
        return new StandardCapabilities.SnapshotEnvironment(sorted);
    }

    /**
     * Creates an environment by snapshotting an allow-list from the current process.
     *
     * <p>Names are copied, validated and sorted before the process is read. Each exact spelling is read once in
     * ascending UTF-16 order; absent variables are omitted. Process matching follows the platform, including
     * case-insensitive
     * matching on platforms where {@link System#getenv(String)} has that behaviour. Work is linear apart from sorting.
     *
     * @param names the exact process variable spellings to allow
     * @return a new immutable snapshot containing the present requested values
     * @throws NullPointerException if {@code names} or one of its elements is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new")
    static GuestEnvironment fromProcess(@NotNull final Set<String> names) {
        Objects.requireNonNull(names, "names");
        final List<String> snapshot = new ArrayList<>(names.size());
        for (final String name : names) {
            snapshot.add(name);
        }
        final TreeSet<String> sortedNames = new TreeSet<>();
        for (final String name : snapshot) {
            sortedNames.add(Objects.requireNonNull(name, "variable name"));
        }
        final TreeMap<String, String> values = new TreeMap<>();
        for (final String name : sortedNames) {
            final String value = System.getenv(name);
            if (value != null) {
                values.put(name, value);
            }
        }
        return new StandardCapabilities.SnapshotEnvironment(values);
    }
}
