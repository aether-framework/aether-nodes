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
 * Demonstrates bounded computed-configuration scripts and evaluation in reusable isolated workers.
 *
 * <p>The {@code confscript} language has lazy value definitions, recursive functions, conditionals, wrapping integer
 * arithmetic, configuration bindings and capability-controlled output and randomness. {@link
 * de.splatgames.aether.nodes.examples.conf.script.ConfScripts} compiles expressions to runtime closures and evaluates
 * them under cooperative limits. {@link de.splatgames.aether.nodes.examples.conf.script.ConfIsolation} sends the same
 * program to a worker pool with hard process limits. The command-line route runs as
 * {@code java -cp ... de.splatgames.aether.nodes.examples.conf.script.ConfIsolation app.conf derived.script}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.nodes.examples.conf.script;
