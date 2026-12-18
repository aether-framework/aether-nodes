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

package de.splatgames.aether.nodes.lex;

/**
 * Supplies the base record frame for lexers that do not configure a language-specific mode.
 *
 * <p>A lexer that switches on its own mode type supplies a matching base through
 * {@link LexOptions#withInitialModes(ModeStack)} rather than observing this framework frame.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
record DefaultMode() implements LexMode {
}
