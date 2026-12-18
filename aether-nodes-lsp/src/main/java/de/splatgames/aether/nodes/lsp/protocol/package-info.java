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
 * Provides immutable typed values and explicit JSON codecs for the supported Language Server Protocol structures.
 *
 * <p>The package follows the Language Server Protocol 3.17 baseline and selectively represents capability-gated 3.18
 * additions. Unknown object members are ignored while decoding so peers may extend structures compatibly.
 */
@ApiStatus.Experimental
package de.splatgames.aether.nodes.lsp.protocol;

import org.jetbrains.annotations.ApiStatus;
