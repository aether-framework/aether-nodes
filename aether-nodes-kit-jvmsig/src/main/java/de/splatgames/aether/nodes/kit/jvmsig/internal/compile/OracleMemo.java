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

package de.splatgames.aether.nodes.kit.jvmsig.internal.compile;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.kit.jvmsig.internal.JavaLangTable;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassInfo;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassOracle;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Memoizes class-oracle answers for one compile call and validates the oracle SPI contract.
 *
 * <p>The hash map is used only for key lookup and never iterated into observable output. User-oracle exceptions
 * propagate unchanged.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class OracleMemo {

    /**
     * Per-call deterministic class metadata source.
     */
    @NotNull
    private final ClassOracle oracle;

    /**
     * Whether table-first java.lang lookup is enabled.
     */
    private final boolean javaLangTable;

    /**
     * Cancellation token checked around user oracle callbacks.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Answers keyed by exact requested internal name.
     */
    @NotNull
    private final Map<String, ClassInfo> answers = new HashMap<>();

    /**
     * Creates an empty memo without cooperative cancellation.
     *
     * @param oracle class metadata source
     * @param javaLangTable whether built-in java.lang metadata is enabled
     * @throws NullPointerException if {@code oracle} is {@code null}
     */
    public OracleMemo(@NotNull final ClassOracle oracle, final boolean javaLangTable) {
        this(oracle, javaLangTable, Cancellation.NONE);
    }

    /**
     * Creates an empty per-call memo that checks cancellation around oracle callbacks.
     *
     * @param oracle class metadata source
     * @param javaLangTable whether built-in java.lang metadata is enabled
     * @param cancellation cancellation token
     * @throws NullPointerException if {@code oracle} or {@code cancellation} is {@code null}
     */
    public OracleMemo(@NotNull final ClassOracle oracle,
            final boolean javaLangTable,
            @NotNull final Cancellation cancellation) {
        this.oracle = Objects.requireNonNull(oracle, "oracle");
        this.javaLangTable = javaLangTable;
        this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
    }

    /**
     * Returns one validated answer, invoking the oracle at most once for the name in this memo.
     *
     * @param internalName exact slash-separated internal name
     * @return the non-null same-name answer
     * @throws NullPointerException if {@code internalName} is {@code null}
     * @throws IllegalStateException if the oracle answer is {@code null} or names another class
     * @throws RuntimeException if the user oracle fails
     */
    @NotNull
    public ClassInfo lookup(@NotNull final String internalName) {
        final String checked = Objects.requireNonNull(internalName, "internalName");
        final ClassInfo existing = this.answers.get(checked);
        if (existing != null) {
            return existing;
        }
        this.cancellation.checkCancelled();
        final ClassInfo answer = this.oracle.lookup(checked);
        this.cancellation.checkCancelled();
        if (answer == null) {
            throw new IllegalStateException("class oracle returned null for " + checked);
        }
        if (!checked.equals(answer.internalName())) {
            throw new IllegalStateException("class oracle returned " + answer.internalName()
                    + " for requested name " + checked);
        }
        this.answers.put(checked, answer);
        return answer;
    }

    /**
     * Declares authoritative per-call metadata for a class being compiled.
     *
     * <p>The declaration replaces any earlier answer for the same internal name. Later lookups return it without
     * calling the configured oracle.
     *
     * @param info present metadata to memoize
     * @throws NullPointerException if {@code info} is {@code null}
     */
    public void declare(@NotNull final ClassInfo info) {
        final ClassInfo checked = Objects.requireNonNull(info, "info");
        this.answers.put(checked.internalName(), checked);
    }

    /**
     * Looks up one simple java.lang name in the built-in table when enabled.
     *
     * @param simpleName exact simple name
     * @return present metadata, or {@code null} when disabled or absent
     * @throws NullPointerException if {@code simpleName} is {@code null}
     */
    @Nullable
    public ClassInfo javaLang(@NotNull final String simpleName) {
        Objects.requireNonNull(simpleName, "simpleName");
        return this.javaLangTable ? JavaLangTable.find(simpleName) : null;
    }
}
