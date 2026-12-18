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
 * Provides labelled scope graphs, path policies, deferred edges and graph-specific diagnostics.
 *
 * <p>Path patterns compile to immutable deterministic automata. Label orders group edge labels and declarations into
 * shadowing tiers. A {@link de.splatgames.aether.nodes.analysis.graph.ScopeGraph.Builder} freezes declarations and
 * static edges, then evaluates deferred targets through bounded snapshot passes. Frozen graphs support deterministic
 * resolution, path-bearing candidates, completion and DOT output; build outcomes can be converted to diagnostics by
 * {@link de.splatgames.aether.nodes.analysis.graph.ScopeGraphDiagnostics}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.nodes.analysis.graph;
