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
 * Provides safe compiler profiles and a level-one facade for building one C translation unit.
 *
 * <h2>Building an executable</h2>
 * {@link CBuild#detect()} discovers clang, gcc or cc and keeps absence as an inspectable result:
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=buildExecutable :
 * final CUnit unit = CUnit.of("hello.c", "#include <stdio.h>\nint main(void) { puts(\"hello\"); return 0; }\n");
 * final ToolResult result = CBuild.detect().executable(unit, output);
 * return switch (result) {
 *     case ToolResult.Succeeded succeeded -> "built " + succeeded.outputs().getFirst().getFileName();
 *     case ToolResult.Failed failed -> "failed with " + failed.diagnostics().size() + " diagnostics";
 *     case ToolResult.Crashed crashed -> "the compiler crashed";
 *     case ToolResult.Unavailable unavailable -> "no usable C compiler";
 * };
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Results</h2>
 * No compiler produces {@code AN0785}; an unsupported clang-family version produces {@code AN0786}. Compiler rejections
 * and warnings about generated code are {@code AN0787} and {@code AN0788}; crashes are {@code AN0789}. Undefined linker
 * symbols remain user errors under {@code AN0790}, and other link configuration failures remain codeless errors.
 * Success declares only the requested absolute output path.
 *
 * <h2>Generated-code contract</h2>
 * {@link de.splatgames.aether.nodes.process.toolchain.c.CSafetyProfile} supplies the defined-behaviour baseline, hard
 * conversion guards, optimisation mode and reproducible debug-path mapping. {@link
 * de.splatgames.aether.nodes.process.toolchain.c.CUnit} carries opaque presumed names and an optional mapping from
 * generated positions to guest spans. C emission helpers can produce text and mappings in that shape without creating a
 * module dependency from process to emission.
 *
 * <p>Build values and units are immutable and thread-safe under their documented mapping condition. Every build owns an
 * independent temporary directory and process.
 */
package de.splatgames.aether.nodes.process.toolchain.c;
