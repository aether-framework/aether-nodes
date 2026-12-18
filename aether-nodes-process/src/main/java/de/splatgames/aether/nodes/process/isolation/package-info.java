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
 * Runs trusted evaluation tasks in worker JVMs over a bounded JSON-RPC protocol.
 *
 * <h2>Threat model</h2>
 * The task (your evaluator class) is trusted code; the input (a guest program, a configuration, data) is not. The
 * worker process protects the host process from the input's effects on the evaluator: crashes, memory exhaustion,
 * runaway execution and JVM state corruption. It does so by running the evaluator in a separate JVM with hard heap,
 * metaspace, direct-memory, code-cache, stack and wall-clock limits, and by talking to it only through a bounded,
 * validated JSON-RPC protocol. The worker runs with the same operating-system privileges as the host. It does not
 * restrict file-system or network access, CPU share or resident memory unless a {@link LaunchWrapper} providing such
 * confinement is configured, and then it reports only that the wrapper was used. It does not defend against
 * vulnerabilities in the JVM or the operating system. If the evaluator exposes host capabilities to the input, the
 * input has them.
 *
 * <h2>API map</h2>
 * Worker-side code implements {@link IsolatedTask}, receives {@link TaskContext}, may register stable keys through
 * {@link TaskRegistry}, and serves through {@link WorkerMain} and {@link IsolationProtocol}. Host-side code uses
 * {@link Isolation} for one fresh-worker task, combines {@link WorkerSpec}, {@link ClassPath}, and
 * {@link IsolationLimits} for launch configuration, or opens a raw {@link WorkerConnection}. Host code runs many tasks
 * on warm workers through {@link WorkerPool} (configured with {@link RecyclePolicy}, observed through
 * {@link PoolStatistics}) and opts into content-keyed JDK AOT caches through {@link AotCache}. Settled task outcomes
 * use {@link IsolationResult}, whose host diagnostics are identified by {@link IsolationCodes}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.nodes.process.isolation;

import de.splatgames.aether.nodes.process.isolation.limit.IsolationLimits;
import de.splatgames.aether.nodes.process.isolation.pool.PoolStatistics;
import de.splatgames.aether.nodes.process.isolation.pool.RecyclePolicy;
import de.splatgames.aether.nodes.process.isolation.pool.WorkerPool;
import de.splatgames.aether.nodes.process.isolation.task.IsolatedTask;
import de.splatgames.aether.nodes.process.isolation.task.TaskContext;
import de.splatgames.aether.nodes.process.isolation.task.TaskRegistry;
import de.splatgames.aether.nodes.process.isolation.worker.AotCache;
import de.splatgames.aether.nodes.process.isolation.worker.ClassPath;
import de.splatgames.aether.nodes.process.isolation.worker.LaunchWrapper;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerConnection;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerMain;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerSpec;
