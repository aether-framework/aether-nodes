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

package de.splatgames.aether.nodes.testkit;

import org.jetbrains.annotations.ApiStatus;

/**
 * Executes the body of a runner-agnostic test case.
 *
 * <p>Runner adapters invoke implementations and decide how to report any thrown value. Implementations may capture
 * mutable test state and are responsible for any thread-safety their runner requires.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TestCase
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface TestBody {

    /**
     * Executes the test body once.
     *
     * @throws Throwable when the test fails or cannot complete
     */
    void run() throws Throwable;
}
