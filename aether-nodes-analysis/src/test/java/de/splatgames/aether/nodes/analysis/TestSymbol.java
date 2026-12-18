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

package de.splatgames.aether.nodes.analysis;

import org.jetbrains.annotations.NotNull;

/**
 * Provides a compact structural symbol used by analysis tests.
 *
 * @param name the declaration name
 * @param namespace the declaration namespace
 * @param syntaxContext the hygiene context
 * @author Erik Pförtner
 * @since 0.1.0
 */
record TestSymbol(@NotNull Name name, @NotNull Namespace namespace, int syntaxContext) implements Symbol {
}
