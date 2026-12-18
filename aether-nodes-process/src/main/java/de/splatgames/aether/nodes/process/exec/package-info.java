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
 * Executes external programs with explicit input, environment, output, cancellation, and termination policies.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=runTool :
 * final ExecResult result = Exec.run(Command.of(program, "-version"));
 * if (!result.succeeded()) {
 *     return result.diagnostics().getFirst().message().toPlainString();
 * }
 * return result.stderr().utf8().lines().findFirst().orElse("");
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Execution contract</h2>
 * Programs are resolved to absolute normalized paths before launch. A command uses a fresh temporary working directory,
 * a minimal child environment, empty standard input, bounded head-and-tail capture, a finite output cap, and a timeout
 * unless the caller selects different policies. Child and operating-system failures are represented by
 * {@link de.splatgames.aether.nodes.process.exec.ExecOutcome}; nulls and invalid configuration remain API misuse.
 *
 * <p>Capture pumps are platform daemon threads started before {@link
 * de.splatgames.aether.nodes.process.exec.Exec#start}
 * returns, so a full pipe cannot prevent the direct child from completing. On the JDK, a descendant that keeps a pipe
 * open after the direct child exits can still race with the JDK process reaper. When a local pump remains blocked after
 * the configured drain grace, Linux scans the known pipe identities for holders and terminates each holder found. Clean
 * local end-of-stream settles without a drain-grace delay. Systems without that facility detach capture when a pump
 * remains blocked after the configured drain grace.
 * {@link de.splatgames.aether.nodes.process.exec.Streams.ToFiles} avoids that pipe race. Its caller-owned redirect
 * files can continue receiving descendant writes after the direct child exits, although the result captures only bytes
 * present at settlement.
 *
 * <p>Termination snapshots descendants before signalling, requests normal termination when the platform supports it,
 * waits for one shared grace period, and then requests forcible termination. Every internal wait is bounded. Containers
 * should run an init process such as {@code tini} or {@code docker run --init} so orphaned processes are reaped.
 * Windows has no cooperative normal-termination distinction and detached or re-parented processes may escape tree
 * discovery. macOS and other systems without procfs detach lingering capture and can count a zombie as alive until the
 * forcible wait expires. Linux and Windows command sizes are prevalidated. Windows argument quoting and the default
 * refusal of {@code .bat} and {@code .cmd} programs are part of the execution contract; {@link
 * de.splatgames.aether.nodes.process.exec.ArgumentFiles} supplies response-file and Java argument-file text.
 *
 * <h2>Confidentiality</h2>
 * Redacted command arguments are replaced in Nodes command text and diagnostic fields, including literal occurrences in
 * the stderr note of a failed child. Nodes-generated text does not include environment values. The JDK logger named
 * {@code java.lang.ProcessBuilder} can independently log command arguments at trace level, so applications handling
 * secrets must configure that logger accordingly.
 *
 * <h2>Thread safety</h2>
 * Configuration and result values are immutable and thread-safe. A
 * {@link de.splatgames.aether.nodes.process.exec.RunningProcess} is thread-safe and owns resources until it settles or
 * is
 * closed. Callers should always use it in try-with-resources.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.nodes.process.exec;
