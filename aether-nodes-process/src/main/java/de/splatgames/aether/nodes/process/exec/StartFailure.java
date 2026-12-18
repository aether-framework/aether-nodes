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

package de.splatgames.aether.nodes.process.exec;

/**
 * Classifies why an external program did not start.
 *
 * <p>The enum is open to additional launch policies in later releases. Source-compatible switches therefore require a
 * {@code default} branch. Values are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExecOutcome.FailedToStart
 */
public enum StartFailure {

    /**
     * No regular executable candidate was found in the resolved search locations.
     */
    PROGRAM_NOT_FOUND,

    /**
     * A regular candidate existed but was not executable or the operating system rejected its format or permissions.
     */
    NOT_EXECUTABLE,

    /**
     * The explicitly selected working directory did not exist as a directory.
     */
    DIRECTORY_NOT_FOUND,

    /**
     * The resolved program is a Windows batch script ({@code .bat} or {@code .cmd}), which Windows runs through
     * {@code cmd.exe}, and the command did not opt in with {@link Command#allowWindowsShellScript()}.
     */
    SHELL_SCRIPT_REFUSED,

    /**
     * Program, argument, or environment text could not be accepted without corruption.
     */
    ARGUMENT_REJECTED,

    /**
     * One argument or the complete command exceeded an operating-system launch limit.
     */
    COMMAND_TOO_LONG,

    /**
     * Another file-system or operating-system input/output failure prevented launch.
     */
    IO_ERROR
}
