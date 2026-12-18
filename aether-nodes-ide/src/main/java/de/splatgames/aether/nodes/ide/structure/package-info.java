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
 * Defines protocol-independent folding, document-symbol, selection-range and document-link features.
 *
 * <p>Every range uses zero-based UTF-16 offsets in an immutable file snapshot. Providers return plain values, while
 * tree-driven factories derive common folding and symbol structures without exposing protocol line or URI models.
 */
package de.splatgames.aether.nodes.ide.structure;
