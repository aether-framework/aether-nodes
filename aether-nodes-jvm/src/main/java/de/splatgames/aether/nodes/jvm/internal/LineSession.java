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

package de.splatgames.aether.nodes.jvm.internal;

import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.classfile.constantpool.ConstantPoolBuilder;
import java.lang.constant.ClassDesc;
import java.util.SortedMap;

/**
 * Bridges a public line-mapping strategy to one class emission without exposing mutable recorder operations publicly.
 *
 * <p>A session binds exactly once, attaches to the bound class's constant pool, and finishes exactly once from the
 * emitter's perspective. Finishing is idempotent so exceptional paths can close a session without losing its mappings.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LineSessions
 */
@ApiStatus.Internal
public interface LineSession {

    /**
     * Claims the session for one emitted class.
     *
     * @param owner the class-or-interface descriptor being emitted
     * @throws NullPointerException if {@code owner} is {@code null}
     * @throws IllegalArgumentException if the session was already bound to a class
     */
    void bind(@NotNull final ClassDesc owner);

    /**
     * Attaches the session to the constant pool shared by every code builder of the bound class.
     *
     * @param pool the bound class's constant-pool builder
     * @throws NullPointerException if {@code pool} is {@code null}
     * @throws IllegalStateException if the session has not been bound or has finished
     */
    void attach(@NotNull final ConstantPoolBuilder pool);

    /**
     * Returns the source-file name requested by the strategy.
     *
     * @return a non-empty value representable by a class-file UTF-8 entry
     */
    @NotNull
    String sourceFileName();

    /**
     * Returns the first sticky line-mapping abort.
     *
     * @return the retained abort, or {@code null} while no mapping failed
     */
    @Nullable
    LineAbort failure();

    /**
     * Ends mapping and returns a fresh ascending copy of all recorded entries.
     *
     * @return source spans keyed by their written JVM line numbers
     * @throws IllegalStateException if the session has never been bound
     */
    @NotNull
    SortedMap<Integer, Span> finish();
}
