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
 * Supplies deterministic floating-point, integer and text operations for guest languages.
 *
 * <p>Language implementations use ordered maps such as {@link java.util.LinkedHashMap} or {@link java.util.TreeMap}
 * when iteration order reaches guest-visible results. They avoid identity-derived hashes and route clock and random
 * access through explicit runtime capabilities rather than process-global APIs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.runtime.determinism.GuestMath
 * @see de.splatgames.aether.nodes.runtime.determinism.GuestText
 * @see de.splatgames.aether.nodes.runtime.determinism.OverflowPolicy
 */
package de.splatgames.aether.nodes.runtime.determinism;
