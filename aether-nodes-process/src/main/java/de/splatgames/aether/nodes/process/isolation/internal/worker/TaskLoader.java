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

package de.splatgames.aether.nodes.process.isolation.internal.worker;

import de.splatgames.aether.nodes.process.isolation.task.IsolatedTask;
import de.splatgames.aether.nodes.process.isolation.task.TaskRegistry;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Modifier;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Loads one task instance during worker initialization.
 *
 * <p>The two factories isolate registry and reflective launching behind the same evaluation-thread operation.
 * Implementations are invoked at most once by a standard worker.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@FunctionalInterface
public interface TaskLoader {

    /**
     * Loads one task selected by a registry key or binary class name.
     *
     * @param task task selector
     * @return non-null task instance
     * @throws Exception if loading or construction fails
     */
    @NotNull
    IsolatedTask<?, ?> load(@NotNull final String task) throws Exception;

    /**
     * Creates a loader that invokes factories from an immutable registry.
     *
     * @param registry task registry
     * @return a new registry-backed loader
     * @throws NullPointerException if {@code registry} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static TaskLoader of(@NotNull final TaskRegistry registry) {
        Objects.requireNonNull(registry, "registry");
        return task -> {
            Objects.requireNonNull(task, "task");
            final Supplier<? extends IsolatedTask<?, ?>> factory = registry.factory(task);
            if (factory == null) {
                throw new IllegalArgumentException("no task registered under key \"" + task + "\"");
            }
            return Objects.requireNonNull(factory.get(), "task factory returned null for key \"" + task + "\"");
        };
    }

    /**
     * Creates a loader for public task classes with public no-argument constructors.
     *
     * <p>Class loading does not initialize the selected class. Type, interface, abstractness and public-access checks
     * run before constructor lookup and invocation, so a rejected class's static initializer does not run.
     *
     * @param loader class loader used for exact binary names
     * @return a new reflective loader
     * @throws NullPointerException if {@code loader} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static TaskLoader reflective(@NotNull final ClassLoader loader) {
        Objects.requireNonNull(loader, "loader");
        return task -> reflectiveLoad(task, loader);
    }

    /**
     * Performs one checked reflective load with no deep reflection.
     *
     * @param task exact binary class name
     * @param loader class loader
     * @return constructed task
     * @throws NullPointerException if {@code task} is {@code null}
     * @throws IllegalArgumentException if the selected class cannot be used as a task
     * @throws Exception if lookup or construction fails
     */
    @NotNull
    private static IsolatedTask<?, ?> reflectiveLoad(@NotNull final String task,
            @NotNull final ClassLoader loader) throws Exception {
        Objects.requireNonNull(task, "task");
        final Class<?> type = Class.forName(task, false, loader);
        if (!IsolatedTask.class.isAssignableFrom(type)) {
            throw new IllegalArgumentException("class " + task + " does not implement IsolatedTask");
        }
        final int modifiers = type.getModifiers();
        if (type.isInterface()) {
            throw new IllegalArgumentException("task class " + task + " is an interface");
        }
        if (Modifier.isAbstract(modifiers)) {
            throw new IllegalArgumentException("task class " + task + " is abstract");
        }
        if (!Modifier.isPublic(modifiers)) {
            throw new IllegalArgumentException("task class " + task + " is not public");
        }
        final MethodHandle constructor = MethodHandles.publicLookup()
                .findConstructor(type, MethodType.methodType(void.class));
        final Object instance;
        try {
            instance = constructor.invoke();
        } catch (final Throwable failure) {
            if (failure instanceof final Exception exception) {
                throw exception;
            }
            if (failure instanceof final Error error) {
                throw error;
            }
            throw new AssertionError("constructor threw a non-exception throwable", failure);
        }
        return (IsolatedTask<?, ?>) instance;
    }
}
