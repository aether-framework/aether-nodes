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

package de.splatgames.aether.nodes.process.toolchain;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.OptionalInt;

/**
 * Maps selected Apple clang build families to their upstream LLVM major.
 *
 * <p>The table is maintained by hand when an Xcode toolchain can be tied to an upstream LLVM branch. An unknown build
 * remains unknown rather than being inferred from neighbouring entries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class AppleLlvm {

    /**
     * Prevents instantiation of the table holder.
     */
    private AppleLlvm() {
    }

    /**
     * Returns the upstream LLVM major associated with an Apple clang build family's leading component.
     *
     * @param build leading build component, such as {@code 1500} from {@code clang-1500.3.9.4}
     * @return the known upstream LLVM major, or an empty value when the table has no exact row
     */
    @NotNull
    @Contract(pure = true)
    static OptionalInt upstreamMajor(final int build) {
        return switch (build) {
            case 1500 -> OptionalInt.of(16);
            case 1600 -> OptionalInt.of(17);
            case 1700 -> OptionalInt.of(19);
            default -> OptionalInt.empty();
        };
    }
}
