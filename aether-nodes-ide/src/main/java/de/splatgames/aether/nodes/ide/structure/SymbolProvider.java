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

package de.splatgames.aether.nodes.ide.structure;

import de.splatgames.aether.nodes.ide.FeatureContext;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Computes hierarchical document symbols for one immutable file snapshot.
 *
 * <p>Top-level symbols and every child list are in document order. The host preserves that order after validating the
 * ranges. A provider runs on the request thread, must poll the context cancellation token and must not retain the
 * context after return. Implementations must be thread-safe. A language server makes a call up to four times for one
 * request when changes interrupt it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Symbols
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface SymbolProvider {

    /**
     * Computes top-level document symbols.
     *
     * @param context the active per-request feature context
     * @return non-null top-level symbols in document order
     */
    @NotNull
    List<DocumentSymbol> symbols(@NotNull final FeatureContext context);
}
