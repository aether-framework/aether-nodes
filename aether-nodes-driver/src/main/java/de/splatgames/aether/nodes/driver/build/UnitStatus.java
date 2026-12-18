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

package de.splatgames.aether.nodes.driver.build;

/**
 * Classifies the final treatment of one planned compilation unit.
 *
 * <p>Event writers use lower-case kebab spellings of the constant names. Later releases may add constants, so
 * source-compatible switches use a {@code default} branch. Constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum UnitStatus {

    /**
     * The compiler ran without reporting an error and outputs committed successfully.
     */
    COMPILED,

    /**
     * The result was replayed from the build cache without running the compiler.
     */
    CACHED,

    /**
     * Loading, compilation, resource exhaustion, or output commit failed.
     */
    FAILED,

    /**
     * The job did not start because the build collector reached its error limit.
     */
    SKIPPED,

    /**
     * Cancellation prevented the job from finishing or its result from committing.
     */
    CANCELLED
}
