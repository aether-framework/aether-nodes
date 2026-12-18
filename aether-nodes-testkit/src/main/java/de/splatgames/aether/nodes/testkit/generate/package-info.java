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
 * Provides deterministic seed resolution and bounded generators for language tests.
 *
 * <p>{@link de.splatgames.aether.nodes.testkit.generate.FragmentVocabulary} establishes a sorted fragment normal form,
 * {@link de.splatgames.aether.nodes.testkit.generate.TokenSequenceGenerator} produces token-like text and
 * {@link de.splatgames.aether.nodes.testkit.generate.EditGenerator} produces valid UTF-16 edit cases. Their exact
 * random draw sequences for a given seed are compatibility promises.
 *
 * <p>Vocabulary and edit values are immutable and thread-safe. Generators are mutable and confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.nodes.testkit.generate;
