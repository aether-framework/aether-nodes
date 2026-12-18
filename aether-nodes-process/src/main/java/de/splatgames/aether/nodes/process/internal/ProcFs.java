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

package de.splatgames.aether.nodes.process.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Reads bounded Linux procfs metadata needed for precise process cleanup.
 *
 * <p>Every operation returns an empty value on non-Linux systems, absent procfs entries, permission failure, or I/O
 * failure. The holder scan examines at most 65,536 numeric process directories and 4,096 descriptors per process. The
 * methods are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ProcFs {

    /**
     * Root of Linux process metadata.
     */
    @NotNull
    private static final Path PROC = Path.of("/proc");

    /**
     * Maximum numeric process directories scanned in one holder lookup.
     */
    private static final int MAX_PROCESSES = 65_536;

    /**
     * Consecutive stable leader scans required before reporting a zombie process.
     */
    private static final int ZOMBIE_CONFIRMATION_PASSES = 3;

    /**
     * Maximum descriptors scanned for one process.
     */
    private static final int MAX_DESCRIPTORS = 4_096;

    /**
     * Prevents construction of the static utility.
     */
    private ProcFs() {
    }

    /**
     * Reads the identity of one process pipe descriptor.
     *
     * @param pid the process id
     * @param fd the descriptor number
     * @return a value such as {@code pipe:[1234]}, or {@code null} when unavailable or not a pipe
     */
    @Nullable
    public static String pipeId(final long pid, final int fd) {
        if (OsFamily.current() != OsFamily.LINUX || pid < 0 || fd < 0) {
            return null;
        }
        try {
            final String target = Files.readSymbolicLink(PROC.resolve(Long.toString(pid)).resolve("fd")
                    .resolve(Integer.toString(fd))).toString();
            return target.startsWith("pipe:") ? target : null;
        } catch (final IOException | SecurityException exception) {
            return null;
        }
    }

    /**
     * Reports whether Linux procfs identifies a process as a stable zombie leader.
     *
     * <p>Linux records state per task. A thread-group leader can become a zombie while workers remain runnable, and a
     * task-directory listing can race worker retirement and replacement. Exit is therefore reported only when repeated
     * scans find exactly the zombie leader; a disappearing task, a worker, or unavailable metadata reports
     * {@code false} conservatively.
     *
     * @param pid the process id
     * @return {@code true} only after consecutive procfs scans expose exactly the zombie leader
     */
    public static boolean isZombie(final long pid) {
        if (OsFamily.current() != OsFamily.LINUX || pid < 0) {
            return false;
        }
        final Path tasks = PROC.resolve(Long.toString(pid)).resolve("task");
        for (int confirmation = 0; confirmation < ZOMBIE_CONFIRMATION_PASSES; confirmation++) {
            if (!hasOnlyZombieLeader(tasks, pid)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Checks one task-directory snapshot for exactly the zombie group leader.
     *
     * @param tasks task directory inside procfs
     * @param pid expected group-leader process id
     * @return {@code true} only when the snapshot contains the zombie leader and no other task
     */
    private static boolean hasOnlyZombieLeader(@NotNull final Path tasks, final long pid) {
        final String leader = Long.toString(pid);
        boolean foundLeader = false;
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(tasks)) {
            for (final Path task : entries) {
                if (!task.getFileName().toString().equals(leader) || !isZombieTask(task)) {
                    return false;
                }
                foundLeader = true;
            }
            return foundLeader;
        } catch (final IOException | SecurityException exception) {
            return false;
        }
    }

    /**
     * Reports whether one visible task is a zombie.
     *
     * @param task task directory inside procfs
     * @return {@code true} when the task state is conclusively zombie
     */
    private static boolean isZombieTask(@NotNull final Path task) {
        try {
            final String stat = Files.readString(task.resolve("stat"), StandardCharsets.US_ASCII);
            final int close = stat.lastIndexOf(')');
            return close >= 0 && close + 2 < stat.length() && stat.charAt(close + 1) == ' '
                    && stat.charAt(close + 2) == 'Z';
        } catch (final IOException | SecurityException exception) {
            return false;
        }
    }

    /**
     * Finds processes holding a read or write end of any requested pipe.
     *
     * @param pipeIds exact procfs link values to match
     * @param excludePid the process id omitted from results, normally the current JVM
     * @return matching handles sorted by ascending pid
     * @throws NullPointerException if {@code pipeIds} or an element is {@code null}
     */
    @NotNull
    public static List<ProcessHandle> pipeHolders(@NotNull final Set<String> pipeIds, final long excludePid) {
        Objects.requireNonNull(pipeIds, "pipeIds");
        final Set<String> wanted = new HashSet<>();
        for (final String pipeId : pipeIds) {
            wanted.add(Objects.requireNonNull(pipeId, "pipeIds contains null"));
        }
        if (OsFamily.current() != OsFamily.LINUX || wanted.isEmpty()) {
            return List.of();
        }
        final List<ProcessHandle> result = new ArrayList<>();
        try (DirectoryStream<Path> processes = Files.newDirectoryStream(PROC)) {
            int inspected = 0;
            for (final Path entry : processes) {
                if (inspected >= MAX_PROCESSES) {
                    break;
                }
                final long pid = parsePid(entry.getFileName().toString());
                if (pid < 0) {
                    continue;
                }
                inspected++;
                if (pid == excludePid || !holdsPipe(entry.resolve("fd"), wanted)) {
                    continue;
                }
                final Optional<ProcessHandle> handle = ProcessHandle.of(pid);
                handle.ifPresent(result::add);
            }
        } catch (final IOException | SecurityException exception) {
            return List.of();
        }
        result.sort(Comparator.comparingLong(ProcessHandle::pid));
        return List.copyOf(result);
    }

    /**
     * Parses one numeric procfs directory name without accepting signs.
     *
     * @param name the directory file name
     * @return the non-negative pid, or {@code -1} for a non-numeric name
     */
    private static long parsePid(@NotNull final String name) {
        if (name.isEmpty()) {
            return -1L;
        }
        for (int index = 0; index < name.length(); index++) {
            final char character = name.charAt(index);
            if (character < '0' || character > '9') {
                return -1L;
            }
        }
        try {
            return Long.parseLong(name);
        } catch (final NumberFormatException exception) {
            return -1L;
        }
    }

    /**
     * Scans a process descriptor directory for one exact requested link target.
     *
     * @param descriptors the procfs descriptor directory
     * @param wanted exact link targets
     * @return {@code true} after the first match
     */
    private static boolean holdsPipe(@NotNull final Path descriptors, @NotNull final Set<String> wanted) {
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(descriptors)) {
            int inspected = 0;
            for (final Path descriptor : entries) {
                if (inspected >= MAX_DESCRIPTORS) {
                    break;
                }
                inspected++;
                try {
                    final String target = Files.readSymbolicLink(descriptor).toString();
                    if (wanted.contains(target)) {
                        return true;
                    }
                } catch (final IOException | SecurityException exception) {
                    // A process may close a descriptor while procfs is being scanned.
                }
            }
        } catch (final IOException | SecurityException exception) {
            return false;
        }
        return false;
    }
}
