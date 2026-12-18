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

package de.splatgames.aether.nodes.diagnostic.code;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import java.util.Objects;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Supplies a diagnostic code enum's common metadata from one immutable {@link CodeSpec} per constant.
 *
 * <p>An implementation stores its specification in the enum constructor and returns it from {@link #spec()}.
 * {@link #space()} returns an enum-static space field declared after the constants. The constructor must not read that
 * field because enum constants initialize first. Implementations must override {@link Object#toString()} to return
 * {@code spec().id()}: an interface cannot provide that override, and {@link Enum#toString()} otherwise returns the
 * constant name while the {@link DiagnosticCode} contract requires the wire id. Codes needing lint or retirement
 * metadata override the inherited defaults.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=codeDeclaration :
 * @SuppressWarnings("ImmutableEnumChecker")
 * enum DeclaredCodes implements CodeDeclaration {
 *
 *     MISSING(CodeSpec.of("DC0001", Severity.ERROR, "missing value")),
 *
 *     INVALID(CodeSpec.of("DC0002", Severity.ERROR, "invalid value", "value {value} is invalid"));
 *
 *     @NotNull
 *     static final CodeSpace SPACE = CodeSpace.numeric("DC").build();
 *
 *     @NotNull
 *     private final CodeSpec spec;
 *
 *     DeclaredCodes(@NotNull final CodeSpec spec) {
 *         this.spec = spec;
 *     }
 *
 *     @NotNull
 *     @Override
 *     public CodeSpec spec() {
 *         return this.spec;
 *     }
 *
 *     @NotNull
 *     @Override
 *     public CodeSpace space() {
 *         return SPACE;
 *     }
 *
 *     @NotNull
 *     @Override
 *     public String toString() {
 *         return this.spec.id();
 *     }
 * }
 *
 * final Message message = DeclaredCodes.INVALID.message(Arg.code("value", "?"));
 * return DeclaredCodes.INVALID + ": " + message.toPlainString();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Implementations are immutable and thread-safe. Specifications and parsed templates may be shared across diagnostic
 * emissions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CodeSpec
 * @see DiagnosticCode
 */
public interface CodeDeclaration extends DiagnosticCode {

    /**
     * Returns the immutable metadata stored by the declaration constant.
     *
     * @return the non-null specification for this code
     */
    @NotNull
    @ApiStatus.OverrideOnly
    @Contract(pure = true)
    CodeSpec spec();

    /**
     * Returns the specification's stable wire id.
     *
     * @return the id from {@link #spec()}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    default String id() {
        return this.spec().id();
    }

    /**
     * Returns the specification's default severity.
     *
     * @return the severity from {@link #spec()}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    default Severity defaultSeverity() {
        return this.spec().defaultSeverity();
    }

    /**
     * Returns the specification's stable English summary.
     *
     * @return the summary from {@link #spec()}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    default String summary() {
        return this.spec().summary();
    }

    /**
     * Returns the specification's reusable message template when declared.
     *
     * @return the template from {@link #spec()}, or {@code null}
     */
    @Nullable
    @Override
    @Contract(pure = true)
    default MessageTemplate template() {
        return this.spec().template();
    }

    /**
     * Binds named message arguments through the declared template.
     *
     * <p>Arguments must satisfy {@link MessageTemplate#bind(Arg...)}: every placeholder appears exactly once, with no
     * duplicate, missing, unused or null argument. Each successful call returns a new immutable message.
     *
     * @param args the named typed arguments required by the template
     * @return a new completely bound message
     * @throws NullPointerException if {@code args} or an element is {@code null}
     * @throws IllegalArgumentException if arguments are missing, duplicated or unused
     * @throws IllegalStateException if the specification declares no message template
     */
    @NotNull
    @Contract(pure = true)
    default Message message(@NotNull final Arg... args) {
        Objects.requireNonNull(args, "args");
        final MessageTemplate declared = this.template();
        if (declared == null) {
            throw new IllegalStateException(this.id() + " declares no message template");
        }
        return declared.bind(args);
    }
}
