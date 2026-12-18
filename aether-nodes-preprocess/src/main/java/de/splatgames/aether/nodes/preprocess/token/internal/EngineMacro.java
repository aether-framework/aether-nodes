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

package de.splatgames.aether.nodes.preprocess.token.internal;

import de.splatgames.aether.nodes.source.ExpansionKind;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Supplies engine-only expansion semantics for selected procedural macro adapters.
 *
 * <p>Ordinary procedural macros do not implement the hook and retain procedural expansion provenance plus Prosser
 * self-painting. Internal adapters may select a more specific expansion kind or permit their own emitted name to be
 * rescanned. Implementations must return stable values because the engine queries this hook while recognizing,
 * scheduling, and recording an invocation, including before and after its callback.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public interface EngineMacro {

    /**
     * Returns the provenance kind assigned to expansion units and reduced-detail groups.
     *
     * @return the non-null expansion kind
     */
    @NotNull
    ExpansionKind expansionKind();

    /**
     * Reports whether emitted rows receive the invoked macro name in their hide set.
     *
     * @return {@code true} for ordinary Prosser self-painting, or {@code false} to permit recursive rescanning
     */
    boolean hidesOwnName();
}
