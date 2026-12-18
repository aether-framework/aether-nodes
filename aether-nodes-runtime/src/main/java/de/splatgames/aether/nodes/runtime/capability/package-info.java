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
 * Provides explicit host capabilities for guest evaluation without reflective host access.
 *
 * <p>An evaluation starts with no capabilities. Embedders can grant the standard {@link GuestClock},
 * {@link GuestRandom}, {@link GuestOutput}, {@link GuestEnvironment} and {@link GuestResources} authorities or define a
 * language-specific {@link Capability} sub-interface. Each implementation is registered through
 * {@link CapabilitySet.Builder}, and a guest-visible operation requires exactly the authority it needs.
 *
 * <p>Capability sets are immutable and thread-safe. Thread safety of granted implementations remains the embedder's
 * responsibility. Deterministic evaluations use fixed or seeded implementations and snapshot external state before the
 * guest starts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.runtime.ExecutionContext
 */
package de.splatgames.aether.nodes.runtime.capability;
