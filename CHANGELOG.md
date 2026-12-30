# Changelog

All notable changes to Aether Nodes are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and Aether Nodes adheres to
[Semantic Versioning](https://semver.org/spec/v2.0.0.html). While the version starts with `0.`, a minor release may
change the API; each such change is listed here with the step you have to take.

## [Unreleased]

## [0.2.0] - 2026-12-30

Editors help with writing code: completion, quick fixes, rename and inlay hints. The guide "Move a server from 0.1 to
0.2" in the documentation has the steps for a server that answers such requests itself.

### ✨ Added

🖊️ **Editor support: writing code**

- Completion with `LanguageFeatures.Builder.completion`. The documentation of an item is loaded when it is selected.
- A completion item can change another place of its file, for example add an import, and can leave the caret inside its
  text, for example between the parentheses of a function.
- Signature help with `signatureHelp`: the parameters of a call while its arguments are written.
- Quick fixes: the server offers every fix that a diagnostic carries, without a change to your language. The title is
  the message of the suggestion and names a short new text, for example "a key with a similar name exists: `port`".
  Without a message it is "Change to `port`". `quickFixes` sets title, kind, preferred mark and "fix all", or hides a
  fix.
- Code actions with `codeActions`. An edit can span several files and can be computed when the user picks the action.
- Rename with `rename`, in one file or in several. The language can refuse with a reason and the places in the way, or
  tell the user after the edit what the rename could not reach.
- A rename or an action changes every place or none. The server refuses an edit when a file has changed since, or when
  it reaches a file outside of the workspace.
- Inlay hints with `inlayHints`: types, parameter names or values between the characters of a file.

🧩 **Editor support: building blocks**

- `HighlightFilter` keeps parts of a file free of syntax colors, for example a block in another language.
- `inFile` gives the handler of your own request the syntax tree, the settings and the queries of a file.
- Every provider can read the limits of its host with `limits()`, the workspace folders with `folders()`, and the tree
  and the text of another file with `syntax(FileId)`.
- `Analysis` answers all these requests for a host without a language server. `WorkspaceEdit` describes their edits.
- `LspRequestContext.documentVersion` for your own requests that send edits.
- `LspRequestContext.documentVersionDiverged` for a client that raises the version of a document without telling the
  server, as IntelliJ does after a reload. The server then sends the diagnostics of the document again without a
  version, and edits of renames and code actions name none either, so a fix also works after a reload.
- `LspRequestContext.changedOnDisk` for your own requests that send edits or answer with places in closed files. It
  finds the files that have changed on disk without a report of the client.
- A references provider can tell the user what its search cannot reach, for example the code that reads a key: override
  `ReferencesProvider.find` and add a notice to the `References`. The server shows it after the answer.
  `Analysis.findReferences` returns it.
- Limits in `IdeLimits`: 500 completion items (`withMaxCompletionItems`), 256 code actions (`withMaxCodeActions`),
  10,000 replacements in one rename (`withMaxRenameEdits`) and 10,000 inlay hints (`withMaxInlayHints`).
- The types for rename and inlay hints, `References`, `QuickFixPolicy`, `QuickFix`, `CodeActionRequest` and
  `HighlightFilter` are marked as experimental, and so are `ReferencesProvider.find` and `Analysis.findReferences`. They
  can still change in a minor release.

🧪 **Testing a language**

- `CpuGrowth` in `aether-nodes-testkit` measures how much more CPU time a larger input takes, so a test can tell linear
  from quadratic work.

📚 **Examples and documentation**

- The configuration language server offers completion, quick fixes, rename and inlay hints. Try it with the templates
  for VS Code and IntelliJ.
- A guide for each of the four features, and one for the move from 0.1.

### 🔧 Changed

- `LanguageFeatures.Feature` and `ProtocolFeature` have more constants. A `switch` expression over one of them without
  `default` needs the missing branches.
- The server announces `codeActionProvider` to every client that supports code actions. Add it to a test that compares
  all capabilities. `ClientCapabilityPresets.vscodeLike()` declares the new features, so a test with it sees more
  capabilities as well.
- `LanguageFeatures.supports(Feature.CODE_ACTIONS)` is always `true`, also without a provider for code actions.
- A server with its own route for one of these requests keeps it. Remove the route when you register the provider;
  with both, the server builder throws an `IllegalArgumentException`.
- A provider, for example for hover, can run up to four times for one request, because the server repeats a request that
  a change in another file has interrupted. Do not count calls or change state in a provider.
- The server calls your `FileLoader` itself before it sends an edit or references, also in parallel for one path. The
  loader has to return the same text until the file changes.
- A diagnostic for an unexpected exception names the exception class but no longer the exception's message, which may
  carry data of the program being compiled or run. `AN0852` names the phase and the class. The template argument
  `message` is removed from `AN0500`, `AN0501`, `AN0513`, `AN0551`, `AN0660`, `AN0850`, `AN0852`, `AN1113` and
  `AN1120`. `AN0500`, `AN0513` and `AN0551` name the class in `exception` as before; `AN0501` and `AN0730` name it in
  the new argument `exception`, which replaces `message` in `AN0730`, and the cause notes of `AN0730` name only the
  class of each cause. Binding a removed argument now throws an `IllegalArgumentException`, and the arguments of these
  codes in JSON lines and SARIF no longer carry the message. Step: bind only the remaining arguments, and change a test
  that compares the text or the arguments of one of these diagnostics. A driver run that writes an internal error
  report keeps the full failure in that report; elsewhere the thrown exception stays available to the host, for
  example as `PipelineResult.failure()` or the cause of `QueryFailedException`.
- The `internal error:` line that `DriverMain` prints for an uncontained failure names the exception class only.
- The language server writes a failed request, and an isolation worker a failed task, to its error stream with the
  exception classes and stack frames but without exception messages, which may carry text of the open files or values
  held by the task; the message sent to the editor and the error returned to the host are unchanged.

### 🐛 Fixed

Bugs of 0.1.0:

- Language server: a request failed with "content modified" when another document was opened, changed or closed at the
  same time. IntelliJ then showed the file without colors until the next edit.
- Language server: a repaired error stayed visible when the client had dropped the empty list that removed it, for
  example after a reload in IntelliJ. The list is now sent again for each new version of the document.
- Language server: after an edit of an included file, its errors vanished for a moment until the files that include it
  were checked, and the same errors were sent again for each of these files.
- Language server: references in a closed file kept their old positions when the file had changed on disk and the client
  did not report it. The server now compares the closed files of the answer with the disk.
- Language server: a request that failed or exceeded its deadline after `shutdown` still sent a log message.
- JSON-RPC: a request that waited longer than 50 milliseconds for a free place could fall behind later ones.
- Queries: a parallel fan-out whose children read each other in a cycle failed now and then with a
  `QueryCycleException`, although the query had a fixpoint or fallback strategy.
- Processes: on Windows, the result of a killed process arrived while the process still held its output files and its
  working directory, so neither could be deleted at once.
- C builds: debug builds with clang were not reproducible when the clang package records its command line in the debug
  information, as the LLVM 18 package for Ubuntu does.

## [0.1.0] - 2026-12-18

The first public release: a framework for building compilers, interpreters, preprocessors and language tooling in plain
Java 25. Every module is on Maven Central under `de.splatgames.aether.nodes`; import `aether-nodes-bom` and start with
`aether-nodes-core`.

### ✨ Added

📖 **Reading source text**

- Lexers built from rules or written by hand, with modes, number shapes, escapes and exact token text.
- Recursive-descent parsers in ordinary Java, with operator tables for expressions and recovery after errors.
- Lossless syntax trees with typed views and edits, or values computed without a tree.
- Diagnostics with codes, labels, suggested fixes, lint levels and explanations, rendered for a terminal.
- Positions that survive includes and macro expansions.
- Limits for size, nesting and repetition, so that malformed input ends in a diagnostic.
- `aether-nodes-combinator` (experimental): grammars declared with typed combinators.

🧵 **Preprocessing**

- Includes, conditionals, and object-like and function-like macros, on text or on tokens.
- File access that a policy has to allow.
- Pattern macros and macro hygiene (both experimental).

🧠 **Analysis**

- Pipelines from phases that run once or per unit, also concurrently.
- Scopes, scope graphs, unification and lattices.
- Control-flow graphs, SSA form, dataflow analysis and pass pipelines.
- `aether-nodes-query` (experimental): queries that recompute only what changed.

⚙️ **Running and generating code**

- An interpreter toolkit with limits for steps, call depth and time, and capabilities the host grants.
- Generated source text with source maps and correct literals and names for the target language.
- JVM class files through the class-file API of the JDK, and WebAssembly binary modules with validation.
- C compiled by an installed GCC or Clang, with the messages of the tool mapped back to your source.
- Tasks in isolated worker JVMs with limits for memory, time and output.

🚢 **Shipping a compiler**

- A command-line driver: options, input scanning, separate compilation, a build cache, watch mode, reproducible archives,
  and reports as text, JSON Lines or SARIF.
- A Maven plugin that runs your compiler inside a build, in process or forked.

🖊️ **Editor support**

- Formatting, highlighting, outline, folding, hover, document links, definitions and references.
- A Language Server Protocol 3.17 server over those features, and a client for tests in memory.
- Templates for a VS Code extension and an IntelliJ plugin, in the repository.

🧪 **Testing a language**

- Inline snapshots, golden directories, corpus files, fixtures with marked positions, and invariants for lexers and
  parsers, with an adapter for JUnit.

🧰 **Kits**

- `aether-nodes-kit-lines` for line-oriented formats, `aether-nodes-kit-config` for layered configuration and
  `aether-nodes-kit-jvmsig` for Java-like signatures.

### 📌 Known limits

- The language server sends diagnostics on its own and does not answer pull requests for them. Completion, rename, code
  actions, signature help and inlay hints are not built in; a server can add further methods itself.
- Limits inside one JVM are cooperative and not a sandbox; see [SECURITY.md](SECURITY.md).
- A worker process is not confined by the operating system unless the host wraps its start.

[Unreleased]: https://github.com/aether-framework/aether-nodes/compare/v0.2.0...develop
[0.2.0]: https://github.com/aether-framework/aether-nodes/compare/v0.1.0...v0.2.0
[0.1.0]: https://github.com/aether-framework/aether-nodes/releases/tag/v0.1.0
