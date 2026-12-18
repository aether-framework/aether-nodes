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

package de.splatgames.aether.nodes.kit.jvmsig.print;

import de.splatgames.aether.nodes.kit.jvmsig.Imports;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Configures Java-like rendering of JVM signature types and declarations.
 *
 * <p>{@link #shortenJavaLang()} removes the package only when it is exactly {@code java.lang}; subpackages are never
 * shortened. This setting alone controls java.lang shortening and does not consult {@link Imports#implicitJavaLang()}.
 * Other import components select safe shorter names in their declaration order.
 *
 * <p>{@link #nestedSeparator()} chooses between canonical-looking dots and lossless binary-name dollar signs. Dot mode
 * retains dollar signs at an edge, beside another dollar sign, and before an ASCII digit, so names such as
 * {@code Outer$1Local} and {@code A$$B} remain intact. Dot mode is lossy for top-level names containing a separable
 * dollar sign; use {@link NestedSeparator#DOLLAR} when exact binary-name round trips matter.
 *
 * <p>{@link #varargs()} supplies variable-arity information only for descriptors and raw JVM method signatures, which
 * do not carry such a flag. A resolved method model always prints {@code ...} exactly when its model is variable arity.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=signaturePrintOptionsNested :
 * final SignaturePrintOptions binary = SignaturePrintOptions.defaults()
 *         .withNestedSeparator(SignaturePrintOptions.NestedSeparator.DOLLAR);
 * final String text = SignaturePrinter.type(ClassDesc.of("java.util.Map$Entry"), binary);
 * // text -> java.util.Map$Entry
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * <p>Instances are immutable and thread-safe. The default value is shared.
 *
 * @param shortenJavaLang whether classes directly in {@code java.lang} omit that package
 * @param imports imports used to select shorter unambiguous spellings
 * @param nestedSeparator spelling used for separable dollar signs in flat binary names
 * @param varargs whether an array final parameter without model metadata prints as variable arity
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SignaturePrinter
 */
public record SignaturePrintOptions(boolean shortenJavaLang,
        @NotNull Imports imports,
        @NotNull NestedSeparator nestedSeparator,
        boolean varargs) {

    /**
     * Shared documented default.
     */
    @NotNull
    private static final SignaturePrintOptions DEFAULTS =
            new SignaturePrintOptions(true, Imports.none(), NestedSeparator.DOT, false);

    /**
     * Rejects missing import and separator values.
     *
     * @throws NullPointerException if {@code imports} or {@code nestedSeparator} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SignaturePrintOptions {
        Objects.requireNonNull(imports, "imports");
        Objects.requireNonNull(nestedSeparator, "nestedSeparator");
    }

    /**
     * Returns the shared options value that shortens java.lang, uses no imports, prints nested dots, and keeps arrays.
     *
     * @return the shared {@code (true, Imports.none(), DOT, false)} value
     */
    @Contract(pure = true)
    @NotNull
    public static SignaturePrintOptions defaults() {
        return DEFAULTS;
    }

    /**
     * Copies the options with a new java.lang-shortening setting.
     *
     * @param shorten whether classes directly in java.lang omit the package
     * @return a new options value
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    public SignaturePrintOptions withShortenJavaLang(final boolean shorten) {
        return new SignaturePrintOptions(shorten, this.imports, this.nestedSeparator, this.varargs);
    }

    /**
     * Copies the options with imports used for name shortening.
     *
     * @param imports new immutable import configuration
     * @return a new options value
     * @throws NullPointerException if {@code imports} is {@code null}
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    public SignaturePrintOptions withImports(@NotNull final Imports imports) {
        return new SignaturePrintOptions(this.shortenJavaLang, Objects.requireNonNull(imports, "imports"),
                this.nestedSeparator, this.varargs);
    }

    /**
     * Copies the options with a new flat binary-name separator policy.
     *
     * @param separator dot or dollar rendering
     * @return a new options value
     * @throws NullPointerException if {@code separator} is {@code null}
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    public SignaturePrintOptions withNestedSeparator(@NotNull final NestedSeparator separator) {
        return new SignaturePrintOptions(this.shortenJavaLang, this.imports,
                Objects.requireNonNull(separator, "separator"), this.varargs);
    }

    /**
     * Copies the options with a new descriptor and raw-signature variable-arity setting.
     *
     * @param varargs whether an array final parameter prints with {@code ...}
     * @return a new options value
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    public SignaturePrintOptions withVarargs(final boolean varargs) {
        return new SignaturePrintOptions(this.shortenJavaLang, this.imports, this.nestedSeparator, varargs);
    }

    /**
     * Selects source-like or binary spelling of nested separators.
     *
     * <p>The constant set is closed forever; exhaustive switches are supported. The enum is immutable and thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum NestedSeparator {

        /**
         * Replaces separable binary-name dollar signs with dots.
         */
        DOT,

        /**
         * Preserves every binary-name dollar sign.
         */
        DOLLAR
    }
}
