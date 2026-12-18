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
 * Parses compatibility-stable annotated fixtures into immutable virtual files, locations and selections.
 *
 * <p>All offsets index stripped file text in UTF-16 code units. Header and annotation lines are absent from that text,
 * as are cursor markers. Caret annotations use physical source columns and translate through removed cursor markers.
 * Parsed fixture values are immutable and thread-safe; malformed markup is test-author misuse.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.nodes.testkit.fixture;
