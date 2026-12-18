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

package de.splatgames.aether.nodes.driver;

import de.splatgames.aether.nodes.driver.build.InterfaceCodec;
import de.splatgames.aether.nodes.driver.build.UnitCompiler;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Keeps a compiler and its optional interface codec under one type variable for build-session configuration.
 *
 * <p>Instances are immutable and thread-safe when the callbacks satisfy their own contracts.
 *
 * @param <I> language-specific interface type
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CompilerSetup<I> {

    /**
     * Stores the required unit compiler.
     */
    @NotNull
    private final UnitCompiler<I> compiler;

    /**
     * Stores the matching optional interface codec.
     */
    @Nullable
    private final InterfaceCodec<I> codec;

    /**
     * Associates one compiler with its matching codec.
     *
     * @param compiler required compiler
     * @param codec optional interface codec
     * @throws NullPointerException if {@code compiler} is {@code null}
     */
    CompilerSetup(@NotNull final UnitCompiler<I> compiler, @Nullable final InterfaceCodec<I> codec) {
        this.compiler = Objects.requireNonNull(compiler, "compiler");
        this.codec = codec;
    }

    /**
     * Returns the unit compiler.
     *
     * @return configured compiler
     */
    @NotNull
    UnitCompiler<I> compiler() {
        return this.compiler;
    }

    /**
     * Returns the codec associated with the compiler's interface type.
     *
     * @return codec, or {@code null} when dependency interfaces are disabled
     */
    @Nullable
    InterfaceCodec<I> codec() {
        return this.codec;
    }
}
