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
 * Supplies the public compiler-driver facade, process entry point, exit status and diagnostic declarations.
 *
 * <p>{@link de.splatgames.aether.nodes.driver.CompilerDriver} is the level-one entry for building and embedding a
 * compiler program; {@link de.splatgames.aether.nodes.driver.DriverMain} adds deliberate process termination. The
 * subpackages provide typed command-line parsing, content keys and caches, build planning and execution, watch mode,
 * logical input and output identities, and diagnostic reporting. Public values are immutable and thread-safe unless
 * their own documentation states a confined lifecycle.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.nodes.driver;
