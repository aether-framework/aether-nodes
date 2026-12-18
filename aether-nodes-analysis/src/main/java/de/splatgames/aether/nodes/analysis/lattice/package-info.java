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
 * Provides ordered join-semilattice and lattice building blocks for monotone analyses.
 *
 * <p>Join moves upward: bottom represents no information or an unreached state, while top represents conflicting or
 * maximally imprecise information. The framework implementations returned by
 * {@link de.splatgames.aether.nodes.analysis.lattice.Flat} and
 * {@link de.splatgames.aether.nodes.analysis.lattice.Lattices} are immutable and thread-safe, subject to the stated
 * thread-safety of component values and component lattices.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.nodes.analysis.lattice;
