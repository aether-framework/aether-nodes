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

/**
 * Supplies call-by-need guest values with execution accounting, failure memoization and cycle diagnostics.
 *
 * <p>Each language chooses where laziness is part of its semantics. Lazy computations use the supplied execution
 * context for every charge and remain confined to its evaluating thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.runtime.lazy.Thunk
 * @see de.splatgames.aether.nodes.runtime.lazy.ThunkComputation
 * @see de.splatgames.aether.nodes.runtime.ThunkCycleDetected
 */
package de.splatgames.aether.nodes.runtime.lazy;
