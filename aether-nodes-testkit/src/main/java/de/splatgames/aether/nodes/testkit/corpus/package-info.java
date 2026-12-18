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
 * Builds runner-agnostic tests from compatibility-stable golden-directory and corpus-file layouts.
 *
 * <p>Relative roots resolve against {@code basedir}, then {@code user.dir}. Golden directories may interpret the last
 * {@code ok} or {@code err} directory segment, while corpus cases use {@code :ok} and {@code :error} attributes.
 * Builders are single-thread confined; generated case bodies may execute in parallel and serialize shared-file writes.
 * Corpus updates reject snapshot text that cannot round-trip through the file format without changing its cases.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.nodes.testkit.corpus;
