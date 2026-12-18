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
 * Defines policies, strategies, call-scoped contexts, and outcomes for merging layered configuration leaves.
 *
 * <p>{@link de.splatgames.aether.nodes.kit.config.merge.MergePolicy} selects a strategy by normalized path prefix. A
 * strategy receives effective values through a {@link de.splatgames.aether.nodes.kit.config.merge.MergeContext} and
 * returns a validated {@link de.splatgames.aether.nodes.kit.config.merge.MergeOutcome}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.kit.config.LayeredConfig
 */
package de.splatgames.aether.nodes.kit.config.merge;
