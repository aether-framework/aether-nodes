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
 * Defines immutable configuration values, provenance-bearing containers, and deferred computations.
 *
 * <p>Structural equality includes list and table source sites, while
 * {@link de.splatgames.aether.nodes.kit.config.value.ConfigValue#sameAs(
 * de.splatgames.aether.nodes.kit.config.value.ConfigValue)} compares meaning without those sites. Both comparisons
 * ignore table insertion order and traverse nested containers iteratively.
 *
 * <p>The following compiled example contrasts equality with site-independent sameness.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=configSameAs :
 * final ListValue first = new ListValue(List.of(
 *         new ListValue.Element(IntegerValue.of(1), Span.of(0, 10, 11))));
 * final ListValue second = new ListValue(List.of(
 *         new ListValue.Element(IntegerValue.of(1), Span.of(1, 3, 4))));
 * // first.equals(second) -> false
 * // first.sameAs(second) -> true
 * }
 * <!-- @formatter:on -->
 *
 * <p>Values are immutable and thread-safe, subject to the payload contract of
 * {@link de.splatgames.aether.nodes.kit.config.value.OpaqueValue}. Table builders are confined to one thread. Force
 * contexts are confined to the deferred-computation call that receives them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.kit.config.value.ConfigValue
 * @see de.splatgames.aether.nodes.kit.config.value.DeferredComputation
 */
package de.splatgames.aether.nodes.kit.config.value;
