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
 * Discovers external compilers, LLVM utilities, linkers and WebAssembly tools as immutable installations.
 *
 * <h2>Usage</h2>
 * {@link de.splatgames.aether.nodes.process.toolchain.ToolchainProbe#system()} supplies the ordinary host probe:
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=findClang :
 * final ToolInstallation clang = ToolchainProbe.system().find(ToolKind.CLANG);
 * if (clang == null) {
 *     return "no clang installation";
 * }
 * return clang.version().number() + " " + clang.executable();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Running a tool</h2>
 * An {@link de.splatgames.aether.nodes.process.toolchain.Invocation} combines a discovered installation with operation
 * arguments, declared files, parser and source-mapping policies. Tool failures are returned as result variants:
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=invokeExternalTool :
 * final Invocation invocation = Invocation.builder(compiler)
 *         .arguments("-c", "-o", object.toString(), source.toString())
 *         .input(source)
 *         .output(object)
 *         .build();
 * final ToolResult result = InvocationRunner.builder().build().run(invocation);
 * return switch (result) {
 *     case ToolResult.Succeeded succeeded -> "built " + succeeded.outputs().size() + " file";
 *     case ToolResult.Failed failed -> "failed with " + failed.diagnostics().size() + " diagnostics";
 *     case ToolResult.Crashed crashed -> "crashed";
 *     case ToolResult.Unavailable unavailable -> "missing " + unavailable.kind();
 * };
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Results and diagnostics</h2>
 * Non-zero exits, missing declared outputs, compiler crashes and unavailable programs remain inspectable result values.
 * {@code AN0785} reports an unavailable installation, {@code AN0787} rejected generated code, {@code AN0788} a warning
 * about generated code, {@code AN0789} a crash, {@code AN0790} an undefined linker symbol, and {@code AN0791} output
 * that could not be interpreted. Cancellation and interruption throw
 * {@link de.splatgames.aether.nodes.control.CancelledException} instead of returning a tool failure.
 *
 * <h2>Response files</h2>
 * Long GNU-family invocations can use private UTF-8 response files without moving installation prefix arguments. Failed
 * generated-code runs can retain bounded caller-owned reproduction bundles when the runner is configured with a
 * preservation directory.
 *
 * <h2>Discovery</h2>
 * A configured executable is exclusive for its kind. Otherwise discovery considers applicable {@code CC}, {@code AR},
 * {@code LLVM_CONFIG}, {@code LLVM_HOME}, {@code LLVM_ROOT}, {@code WASI_SDK_PATH}, and {@code BINARYEN_ROOT} values;
 * LLVM bindirs; {@code PATH}; and platform known locations, in that order. Version-suffixed names precede an
 * unversioned name within each directory and sort by numeric major descending.
 *
 * <p>Probe children receive only the platform's minimal launch variables from the discovery snapshot, followed by
 * {@code LC_ALL=C} and {@code LANG=C}. Results are memoized in memory by file identity, child environment and effective
 * process limits. No result is persisted. Probe configurations are immutable and thread-safe; copies share the
 * concurrent memo.
 *
 * <p>Windows environment names compare case-insensitively and program discovery honours {@code PATHEXT}. Batch scripts
 * can be candidates but the execution layer refuses them unless a trusted caller opts in, so ordinary discovery rejects
 * them as start failures.
 *
 * <h2>C and LLVM facades</h2>
 * The {@link de.splatgames.aether.nodes.process.toolchain.c.CBuild C build facade} supplies the level-one path from
 * generated C to an object or executable. {@link de.splatgames.aether.nodes.process.toolchain.llvm.LlvmWindow} declares
 * the supported LLVM range. {@link de.splatgames.aether.nodes.process.toolchain.llvm.LlvmTarget} probes
 * installation-specific module headers.
 *
 * <h2>Thread safety</h2>
 * Installations, invocations, results, probes and runners are immutable and thread-safe. Builders are reusable but
 * confined to one thread. Concurrent runs own independent process and temporary-file resources.
 */
package de.splatgames.aether.nodes.process.toolchain;
