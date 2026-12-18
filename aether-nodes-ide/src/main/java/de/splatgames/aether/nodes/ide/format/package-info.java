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
 * Defines client formatting options and the protocol-independent formatting provider interface.
 *
 * <p>A provider returns complete formatted file text. The analysis host compares that text with the current immutable
 * snapshot and returns minimal, line-aligned replacements in current-text UTF-16 offsets.
 */
package de.splatgames.aether.nodes.ide.format;
