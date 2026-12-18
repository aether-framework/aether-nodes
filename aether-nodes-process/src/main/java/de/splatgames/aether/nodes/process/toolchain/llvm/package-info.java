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
 * Defines the supported LLVM version window and probes clang for module target headers.
 *
 * <h2>Version window</h2>
 * {@link de.splatgames.aether.nodes.process.toolchain.llvm.LlvmWindow#supported()} accepts LLVM 17 through the newest
 * major exercised by the release toolchain matrix. Its untested-allowing form keeps the minimum while admitting newer
 * versions and Apple clang builds without a known upstream mapping:
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=checkLlvmWindow :
 * final ToolInstallation clang = ToolchainProbe.system().find(ToolKind.CLANG);
 * if (clang == null) {
 *     return "no clang installation";
 * }
 * final Diagnostic problem = LlvmWindow.supported().check(clang);
 * return problem == null
 *         ? "LLVM " + clang.version().llvmMajor().getAsInt() + " is supported"
 *         : problem.message().toPlainString();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Target probing</h2>
 * {@link de.splatgames.aether.nodes.process.toolchain.llvm.LlvmTarget} reads the canonical triple and data layout from
 * one empty textual-IR module produced by clang. The returned header belongs to that concrete installation and is kept
 * with generated IR rather than reconstructed from a target name:
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=probeLlvmTarget :
 * final LlvmTarget target = LlvmTarget.probe(clang, null);
 * if (target == null) {
 *     return "";
 * }
 * return target.header() + "define i32 @main() {\n  ret i32 0\n}\n";
 * }
 * <!-- @formatter:on -->
 *
 * <p>Window and target values are immutable and thread-safe. Target probes are blocking and own independent process
 * resources.
 */
package de.splatgames.aether.nodes.process.toolchain.llvm;
