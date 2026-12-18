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

package de.splatgames.aether.nodes.pipeline.query.parity;

import org.jetbrains.annotations.NotNull;

/**
 * Verifies one engine-neutral cycle-recovery contract against fresh query engines.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public interface CycleFixture {

    /**
     * Returns the stable parameterized-test display name.
     *
     * @return the non-blank fixture name
     */
    @NotNull
    String name();

    /**
     * Builds fresh definitions and engines, then verifies the fixture's literal outcomes.
     *
     * @param factory the engine factory under test
     */
    void verify(@NotNull final QueryEngineFactory factory);
}
