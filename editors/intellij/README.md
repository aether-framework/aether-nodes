# IntelliJ LSP plugin template

This directory is a plugin template that connects a language server built with Aether Nodes to the LSP client provided
by IntelliJ-based IDEs. It is wired to the repository's configuration example and its `*.conf` files.

## Requirements

- IntelliJ IDEA 2026.2 or newer, build 262 or newer. The LSP API is available in IntelliJ IDEA and the other supported
  JetBrains IDEs, but not in Android Studio or IntelliJ IDEA open-source builds.
- JDK 25 to build the plugin.
- Network access for the first build. The wrapper downloads Gradle 9.8.0 (152 MB), the IntelliJ Platform Gradle Plugin
  2.19.0 and the IntelliJ IDEA 2026.2 distribution (1.6 GB) into the Gradle user home. The platform resolver also reads
  JetBrains product-release metadata to locate the fixed 2026.2 installer. After a successful first build has cached
  these artifacts and the JUnit 6.1.3 test dependencies, run later builds with `--offline`.

The wrapper pins the Gradle distribution checksum. Plugin, platform and test versions are exact. The build disables the
IntelliJ Platform Gradle Plugin update check (`selfUpdateCheck=false`) and source downloads (`downloadSources=false`),
and disables automatic Gradle toolchain downloads (`org.gradle.java.installations.auto-download=false`).
Gradle telemetry and build scans are not enabled; publication, signing and Marketplace integration are not configured.

## Build and install

Build the executable configuration server from the repository root:

```text
mvn -B -pl aether-nodes-examples -am package -DskipTests
```

Then build the plugin from this directory:

```text
./gradlew buildPlugin
```

The installable archive is
`build/distributions/aether-nodes-intellij-example-0.1.0.zip`. In an IDE, choose **Install Plugin from Disk** and select
that archive. After the first successful build, use `./gradlew --offline buildPlugin`. `./gradlew runIde` starts a
sandbox IDE, includes the bundled server jar, and requires a graphical display.

## Server process

The plugin starts the server as:

```text
<java> -jar <server-jar> --stdio
```

Java comes from the IDE runtime by default. Set `AETHER_NODES_CONF_JAVA_HOME` to a Java 25 home to override it. The jar
is bundled in the plugin under `server/`; set `AETHER_NODES_CONF_SERVER_JAR` to an absolute jar path to override it. A
configured but missing override is reported instead of falling back to the bundled value.

If Java or the jar cannot be found, the client appears as terminated in the Language Services widget and the IDE log
contains the actionable path error. The project must be trusted before the platform starts the server.

## Supported features

The IntelliJ 2026.2 client shows the configuration server's diagnostics, semantic highlighting, document structure and
breadcrumbs, folding, extend selection, links on `@include` targets, quick documentation, go to declaration for
`${NAME}`, whole-file or selection reformatting, completion, quick fixes, rename of macros, and inlay hints. The example
server does not provide find usages.

Semantic highlighting relies on the file retaining the plain-text or TextMate language. If another plugin owns the
`*.conf` association, the user chooses the file type; the server still recognizes the file by extension.

## Adapt the template

1. Change the plugin id, display name, file extension, server jar name and the two environment-variable names in
   `ExampleIdentity`.
2. Change the `<id>`, `<name>`, `<vendor>`, `<description>`, file-type name and extension in `plugin.xml`. Change the
   two implementation class names too if the package or class prefix changes.
3. Change `rootProject.name` in `settings.gradle.kts`; change `group`, `version` and the default `serverJar` path in
   `build.gradle.kts`. To raise the minimum IDE release, update `intellijIdea(...)` and `sinceBuild` together.
4. Rename the `de.splatgames.aether.nodes.intellij` package and the `Example*` classes.
5. For custom semantic token types, initialization options, feature switches or socket transport, override the relevant
   members described on `ExampleClientDescriptor`. Some customization signatures use the platform's bundled LSP4J
   types; a copied project may import them when its own dependency policy permits it.

The server jar is copied to `server/`, not `lib/`, because it runs as a separate process and must not enter the plugin
class path. Pass `-PserverJar=<path>` to a Gradle build to package a different jar without changing the default.

## Other IDEs

In an IntelliJ-based IDE without the platform LSP API, configure the LSP4IJ plugin with a user-defined server:

- command: `java -jar <jar> --stdio`
- file name pattern: `*.conf`
- language id: `conf`

The exact LSP4IJ settings path depends on the installed version.

## Troubleshooting

Enable the `#com.intellij.platform.lsp` log category under **Help | Diagnostic Tools | Debug Log Settings**. The log
shows process-start failures and server standard error; the Language Services widget shows the client state.

## Manual verification

After installing the archive in IntelliJ IDEA 2026.2 or newer:

- copy `aether-nodes-examples/src/test/resources/examples/conf/err/typo.conf` to `app.conf` in a trusted project;
- create a sibling `defaults.conf` with a `[server]` section that defines `host = example.org`;
- confirm one `AN1040` diagnostic on `hots`;
- confirm directive lines and keys receive semantic colors;
- confirm the `server` section appears in the Structure view; and
- run the JetBrains Plugin Verifier against the archive and IntelliJ IDEA 2026.2, then confirm it reports no
  compatibility errors.
