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
 * Provides experimental hooks for observing guest statements, calls and aborts during evaluation.
 *
 * <p>A tracer or debug adapter installs an
 * {@link de.splatgames.aether.nodes.runtime.debug.ExecutionHooks} instance on an
 * {@link de.splatgames.aether.nodes.runtime.ExecutionContext} or evaluator builder. An execution without hooks takes
 * the ordinary fast paths and pays no statement-event cost. The API is experimental and is not a stable debugger
 * protocol.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.runtime.debug.ExecutionHooks
 * @see de.splatgames.aether.nodes.runtime.ExecutionContext
 */
@org.jetbrains.annotations.ApiStatus.Experimental
package de.splatgames.aether.nodes.runtime.debug;
