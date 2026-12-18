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
 * Provides experimental incremental relexing over token buffers with recorded restart metadata.
 *
 * <p>The API rebuilds only the affected token interval when a lexer state permits a safe restart, then reuses a shifted
 * suffix after matching a recorded state. Full tokenization remains the reference result.
 */
@org.jetbrains.annotations.ApiStatus.Experimental
package de.splatgames.aether.nodes.ide.relex;
