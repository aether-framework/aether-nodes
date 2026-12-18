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
 * Supplies deterministic graph algorithms over dense integer node identifiers.
 *
 * <p>Graphs number nodes from zero through {@code nodeCount() - 1} and designate one entry. Results use {@code -1} as
 * the sentinel for a missing node, return ordered data in ascending order unless stated otherwise, and copy every array
 * exposed to callers. Result objects are immutable and safe to share between threads.
 *
 * <p>All traversals are iterative. Operations proportional to graph size provide overloads accepting
 * {@link de.splatgames.aether.nodes.control.Cancellation}. {@link de.splatgames.aether.nodes.ir.graph.DirectedGraph}
 * is the entry point for adapting a language's control-flow model or building an immutable adjacency graph.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.nodes.ir.graph;
