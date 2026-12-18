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
 * Provides revisioned, cancellable incremental evaluation over the core query definitions.
 *
 * <p>Hosts update external inputs through {@link de.splatgames.aether.nodes.query.IncrementalQueryEngine#update} and
 * open a {@link de.splatgames.aether.nodes.query.Snapshot} for a consistent revision. Providers continue to express all
 * tracked reads through the core {@link de.splatgames.aether.nodes.pipeline.query.QueryContext} API. Loader-backed
 * inputs are fetched lazily and shared, while per-definition LRU bounds and revision-age sweeping bound retained query
 * values and metadata.
 *
 * <p>Engines and snapshots are thread-safe and accept concurrent root reads. Reads share in-progress work, park on
 * foreign claims and retry cross-task cycles with fresh root tasks. Configured executors enable concurrent
 * {@link de.splatgames.aether.nodes.pipeline.query.QueryContext#forkAll} fan-out; the engine neither creates nor closes
 * executor threads. Provider contexts and input writers remain confined to their active callbacks.
 */
@ApiStatus.Experimental
package de.splatgames.aether.nodes.query;

import org.jetbrains.annotations.ApiStatus;
