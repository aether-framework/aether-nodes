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
 * Provides protocol-independent IDE queries over preprocessing provenance.
 *
 * <p>{@link de.splatgames.aether.nodes.preprocess.ide.ExpansionNavigator} reads a
 * {@link de.splatgames.aether.nodes.source.SourceMap} populated by either preprocessing engine. It maps editable input
 * into expanded occurrences, maps output back to navigation and rename targets, enumerates expansions at an invocation,
 * and materializes virtual expansion text.
 * {@link de.splatgames.aether.nodes.preprocess.ide.RenameFeasibility} describes
 * whether a set of output occurrences can become independent source edits, while
 * {@link de.splatgames.aether.nodes.preprocess.ide.RejectReason} classifies failures.
 *
 * <h2>Provenance detail</h2>
 * <table class="striped">
 *     <caption>IDE mapping by preprocessing detail</caption>
 *     <thead>
 *         <tr><th>Detail</th><th>Token engine</th><th>Text engine</th></tr>
 *     </thead>
 *     <tbody>
 *         <tr><td>{@code FULL}</td><td>Arguments map one-to-one</td><td>Substitution arguments map one-to-one</td></tr>
 *         <tr><td>{@code FLATTENED}</td><td>Arguments map one-to-one</td><td>Substitutions are synthesized</td></tr>
 *         <tr><td>{@code NONE}</td><td>Macro output is not editable</td>
 *             <td>Substitution output is not editable</td></tr>
 *     </tbody>
 * </table>
 *
 * <p>At {@code NONE} detail, token locations exposed directly by
 * {@link de.splatgames.aether.nodes.preprocess.token.ExpandedTokens} use the whole invocation as their public anchor.
 * IDE rename checks instead use spans in the parsed {@code PREPROCESSED_OUTPUT} assembly, where the same output is
 * represented as synthesized and is rejected safely.
 *
 * <h2>Thread safety</h2>
 * Navigators and result values are immutable and thread-safe. They retain the source map supplied at construction and
 * observe its thread-safe lazy indexes and materialized text.
 */
package de.splatgames.aether.nodes.preprocess.ide;
