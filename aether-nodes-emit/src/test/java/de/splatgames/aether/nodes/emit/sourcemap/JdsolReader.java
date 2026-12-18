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

package de.splatgames.aether.nodes.emit.sourcemap;

import org.jetbrains.annotations.NotNull;

import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;

/**
 * Reads the JSR-45 line arithmetic used by JDI for test round trips.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class JdsolReader {

    /**
     * Prevents construction of the test parser.
     */
    private JdsolReader() {
        throw new AssertionError("no instances");
    }

    /**
     * Parses one SMAP and expands line records to individual output lines.
     *
     * @param smap complete LF-terminated SMAP text
     * @return immutable output-line origins in ascending order
     * @throws AssertionError if the expected SMAP structure or line grammar is malformed
     */
    @NotNull
    static Map<Integer, Origin> read(@NotNull final String smap) {
        final String[] lines = smap.split("\n", -1);
        if (lines.length < 8 || !lines[0].equals("SMAP") || !lines[3].startsWith("*S ")
                || !lines[4].equals("*F")) {
            throw new AssertionError("invalid SMAP header");
        }
        int index = 5;
        while (index < lines.length && !lines[index].equals("*L")) {
            if (lines[index].startsWith("+ ")) {
                index += 2;
            } else {
                index++;
            }
        }
        if (index == lines.length) {
            throw new AssertionError("missing line section");
        }
        index++;
        int currentFile = 0;
        final TreeMap<Integer, Origin> result = new TreeMap<>();
        while (index < lines.length && !lines[index].equals("*E")) {
            final String line = lines[index++];
            final int colon = line.indexOf(':');
            if (colon < 1) {
                throw new AssertionError("invalid line entry: " + line);
            }
            final String inputPart = line.substring(0, colon);
            final String outputPart = line.substring(colon + 1);
            final int hash = inputPart.indexOf('#');
            final int inputComma = inputPart.indexOf(',');
            final int inputEnd = hash >= 0 ? hash : inputComma >= 0 ? inputComma : inputPart.length();
            final int inputStart = integer(inputPart.substring(0, inputEnd));
            int repeat = 1;
            if (hash >= 0) {
                final int fileEnd = inputComma >= 0 ? inputComma : inputPart.length();
                currentFile = integer(inputPart.substring(hash + 1, fileEnd));
            }
            if (inputComma >= 0) {
                repeat = integer(inputPart.substring(inputComma + 1));
            }
            final int outputComma = outputPart.indexOf(',');
            final int outputStart = integer(outputPart.substring(0, outputComma >= 0
                    ? outputComma
                    : outputPart.length()));
            final int increment = outputComma >= 0 ? integer(outputPart.substring(outputComma + 1)) : 1;
            final long outputEnd = (long) outputStart + (long) repeat * increment - 1L;
            if (currentFile < 1 || inputStart < 1 || outputStart < 1 || repeat < 1 || increment < 1
                    || outputEnd > Integer.MAX_VALUE) {
                throw new AssertionError("line entry is outside JSR-45 bounds: " + line);
            }
            for (int output = outputStart; output <= (int) outputEnd; output++) {
                final int input = inputStart + (output - outputStart) / increment;
                result.putIfAbsent(output, new Origin(currentFile, input));
            }
        }
        if (index == lines.length || !lines[index].equals("*E")) {
            throw new AssertionError("missing SMAP end marker");
        }
        return Collections.unmodifiableSortedMap(result);
    }

    /**
     * Parses one positive decimal field.
     *
     * @param text decimal field
     * @return parsed integer
     * @throws AssertionError if parsing fails
     */
    private static int integer(@NotNull final String text) {
        try {
            return Integer.parseInt(text);
        } catch (final NumberFormatException exception) {
            throw new AssertionError("invalid decimal field: " + text, exception);
        }
    }

    /**
     * Holds one one-based SMAP source location.
     *
     * @param fileId one-based file id
     * @param inputLine one-based source line
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Origin(int fileId, int inputLine) {
    }
}
