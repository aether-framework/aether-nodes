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
 * Provides the level-one language facade for tokenization, parsing, syntax-tree construction and diagnostics.
 *
 * <p>{@link de.splatgames.aether.nodes.Language} composes the independent core building blocks into a reusable
 * language definition, while {@link de.splatgames.aether.nodes.LanguageResult} retains every artifact needed to
 * inspect or render one call. The lower-level packages do not depend on the facade package. Applications may move
 * from the facade to those building blocks without changing their lexer or grammar callbacks.
 */
package de.splatgames.aether.nodes;
