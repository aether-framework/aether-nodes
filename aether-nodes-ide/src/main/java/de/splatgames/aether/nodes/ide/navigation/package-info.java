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
 * Defines protocol-independent hover, definition, reference and document-highlight values and provider interfaces.
 *
 * <p>Every offset is a zero-based UTF-16 offset into the current immutable text of the named file. Providers run under
 * one analysis snapshot, while returned immutable values remain valid after later workspace revisions.
 */
package de.splatgames.aether.nodes.ide.navigation;
