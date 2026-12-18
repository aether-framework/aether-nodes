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

package de.splatgames.aether.nodes.kit.jvmsig.internal.compile;

import de.splatgames.aether.nodes.kit.jvmsig.model.TypeParameter;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeVariable;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Retains ordered type-parameter frames and applies lexical shadowing by linear search.
 *
 * <p>The first frame is searched first. Compilation places method parameters before declaring-class and enclosing-class
 * frames. Frames are small, so a linear search avoids hash-order concerns and keeps shadowing explicit.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class Scope {

    /**
     * Immutable frames in lookup order.
     */
    @NotNull
    private final List<List<TypeParameter>> frames;

    /**
     * Copies frames in lookup order.
     *
     * @param frames type-parameter frames
     * @throws NullPointerException if a list or element is {@code null}
     */
    public Scope(@NotNull final List<List<TypeParameter>> frames) {
        Objects.requireNonNull(frames, "frames");
        final List<List<TypeParameter>> copied = new ArrayList<>();
        for (int frameIndex = 0; frameIndex < frames.size(); frameIndex++) {
            final List<TypeParameter> frame = Objects.requireNonNull(frames.get(frameIndex),
                    "frames[" + frameIndex + "]");
            copied.add(List.copyOf(frame));
        }
        this.frames = List.copyOf(copied);
    }

    /**
     * Returns an empty scope.
     *
     * @return a fresh immutable empty scope
     */
    @NotNull
    public static Scope empty() {
        return new Scope(List.of());
    }

    /**
     * Returns a scope with one frame prepended.
     *
     * @param frame type parameters with highest precedence
     * @return a new scope
     * @throws NullPointerException if {@code frame} or an element is {@code null}
     */
    @NotNull
    public Scope withFirst(@NotNull final List<TypeParameter> frame) {
        Objects.requireNonNull(frame, "frame");
        final List<List<TypeParameter>> combined = new ArrayList<>();
        combined.add(List.copyOf(frame));
        combined.addAll(this.frames);
        return new Scope(combined);
    }

    /**
     * Finds a formal type variable by lexical precedence.
     *
     * @param name exact source name
     * @return a new variable carrying the parameter's erasure, or {@code null}
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    public TypeVariable find(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        for (final List<TypeParameter> frame : this.frames) {
            for (final TypeParameter parameter : frame) {
                if (parameter.name().equals(name)) {
                    return new TypeVariable(name, parameter.erasure());
                }
            }
        }
        return null;
    }

    /**
     * Returns copied frames for deterministic suggestion collection.
     *
     * @return an unmodifiable deep list in lookup order
     */
    @NotNull
    public @Unmodifiable List<List<TypeParameter>> frames() {
        return this.frames;
    }
}
