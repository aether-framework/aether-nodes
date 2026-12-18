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
 * Supplies structured fork/join of indexed child tasks and index-directed sibling cancellation for pipeline fan-out and
 * query engines.
 *
 * <p>The types are implementation APIs shared by the pipeline and query subsystems of this framework and by the
 * incremental query module. Applications do not need them to define or run phases or queries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
package de.splatgames.aether.nodes.pipeline.fork;

import org.jetbrains.annotations.ApiStatus;
