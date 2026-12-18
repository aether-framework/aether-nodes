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

package de.splatgames.aether.nodes.examples.snippets.driver;

import de.splatgames.aether.nodes.driver.output.CleanupReport;
import de.splatgames.aether.nodes.driver.output.CommitReport;
import de.splatgames.aether.nodes.driver.output.JarOptions;
import de.splatgames.aether.nodes.driver.output.OutputKind;
import de.splatgames.aether.nodes.driver.output.OutputPath;
import de.splatgames.aether.nodes.driver.output.OutputTarget;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Supplies complete transactional-directory and reproducible-jar examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class OutputSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private OutputSnippets() {
    }

    /**
     * Commits one generated text file and finishes stale-output cleanup.
     *
     * @param out directory output root
     * @return written portable paths, or the first commit problem
     */
    @NotNull
    public static List<String> commitOutputs(@NotNull final Path out) {
        // @formatter:off
        // @start region="commitOutputs"
        try (OutputTarget target = OutputTarget.directory(out);
                OutputTarget.Transaction transaction = target.begin("src:main.calc")) {
            final OutputPath path = OutputPath.of("main.txt");
            transaction.writeString(path, "compiled\n");
            transaction.kind(path, OutputKind.OTHER);
            final CommitReport report = transaction.commit();
            if (!report.isSuccess()) {
                return List.of(report.problems().all().getFirst().message().toPlainString());
            }
            target.finish();
            return report.written().stream().map(OutputPath::value).toList();
        }
        // @end
        // @formatter:on
    }

    /**
     * Publishes a reproducible jar with one class-like entry.
     *
     * @param jar archive path
     * @param environment environment snapshot containing an optional {@code SOURCE_DATE_EPOCH}
     * @return archive byte count, or the first publication problem
     * @throws IOException if the completed archive cannot be measured
     */
    @NotNull
    public static String reproducibleJar(@NotNull final Path jar,
            @NotNull final Map<String, String> environment) throws IOException {
        // @formatter:off
        // @start region="reproducibleJar"
        final JarOptions options = JarOptions.reproducible(environment)
                .withManifestAttribute("Main-Class", "demo.Main");
        try (OutputTarget target = OutputTarget.jar(jar, options);
                OutputTarget.Transaction transaction = target.begin("src:main.calc")) {
            transaction.write(OutputPath.of("demo/Main.class"), new byte[]{0, 1, 2, 3});
            transaction.kind(OutputPath.of("demo/Main.class"), OutputKind.CLASS);
            final CommitReport commit = transaction.commit();
            if (!commit.isSuccess()) {
                return commit.problems().all().getFirst().message().toPlainString();
            }
            final CleanupReport cleanup = target.finish();
            if (!cleanup.problems().isEmpty()) {
                return cleanup.problems().all().getFirst().message().toPlainString();
            }
        }
        return Long.toString(Files.size(jar));
        // @end
        // @formatter:on
    }
}
