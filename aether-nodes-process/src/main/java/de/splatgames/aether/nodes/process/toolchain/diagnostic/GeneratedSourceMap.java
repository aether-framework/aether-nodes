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

package de.splatgames.aether.nodes.process.toolchain.diagnostic;

import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * Maps a generated source position to the guest span that produced it.
 *
 * <p>Generated lines and UTF-16 columns are zero-based. Implementations return {@code null} for positions without an
 * origin and must not throw for any integer pair. An output source map from the emit module matches directly through
 * {@code OutputSourceMap::originAt}.
 *
 * <p>An implementation shared between location mappers is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LocationMapper#of(PresumedNames, de.splatgames.aether.nodes.source.SourceMap, String, String,
 *         GeneratedSourceMap)
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface GeneratedSourceMap {

    /**
     * Finds the guest origin of one generated position.
     *
     * @param line zero-based generated line
     * @param column zero-based generated UTF-16 column
     * @return the producing guest span, or {@code null}
     */
    @Nullable
    Span originAt(final int line, final int column);
}
