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
 * Provides names, symbols, resolution outcomes, diagnostics and canonicalising tables for semantic analysis.
 *
 * <p>{@link de.splatgames.aether.nodes.analysis.Name}, {@link de.splatgames.aether.nodes.analysis.Namespace} and
 * {@link de.splatgames.aether.nodes.analysis.Symbol} define the vocabulary used by lookup. Resolution operations return
 * immutable {@link de.splatgames.aether.nodes.analysis.Resolution} values, and
 * {@link de.splatgames.aether.nodes.analysis.ResolutionDiagnostics} converts failures to the codes declared by
 * {@link de.splatgames.aether.nodes.analysis.AnalysisCodes}. The
 * {@link de.splatgames.aether.nodes.analysis.scope.Scope} and
 * {@link de.splatgames.aether.nodes.analysis.scope.LexicalEnv} types provide reusable lexical environments, while
 * {@link de.splatgames.aether.nodes.analysis.graph.ScopeGraph} models labelled, cyclic and deferred relationships.
 * {@link de.splatgames.aether.nodes.analysis.unify.Unifier} supports language-defined type inference, and
 * {@link de.splatgames.aether.nodes.analysis.lattice.Lattice} supplies ordered analysis values. Names and result values
 * are thread-safe; mutable tables and graph builders state their own confinement requirements.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.nodes.analysis;
