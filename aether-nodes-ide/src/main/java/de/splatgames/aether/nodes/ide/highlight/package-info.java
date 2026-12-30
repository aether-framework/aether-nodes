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
 * Defines protocol-independent semantic highlighting values and classification providers.
 *
 * <p>Highlight tokens use zero-based UTF-16 offsets in an immutable file snapshot. Kinds and modifiers are collected in
 * a deterministic legend; classifiers cover syntax tokens and trivia, a filter next to a classifier keeps parts of a
 * file free of its colours, and semantic providers can add overlapping tokens that the analysis host normalizes before
 * returning them.
 */
package de.splatgames.aether.nodes.ide.highlight;
