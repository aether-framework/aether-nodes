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

package de.splatgames.aether.nodes.format.internal;

import de.splatgames.aether.nodes.format.Doc;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Represents one explicit-stack action in the printer.
 *
 * <p>Document and fill commands retain their indentation and mode. Exit commands delimit annotation contents without a
 * recursive callback or document wrapper.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public sealed interface PrintCommand permits PrintCommand.DocCommand, PrintCommand.FillCommand,
        PrintCommand.ExitCommand {

    /**
     * Prints one document under a fixed indentation and mode.
     *
     * @param indentation the indentation to use after a line break
     * @param mode the current flat or break mode
     * @param doc the document to process
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record DocCommand(@NotNull Indentation indentation, @NotNull PrintMode mode, @NotNull Doc doc)
            implements PrintCommand {

        /**
         * Rejects a missing command component.
         *
         * @throws NullPointerException if any component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public DocCommand {
            Objects.requireNonNull(indentation, "indentation");
            Objects.requireNonNull(mode, "mode");
            Objects.requireNonNull(doc, "doc");
        }
    }

    /**
     * Resumes a fill at an even content index without copying its remaining parts.
     *
     * @param indentation the indentation inherited by remaining parts
     * @param mode the enclosing mode used for the following remainder
     * @param fill the source fill document
     * @param index the next part index, from zero through the part count
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record FillCommand(@NotNull Indentation indentation, @NotNull PrintMode mode, @NotNull Doc.Fill fill, int index)
            implements PrintCommand {

        /**
         * Rejects missing components and an invalid fill offset.
         *
         * @throws NullPointerException if a reference component is {@code null}
         * @throws IllegalArgumentException if {@code index} is negative or beyond the part count
         */
        @SuppressWarnings("RequireJavadocComplete")
        public FillCommand {
            Objects.requireNonNull(indentation, "indentation");
            Objects.requireNonNull(mode, "mode");
            Objects.requireNonNull(fill, "fill");
            if (index < 0 || index > fill.parts().size()) {
                throw new IllegalArgumentException("fill index must be in [0, " + fill.parts().size() + "]: " + index);
            }
        }
    }

    /**
     * Emits an annotation exit after its document contents have completed.
     *
     * @param annotation the exact annotation instance passed to the enter event
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record ExitCommand(@NotNull Object annotation) implements PrintCommand {

        /**
         * Rejects a missing annotation.
         *
         * @throws NullPointerException if {@code annotation} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ExitCommand {
            Objects.requireNonNull(annotation, "annotation");
        }
    }
}
