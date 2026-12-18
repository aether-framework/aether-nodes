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
 * Performs an additional assertion for one decoded golden-directory or corpus case.
 *
 * <p>Implementations must be thread-safe because runner adapters may execute independent generated cases in parallel.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see GoldenDirectory#check(CaseCheck)
 * @see Corpus#check(CaseCheck)
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface CaseCheck {

    /**
     * Checks one named input and throws when its contract is not satisfied.
     *
     * @param caseName slash-separated relative path for a golden directory, or declared name for a corpus case
     * @param input exact decoded input text
     * @throws Exception if the check fails or cannot complete
     */
    void check(@NotNull final String caseName, @NotNull final String input) throws Exception;
}
