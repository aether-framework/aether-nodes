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

package de.splatgames.aether.nodes.process.isolation.task;

import de.splatgames.aether.nodes.process.isolation.worker.WorkerMain;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Maps stable task keys to factories used during worker initialization.
 *
 * <p>Keys preserve builder insertion order. Building snapshots the current mapping, and later builder mutation cannot
 * affect an existing registry. A factory is not invoked until initialization; a throwing factory or one that returns
 * {@code null} becomes a task-load protocol failure. Registries are immutable and thread-safe, while builders are
 * reusable and confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see IsolatedTask
 * @see WorkerMain#serve(TaskRegistry, String[])
 */
public final class TaskRegistry {

    /**
     * Factory mapping in insertion order.
     */
    @NotNull
    private final Map<String, Supplier<? extends IsolatedTask<?, ?>>> factories;

    /**
     * Stable unmodifiable key snapshot.
     */
    @NotNull
    private final List<String> keys;

    /**
     * Snapshots a builder's insertion-ordered mapping.
     *
     * @param factories source mapping
     */
    private TaskRegistry(@NotNull final Map<String, Supplier<? extends IsolatedTask<?, ?>>> factories) {
        final LinkedHashMap<String, Supplier<? extends IsolatedTask<?, ?>>> copy = new LinkedHashMap<>(factories);
        this.factories = Collections.unmodifiableMap(copy);
        this.keys = List.copyOf(copy.keySet());
    }

    /**
     * Creates a reusable empty registry builder.
     *
     * @return a new builder
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns registered keys in insertion order.
     *
     * @return an unmodifiable stable key list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<String> keys() {
        return this.keys;
    }

    /**
     * Reports whether an exact task key is registered.
     *
     * @param key exact registry key
     * @return {@code true} when a factory is registered under {@code key}
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @Contract(pure = true)
    public boolean contains(@NotNull final String key) {
        return this.factories.containsKey(Objects.requireNonNull(key, "key"));
    }

    /**
     * Finds the factory for one exact key without invoking it.
     *
     * @param key exact registry key
     * @return registered factory, or {@code null}
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @ApiStatus.Internal
    @Nullable
    @Contract(pure = true)
    public Supplier<? extends IsolatedTask<?, ?>> factory(@NotNull final String key) {
        return this.factories.get(Objects.requireNonNull(key, "key"));
    }

    /**
     * Returns a bounded summary without exposing keys or factories.
     *
     * @return registry size summary
     */
    @NotNull
    @Override
    public String toString() {
        return "TaskRegistry[keys=" + this.keys.size() + "]";
    }

    /**
     * Accumulates distinct task keys in insertion order.
     *
     * <p>Each build snapshots current entries. The builder remains mutable and reusable afterwards and is confined to
     * one thread.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * Mutable insertion-ordered factories.
         */
        @NotNull
        private final LinkedHashMap<String, Supplier<? extends IsolatedTask<?, ?>>> factories = new LinkedHashMap<>();

        /**
         * Creates an empty builder.
         */
        private Builder() {
        }

        /**
         * Registers one non-empty key exactly once.
         *
         * @param key stable non-empty task key
         * @param factory factory invoked during worker initialization
         * @return this builder
         * @throws NullPointerException if {@code key} or {@code factory} is {@code null}
         * @throws IllegalArgumentException if {@code key} is empty or already registered
         */
        @NotNull
        @Contract("_, _ -> this")
        public Builder add(@NotNull final String key,
                @NotNull final Supplier<? extends IsolatedTask<?, ?>> factory) {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(factory, "factory");
            if (key.isEmpty()) {
                throw new IllegalArgumentException("task key must not be empty");
            }
            if (this.factories.containsKey(key)) {
                throw new IllegalArgumentException("duplicate task key \"" + key + "\"");
            }
            this.factories.put(key, factory);
            return this;
        }

        /**
         * Snapshots the current key-to-factory mapping.
         *
         * @return a new immutable registry
         */
        @NotNull
        @Contract(value = "-> new", pure = true)
        public TaskRegistry build() {
            return new TaskRegistry(this.factories);
        }
    }
}
