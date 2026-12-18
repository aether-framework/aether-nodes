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
 * Carries typed artifacts through named compiler phases and records diagnostics, timings and terminal status.
 *
 * <p>{@link de.splatgames.aether.nodes.pipeline.Pipeline#start(
 * de.splatgames.aether.nodes.pipeline.Phase)} creates an immutable typed chain, while
 * {@link de.splatgames.aether.nodes.pipeline.PhaseGraph#builder()} creates an artifact-key dependency graph. Either
 * form can fan list elements out through a caller-owned executor and merges per-unit results and diagnostics in element
 * order. Run seeds provide typed read-only inputs to both forms.
 *
 * <p>Pipeline diagnostics are locationless because this layer owns no source positions; phases attach source
 * locations when they report their own diagnostics. Immutable descriptors and results are thread-safe, while each
 * phase context is confined to its invocation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.nodes.pipeline;
