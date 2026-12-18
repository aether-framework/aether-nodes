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

import de.splatgames.aether.nodes.process.toolchain.diagnostic.GeneratedSourceMap;
import de.splatgames.aether.nodes.process.toolchain.diagnostic.PresumedNames;
import de.splatgames.aether.nodes.source.SourceMap;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Objects;

/**
 * Describes one generated or hand-written C translation unit and its guest-source attribution.
 *
 * <p>{@link #fileName()} is the safe relative name used inside a private build directory. The extension is
 * unrestricted; {@link CBuild} always passes {@code -x c}. The text is written with UTF-8 replacement semantics, so an
 * unpaired UTF-16 surrogate becomes {@code ?} rather than aborting a build. Empty text is valid.
 *
 * <h2>Source attribution</h2>
 * {@link #names()} associates opaque presumed {@code #line} names with units in {@link #sources()}. The optional
 * {@link #sourceMap()} can refine physical generated-file positions to guest spans. The generated file name must not be
 * one of the presumed names because the same tool position would otherwise have two meanings:
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=buildMappedUnit :
 * final PresumedNames.Builder names = PresumedNames.builder();
 * final String key = names.register(guest);
 * final String text = "#line 1 \"" + key + "\"\nint main(void) { return missing; }\n";
 * final CUnit unit = new CUnit("program.c", text, names.build(), sources, null);
 * return CBuild.detect().object(unit, output).diagnostics();
 * }
 * <!-- @formatter:on -->
 *
 * <p>{@link #of(String, String)} creates an unmapped unit for hand-written C or generated boilerplate. Tool positions
 * for such a unit remain notes naming generated code rather than source labels.
 *
 * <h2>Value and thread safety</h2>
 * The record is immutable and thread-safe when its optional generated source map is thread-safe. Equality retains the
 * identity semantics of the source-map and presumed-name components; a unit is not intended as a map key. The text is
 * never included in {@link #toString()}.
 *
 * @param fileName safe relative generated file name
 * @param text complete C translation-unit text
 * @param names presumed-name associations used by {@code #line}
 * @param sources source-map lineage containing associated source units
 * @param sourceMap generated-position mapper, or {@code null} when positions cannot be refined
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CBuild
 */
public record CUnit(@NotNull String fileName,
        @NotNull String text,
        @NotNull PresumedNames names,
        @NotNull SourceMap sources,
        @Nullable GeneratedSourceMap sourceMap) {

    /**
     * Maximum generated file-name length in UTF-16 units.
     */
    public static final int MAX_FILE_NAME_LENGTH = 128;

    /**
     * Validates the safe, unambiguous build-directory file name and required mapping components.
     *
     * @throws NullPointerException if {@code fileName}, {@code text}, {@code names}, or {@code sources} is {@code null}
     * @throws IllegalArgumentException if {@code fileName} is empty, over 128 UTF-16 units, outside the safe ASCII
     *         alphabet, begins with dot or hyphen, has a Windows device basename, or equals a presumed name
     */
    @SuppressWarnings("RequireJavadocComplete")
    public CUnit {
        Objects.requireNonNull(fileName, "fileName");
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(names, "names");
        Objects.requireNonNull(sources, "sources");
        requireFileName(fileName);
        if (names.unitOf(fileName) != null) {
            throw new IllegalArgumentException("fileName is also a registered presumed name: " + fileName);
        }
    }

    /**
     * Creates an unmapped C unit for hand-written source or boilerplate.
     *
     * @param fileName safe relative generated file name
     * @param text complete C translation-unit text
     * @return a new unit with empty presumed names, a fresh source map and no generated source map
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code fileName} violates the record contract
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static CUnit of(@NotNull final String fileName, @NotNull final String text) {
        return new CUnit(fileName, text, PresumedNames.builder().build(), SourceMap.create(), null);
    }

    /**
     * Returns a bounded summary without retaining or printing source contents.
     *
     * @return file name and UTF-16 text length
     */
    @NotNull
    @Override
    public String toString() {
        return "CUnit[" + this.fileName + ", " + this.text.length() + " chars]";
    }

    /**
     * Enforces a portable single-segment ASCII generated file name.
     *
     * @param fileName candidate file name
     * @throws IllegalArgumentException if the name violates a file-name rule
     */
    private static void requireFileName(@NotNull final String fileName) {
        if (fileName.isEmpty() || fileName.length() > MAX_FILE_NAME_LENGTH) {
            throw new IllegalArgumentException(
                    "fileName must contain 1 to " + MAX_FILE_NAME_LENGTH + " UTF-16 units");
        }
        if (fileName.charAt(0) == '.' || fileName.charAt(0) == '-') {
            throw new IllegalArgumentException("fileName must not begin with dot or hyphen: " + fileName);
        }
        for (int index = 0; index < fileName.length(); index++) {
            final char character = fileName.charAt(index);
            if (!(character >= 'A' && character <= 'Z'
                    || character >= 'a' && character <= 'z'
                    || character >= '0' && character <= '9'
                    || character == '.' || character == '_' || character == '-')) {
                throw new IllegalArgumentException("fileName contains an unsafe character: " + fileName);
            }
        }
        final int dot = fileName.indexOf('.');
        final String base = (dot < 0 ? fileName : fileName.substring(0, dot)).toUpperCase(Locale.ROOT);
        if (isDeviceName(base)) {
            throw new IllegalArgumentException("fileName uses a Windows device name: " + fileName);
        }
    }

    /**
     * Reports whether a case-normalized basename is reserved as a Windows device.
     *
     * @param base upper-case basename before the first dot
     * @return {@code true} for CON, PRN, AUX, NUL, COM1-COM9 or LPT1-LPT9
     */
    private static boolean isDeviceName(@NotNull final String base) {
        if (base.equals("CON") || base.equals("PRN") || base.equals("AUX") || base.equals("NUL")) {
            return true;
        }
        return base.length() == 4
                && (base.startsWith("COM") || base.startsWith("LPT"))
                && base.charAt(3) >= '1' && base.charAt(3) <= '9';
    }
}
