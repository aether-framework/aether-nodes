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

package de.splatgames.aether.nodes.jvm.define;

import de.splatgames.aether.nodes.jvm.EmittedClass;
import org.jetbrains.annotations.NotNull;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Defines one immutable generated batch child-first while delegating every other name to its parent.
 *
 * <p>Only a class-loader subclass can call {@link #defineClass(String, byte[], int, int)}. Per-name loading locks allow
 * unrelated generated classes to load concurrently and prevent duplicate definition of one batch member.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class GeneratedClassLoader extends ClassLoader {

    /**
     * Next process-local loader suffix; the counter is never rendered by framework diagnostics.
     */
    @NotNull
    private static final AtomicLong NEXT_ID = new AtomicLong(1L);

    /**
     * Immutable batch indexed by dot-separated binary name.
     */
    @NotNull
    private final Map<String, EmittedClass> batch;

    static {
        registerAsParallelCapable();
    }

    /**
     * Creates an isolated loader with a unique diagnostic-friendly VM name.
     *
     * @param parent the loader used for names outside the generated batch
     * @param batch the generated classes indexed by binary name
     * @throws NullPointerException if an argument, key or value is {@code null}
     */
    GeneratedClassLoader(@NotNull final ClassLoader parent, @NotNull final Map<String, EmittedClass> batch) {
        super(nextName(), Objects.requireNonNull(parent, "parent"));
        this.batch = Map.copyOf(Objects.requireNonNull(batch, "batch"));
    }

    /**
     * Loads batch names child-first and every other name through normal parent-first delegation.
     *
     * @param name the binary class name
     * @param resolve whether to resolve the loaded class before returning
     * @return the already loaded, newly defined or delegated class
     * @throws ClassNotFoundException if neither this loader nor its parent can provide the name
     */
    @NotNull
    @Override
    protected Class<?> loadClass(@NotNull final String name, final boolean resolve) throws ClassNotFoundException {
        if (!this.batch.containsKey(name)) {
            return super.loadClass(name, resolve);
        }
        synchronized (this.getClassLoadingLock(name)) {
            Class<?> loaded = this.findLoadedClass(name);
            if (loaded == null) {
                final byte[] bytes = Objects.requireNonNull(this.batch.get(name), "batch class").bytes();
                loaded = this.defineClass(name, bytes, 0, bytes.length);
            }
            if (resolve) {
                this.resolveClass(loaded);
            }
            return loaded;
        }
    }

    /**
     * Allocates the next loader name within the framework class loader.
     *
     * @return a name of the form {@code aether-generated-N}
     */
    @NotNull
    private static String nextName() {
        return "aether-generated-" + NEXT_ID.getAndIncrement();
    }

    /**
     * Returns the loader's VM-visible unique name.
     *
     * @return the same value as {@link #getName()}
     */
    @NotNull
    @Override
    public String toString() {
        return this.getName();
    }
}
