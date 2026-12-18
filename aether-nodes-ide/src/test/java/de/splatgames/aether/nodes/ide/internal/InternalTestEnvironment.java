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

package de.splatgames.aether.nodes.ide.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.FileLoader;
import de.splatgames.aether.nodes.ide.IdeLimits;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.source.SourceMap;
import org.jetbrains.annotations.NotNull;

/**
 * Creates minimal host environments for internal unit tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class InternalTestEnvironment {

    /**
     * Prevents construction of the test fixture holder.
     */
    private InternalTestEnvironment() {
        throw new AssertionError("no instances");
    }

    /**
     * Creates a generation environment around caller-owned source and file registries.
     *
     * @param registry the file registry to install
     * @param sources the source lineage to install
     * @param generation the generation number
     * @return a fresh environment whose provider and analysis supplier are unused
     */
    @NotNull
    static HostEnvironment create(@NotNull final FileRegistry registry, @NotNull final SourceMap sources,
                                  final int generation) {
        final LanguageFeatures features = LanguageFeatures.builder("internal-test")
                .syntax((text, sourceMap, unit, diagnostics, cancellation) -> {
                    throw new AssertionError("syntax provider is unused");
                })
                .build();
        return new HostEnvironment(
                features,
                IdeLimits.defaults(),
                FileLoader.none(),
                registry,
                sources,
                Cancellation.NONE,
                generation,
                () -> {
                    throw new AssertionError("analysis supplier is unused");
                },
                ThreadLocal.withInitial(() -> 0));
    }
}
