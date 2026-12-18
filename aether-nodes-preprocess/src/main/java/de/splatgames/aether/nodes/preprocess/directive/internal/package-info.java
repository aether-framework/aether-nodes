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
 * Supplies the shared conditional state machine and directive reporting used by preprocessing engines.
 *
 * <p>Types are public only so sibling text and token engine packages can share one implementation. They are mutable or
 * callback-oriented implementation details without compatibility guarantees.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@org.jetbrains.annotations.ApiStatus.Internal
package de.splatgames.aether.nodes.preprocess.directive.internal;
