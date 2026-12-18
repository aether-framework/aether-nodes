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

package de.splatgames.aether.nodes.ide;

import org.jetbrains.annotations.Range;

/**
 * Identifies one path within the lifetime of a single {@link AnalysisHost}.
 *
 * <p>Identifiers are dense, start at zero, are assigned when a host first sees a path and are never reused by that
 * host. Assignment depends on event order, so IDE output is ordered by {@link VfsPath} rather than by identifier. An
 * identifier carries no host identity: using an identifier from another host can silently name a different file.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @param index the host-local non-negative dense index
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Analysis#fileId(VfsPath)
 */
public record FileId(@Range(from = 0, to = Integer.MAX_VALUE) int index) {

    /**
     * Validates the host-local index.
     *
     * @throws IllegalArgumentException if {@code index} is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FileId {
        if (index < 0) {
            throw new IllegalArgumentException("index must be non-negative: " + index);
        }
    }
}
