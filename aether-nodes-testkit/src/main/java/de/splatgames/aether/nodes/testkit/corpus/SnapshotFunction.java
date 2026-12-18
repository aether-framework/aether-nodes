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

package de.splatgames.aether.nodes.testkit.corpus;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Computes deterministic snapshot text for one golden-directory or corpus input.
 *
 * <p>A generated case invokes the function once for its current input and normalizes the returned text before
 * comparison. Implementations must be thread-safe because runner adapters may execute independent cases in parallel.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see GoldenDirectory#snapshot(String, SnapshotFunction)
 * @see Corpus#expected(SnapshotFunction)
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface SnapshotFunction {

    /**
     * Computes snapshot text for one input.
     *
     * @param input exact decoded input text
     * @return deterministic snapshot text
     * @throws Exception if snapshot computation cannot complete
     */
    @NotNull
    String snapshot(@NotNull final String input) throws Exception;
}
