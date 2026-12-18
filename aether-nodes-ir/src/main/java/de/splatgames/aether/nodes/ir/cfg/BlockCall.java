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

package de.splatgames.aether.nodes.ir.cfg;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Names a branch target and the values passed to its ordered block parameters.
 *
 * <p>The argument list is copied defensively and is immutable. Its size need not match the target's current parameter
 * count because CFG construction may install a terminator before adding all arguments. {@link CfgVerifier} reports a
 * mismatch as a structural problem.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=blockCall :
 * final BlockCall call = new BlockCall(
 *         new BlockId(3),
 *         List.of(new ValueId(4), new ValueId(5)));
 * return call.target() + ":" + call.arguments().size();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Performance</h2>
 * Equality and hashing are linear in the argument count. A block call is intended as a value passed between CFG APIs,
 * not as a key for hot map lookups.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and safe to share between threads.
 *
 * @param target the block entered by the branch
 * @param arguments the values passed in target-parameter order
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Edge
 * @see Cfg#successors(BlockId)
 */
public record BlockCall(@NotNull BlockId target,
        @NotNull @Unmodifiable List<ValueId> arguments) {

    /**
     * Checks the target and copies the argument list.
     *
     * @throws NullPointerException if {@code target}, {@code arguments} or an argument is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public BlockCall {
        Objects.requireNonNull(target, "target");
        arguments = List.copyOf(Objects.requireNonNull(arguments, "arguments"));
    }
}
