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
 * Shows small texts between the characters of a file, such as the type of something that is written without one.
 *
 * <p>A language registers an {@link de.splatgames.aether.nodes.ide.hints.InlayHintProvider}. It returns an
 * {@link de.splatgames.aether.nodes.ide.hints.InlayHint} for each text in the part of the file that an editor shows,
 * and computes a costly tooltip only when the user points at one.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see de.splatgames.aether.nodes.ide.Analysis#inlayHints
 * @see de.splatgames.aether.nodes.ide.Analysis#resolveInlayHint
 */
package de.splatgames.aether.nodes.ide.hints;
