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

package de.splatgames.aether.nodes.format;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Identifies a {@link Doc.Group} for a related {@link Doc.IfBreak} by object identity.
 *
 * <p>A debug name appears in diagnostics and bounded string representations but does not define identity. Two ids with
 * equal names remain different ids. Instances are immutable and thread-safe.
 *
 * <h2>Example</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=trailingComma :
 * final GroupId arrayGroup = GroupId.create("array");
 * final Doc array = Docs.group(arrayGroup,
 *         Docs.text("["),
 *         Docs.indent(
 *                 Docs.softLine(),
 *                 Docs.join(Docs.concat(Docs.text(","), Docs.line()),
 *                         List.of(Docs.text("one"), Docs.text("two"), Docs.text("three"))),
 *                 Docs.ifBreak(Docs.text(","), Docs.empty(), arrayGroup)),
 *         Docs.softLine(),
 *         Docs.text("]"));
 * return DocPrinter.create(PrintOptions.defaults().withLineWidth(10)).print(array);
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Docs#ifBreak(Doc, Doc, GroupId)
 */
public final class GroupId {

    /**
     * Human-readable name used only for inspection.
     */
    @NotNull
    private final String debugName;

    /**
     * Creates an identity with an already validated name.
     *
     * @param debugName the human-readable name, possibly empty
     */
    private GroupId(@NotNull final String debugName) {
        this.debugName = debugName;
    }

    /**
     * Creates a fresh group identity.
     *
     * <p>Every invocation returns a distinct identity, including invocations with equal names.
     *
     * @param debugName the human-readable name, possibly empty
     * @return a fresh identity
     * @throws NullPointerException if {@code debugName} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static GroupId create(@NotNull final String debugName) {
        return new GroupId(Objects.requireNonNull(debugName, "debugName"));
    }

    /**
     * Returns the human-readable name used for inspection.
     *
     * @return the name supplied at creation, possibly empty
     */
    @NotNull
    @Contract(pure = true)
    public String debugName() {
        return this.debugName;
    }

    /**
     * Returns the debug name without exposing an identity-dependent value.
     *
     * @return a bounded identity description
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "GroupId[" + this.debugName + "]";
    }
}
