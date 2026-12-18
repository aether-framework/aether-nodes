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

package de.splatgames.aether.nodes.process.toolchain.c;

import de.splatgames.aether.nodes.process.toolchain.ToolInstallation;
import de.splatgames.aether.nodes.process.toolchain.ToolKind;
import de.splatgames.aether.nodes.process.toolchain.ToolVendor;
import de.splatgames.aether.nodes.process.toolchain.diagnostic.DiagnosticParsers;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Classifies C compiler installations through the public toolchain model.
 *
 * <p>The C facade cannot access the toolchain package's family marker. Built-in clang, gcc and cc drivers are accepted,
 * clang-cl and non-compiler built-ins are rejected, and open custom kinds remain usable as C drivers. The related
 * vendor and kind classification in {@link DiagnosticParsers#bestFor(ToolInstallation)} chooses a diagnostic syntax
 * rather
 * than deciding whether a tool may compile C; both sites must remain aligned when a built-in compiler kind is added.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CCompilers {

    /**
     * Prevents construction of the package utility.
     */
    private CCompilers() {
    }

    /**
     * Reports whether an installation can be used as a GNU-style C compiler driver.
     *
     * @param tool candidate installation
     * @return {@code true} for clang, gcc, cc or an open custom kind
     * @throws NullPointerException if {@code tool} is {@code null}
     */
    static boolean isCCompiler(@NotNull final ToolInstallation tool) {
        final ToolKind kind = Objects.requireNonNull(tool, "tool").kind();
        if (kind.equals(ToolKind.CLANG_CL)) {
            return false;
        }
        return !ToolKind.builtIn().contains(kind)
                || kind.equals(ToolKind.CLANG) || kind.equals(ToolKind.GCC) || kind.equals(ToolKind.CC);
    }

    /**
     * Reports whether an installation uses upstream or Apple clang option spellings.
     *
     * @param tool candidate installation
     * @return {@code true} for upstream LLVM and Apple version authorities
     * @throws NullPointerException if {@code tool} is {@code null}
     */
    static boolean isClangFamily(@NotNull final ToolInstallation tool) {
        final ToolVendor vendor = Objects.requireNonNull(tool, "tool").version().vendor();
        return vendor == ToolVendor.UPSTREAM_LLVM || vendor == ToolVendor.APPLE;
    }
}
