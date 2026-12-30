# Conf VS Code extension template

This directory is a small extension template for a language built with Aether Nodes. It starts the configuration
example's language server and provides diagnostics, semantic highlighting, an outline, folding, document links, hover,
go to definition, formatting, completion, quick fixes, rename of macros, and inlay hints. The TextMate grammar keeps
comments and string values readable while the server is starting.

## Requirements

- VS Code 1.91 or newer
- Java 25 or newer
- Node.js 22 or newer with npm, for building the extension only

## Build the server

Run this command from the repository root:

```shell
mvn -B -pl aether-nodes-examples -am package -DskipTests
```

It creates `aether-nodes-examples/target/aether-nodes-examples-conf-server.jar`.

## Build and try the extension

Run these commands in `editors/vscode`:

```shell
npm ci
npm test
```

Open `editors/vscode` as a folder in VS Code and press F5. The Extension Development Host opens `sample/`.
`app.conf` shows one error on the misspelled key `hots`.

## Server lookup and settings

The extension looks for Java in this order:

1. `conf.server.javaHome`, interpreted as a Java installation directory
2. `JAVA_HOME`
3. `java` or `java.exe` on the `PATH`

It looks for the server jar in this order:

1. the absolute path in `conf.server.jar`
2. `AETHER_NODES_CONF_SERVER_JAR`
3. `out/server/aether-nodes-examples-conf-server.jar` inside the extension
4. the jar in `aether-nodes-examples/target/` of a development checkout

An explicit setting or environment variable that names a missing file is reported instead of being ignored. Location and
configuration failures offer **Open Settings** and leave the language configuration and fallback grammar active. A
connection failure is reported once by the **Conf Language Server** client. Reload the VS Code window after changing a
server setting. Use `conf.trace.server` with `off`, `messages`, or `verbose` to control protocol tracing.

## File association

VS Code's built-in Properties language also recognizes `.conf`. If a file opens as Properties, set
`"files.associations": { "*.conf": "conf" }` in the user or workspace settings.

## Adapt the template

Rename every language-specific location, then run `npm test` to find identities that no longer agree.

| File | Change |
| --- | --- |
| `package.json` | Change `name`, `displayName`, `description`, `version`, `publisher`, and package output. |
| `package.json` | Change the language id, aliases, extensions, and grammar language, scope, and path. |
| `package.json` | Change all three `conf.*` setting keys and their descriptions. |
| `src/server.ts` | Change the four exported identity and runtime constants. |
| `src/server.ts` | Change the development-checkout path and setting names in messages. |
| `src/extension.ts` | Change the client display name and startup error text. |
| `language-configuration.json` | Change the comment, bracket, and pairing rules. |
| `syntaxes/conf.tmLanguage.json` | Rename the file, scope, and fallback patterns. |
| `sample/` | Replace the sample files and update the smoke-test diagnostic expectation. |

Add `semanticTokenTypes` or `semanticTokenScopes` contributions to `package.json` only when the server advertises custom
token types. The configuration server uses only standard token types.

## Package for local installation

Compile the extension first:

```shell
npm run compile
```

Create `out/server/` and copy `aether-nodes-examples/target/aether-nodes-examples-conf-server.jar` into it. Then
package the extension:

```shell
npm run package
```

The package command writes `out/aether-nodes-example-language-0.1.0.vsix`; it never publishes or signs the extension.
It supplies the packaging tool's `--allow-missing-repository` and `--skip-license` options because this private template
has neither a repository field nor a copied license file, so packaging does not stop for interactive confirmation.
The committed lock file fixes every direct and transitive npm package to a registry URL and SHA-512 integrity value.
The committed `.npmrc` disables audit submission, funding and update notices, and every dependency install script.
`@vscode/vsce-sign@2.1.1` declares the only install script in the locked dependency graph; `npm ci` does not run it.
Local unsigned packaging still works because the packaging tool runs the template's `vscode:prepublish` script, which
runs `compile`; neither it nor `npm run package` runs a dependency installation script.

## Manual check in VS Code

With the server jar built, press F5 and verify that `app.conf` reports language **Conf**, marks only `hots` as an error,
shows semantic colours and the `server` outline, folds the server section, hovers `port`, follows `${PORT}` to its
definition, opens `defaults.conf` from the include, and formats a badly spaced file. Verify the hint `= 8080` behind
`${PORT}`, the quick fix **a key with a similar name exists: `host`** on `hots`, the proposal `host` after typing `ho`
in the server section, and a rename of `PORT` that changes both places. Edit `defaults.conf` outside the editor and verify the diagnostics refresh. Set `conf.server.jar` to a relative path or `null` in settings JSON.
Reload to verify the startup notification while fallback colours remain. Set `conf.trace.server` to `verbose` and verify
messages appear in the **Conf Language Server** output channel. Close the window and verify the server stops cleanly.

## License

Apache License 2.0. See the repository's `LICENSE` file.
