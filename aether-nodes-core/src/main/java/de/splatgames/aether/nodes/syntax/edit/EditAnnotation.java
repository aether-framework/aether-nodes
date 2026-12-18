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

package de.splatgames.aether.nodes.syntax.edit;

import de.splatgames.aether.nodes.syntax.edit.internal.EditPlan;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Identifies the new-tree elements produced by one replacement or insertion.
 *
 * <p>Annotations use identity equality and are meaningful only for the {@link SyntaxEdit} produced by the same
 * editor. The inherited identity hash must not be used to determine an output or iteration order. The bounded string
 * form is deterministic and contains no identity hash.
 *
 * <h2>Thread safety</h2>
 * An annotation is immutable and thread-safe. Its description is captured when the operation is recorded.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SyntaxEdit#elements(EditAnnotation)
 */
public final class EditAnnotation {

    /**
     * Plan whose operation table gives the annotation meaning.
     */
    @NotNull
    private final EditPlan plan;

    /**
     * Call-order position of the addressed operation.
     */
    private final int operationIndex;

    /**
     * Immutable operation description captured before later editor mutations.
     */
    @NotNull
    private final String description;

    /**
     * Creates a handle owned by one plan.
     *
     * @param plan the owning plan
     * @param operationIndex the non-negative operation index
     * @throws NullPointerException if {@code plan} is {@code null}
     */
    EditAnnotation(@NotNull final EditPlan plan, final int operationIndex) {
        this.plan = Objects.requireNonNull(plan, "plan");
        this.operationIndex = operationIndex;
        this.description = this.plan.describeOperation(this.operationIndex);
    }

    /**
     * Returns the owning plan for package-local ownership checks.
     *
     * @return the owning plan identity
     */
    @NotNull
    @Contract(pure = true)
    EditPlan plan() {
        return this.plan;
    }

    /**
     * Returns the call-order operation index.
     *
     * @return the addressed operation index
     */
    @Contract(pure = true)
    int operationIndex() {
        return this.operationIndex;
    }

    /**
     * Returns a deterministic operation description without an identity hash.
     *
     * @return a bounded one-line description
     */
    @NotNull
    @Override
    public String toString() {
        return "EditAnnotation[" + this.description + "]";
    }
}
