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
 * Collects diagnostics, applies reporting policy and supplies proof tokens for failed results.
 *
 * <p>The central {@link de.splatgames.aether.nodes.diagnostic.report.Diagnostics} collector accepts immutable
 * diagnostics in deterministic order. Policies map lint severity, suppress selected reports, deduplicate exact values
 * and bound visible errors and warnings. Error-producing calls return an unforgeable-through-public-API
 * {@link de.splatgames.aether.nodes.diagnostic.report.ErrorReported} value for typed failure results.
 *
 * <h2>Basic collection</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=collectErrors :
 * final Diagnostics diagnostics = Diagnostics.create();
 * final ErrorReported proof = diagnostics.error(span, "expected an expression");
 * final DiagnosticList result = diagnostics.finish();
 * return result.size() + ":" + diagnostics.vouchesFor(proof);
 * }
 * <!-- @formatter:on -->
 *
 * <p>Collectors and their builders are confined to one thread. Parallel workers use
 * {@link de.splatgames.aether.nodes.diagnostic.report.Diagnostics#fork()} and join each child on its parent in the
 * required output order.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.nodes.diagnostic.report;
