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
 * Defines memoized, key-addressed computations for the core pipeline middle end.
 *
 * <p>Query and input definitions are identity-compared values normally declared as constants. Providers use method
 * references and read every dependency through their {@link de.splatgames.aether.nodes.pipeline.query.QueryContext}.
 * A batch evaluator computes each definition-and-key pair at most once, except that fixpoint cycle recovery re-invokes
 * cycle participants until they converge. It retains all successful memos until the evaluator is discarded, detects
 * cycles and records ordered side-channel values through accumulators.
 *
 * <p>Definitions, published memos and query results are immutable and thread-safe. A query context is confined to one
 * active task. A safely published batch evaluator accepts concurrent root reads; it serializes execution only when they
 * address the same slot, parks waiters and detects dependency cycles across task waits and fan-out joins. Providers,
 * input loaders, description functions and listeners can be invoked concurrently and must safely access captured state.
 */
package de.splatgames.aether.nodes.pipeline.query;
