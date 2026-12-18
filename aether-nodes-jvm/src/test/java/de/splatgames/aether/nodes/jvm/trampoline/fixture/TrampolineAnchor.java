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

package de.splatgames.aether.nodes.jvm.trampoline.fixture;

import org.jetbrains.annotations.NotNull;

import java.lang.invoke.MethodHandles;

/**
 * Supplies a full-privilege lookup for the trampoline fixture package.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TrampolineAnchor {

    /**
     * Full-privilege lookup whose class owns the fixture run-time package.
     */
    @NotNull
    public static final MethodHandles.Lookup LOOKUP = MethodHandles.lookup();
}
