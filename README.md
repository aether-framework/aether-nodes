<div align="center">

<img src="docs/images/logo.svg" width="96" alt="Aether Nodes">

<h1>Aether Nodes</h1>

<p><strong>Compilers, interpreters, preprocessors and language tooling in plain Java.<br>
No grammar files, no generators: your language is ordinary Java code you can debug.</strong></p>

<p>
  <a href="https://central.sonatype.com/artifact/de.splatgames.aether.nodes/aether-nodes-core"><img src="https://img.shields.io/maven-central/v/de.splatgames.aether.nodes/aether-nodes-core?label=Maven%20Central&color=603EC6" alt="Maven Central"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-Apache--2.0-blue.svg" alt="License: Apache 2.0"></a>
  <a href="https://openjdk.org/projects/jdk/25/"><img src="https://img.shields.io/badge/Java-25%2B-orange" alt="Java 25+"></a>
  <a href="https://github.com/aether-framework/aether-nodes/actions/workflows/build.yml"><img src="https://github.com/aether-framework/aether-nodes/actions/workflows/build.yml/badge.svg" alt="Build"></a>
  <a href="https://docs.splatgames.de/user/aether/nodes"><img src="https://img.shields.io/badge/docs-docs.splatgames.de-603EC6" alt="Documentation"></a>
</p>

<p>
  <a href="#-quick-start">Quick start</a> ·
  <a href="#-installation">Installation</a> ·
  <a href="#-modules">Modules</a> ·
  <a href="https://docs.splatgames.de/user/aether/nodes">Documentation</a> ·
  <a href="https://docs.splatgames.de/java/aether/nodes">JavaDoc</a> ·
  <a href="https://github.com/aether-framework/aether-nodes/releases">Releases</a>
</p>

</div>

## Overview

Every language needs the same groundwork: a lexer, a parser that survives broken input, error messages that point at
the right place, and later an interpreter, a code generator, a command line and editor support. Parser generators cover
the first part and hand you code you did not write.

**Aether Nodes** is a Java 25 framework for that groundwork. You write the lexer rules, the grammar and the backend in
Java, and the framework supplies the parts that are the same in every language. A breakpoint in your grammar stops where
you set it, because your grammar is a Java class.

## 📋 Table of Contents

- [Why Aether Nodes](#-why-aether-nodes)
- [Quick Start](#-quick-start)
- [Installation](#-installation)
- [Modules](#-modules)
- [Examples](#-examples)
- [When to Use Something Else](#-when-to-use-something-else)
- [Requirements](#-requirements)
- [Project Status](#-project-status)
- [Building from Source](#-building-from-source)
- [Contributing](#-contributing)
- [Security](#-security)
- [License](#-license)

## ✨ Why Aether Nodes

- **🧭 Broken input is normal input.** A parser built with it reports a diagnostic, recovers and still returns a result.
  Nesting depth, token counts, include depth and expansion size have limits you can set.
- **🎯 Errors point at the source.** Diagnostics have a code, labels, suggestions and a rendered excerpt, also when the
  text came out of an include or a macro expansion.
- **🌳 Lossless trees when you want them.** Keep every space and comment for formatters and editors, or skip the tree and
  compute a value directly.
- **🧱 Take what you need.** A small expression parser needs one module. Interpreters with limits, JVM class files,
  WebAssembly, a compiler driver, a Maven plugin and a language server are separate modules on top.
- **🪶 No third-party runtime libraries.** The modules depend on each other and on the JetBrains annotations. The JUnit
  adapter adds the JUnit API, and the Maven plugin the Maven API.
- **☕ Plain class path.** No `module-info.java`, no `--add-opens`, no preview features.

## 🚀 Quick Start

A language that evaluates `1 + 2 * 3`, in one file and with one dependency, `aether-nodes-core`:

<!-- quick-start -->
```java
import de.splatgames.aether.nodes.*;
import de.splatgames.aether.nodes.kind.*;
import de.splatgames.aether.nodes.lex.*;
import de.splatgames.aether.nodes.parse.*;
import de.splatgames.aether.nodes.parse.grammar.*;

public final class Calc {

    // 1. The tokens and nodes of the language.
    enum Kind implements KindDeclaration {
        NUMBER(KindSpec.token().withDisplay("number")),
        PLUS(KindSpec.fixed("+")),
        STAR(KindSpec.fixed("*")),
        WHITESPACE(KindSpec.trivia()),
        UNKNOWN(KindSpec.errorToken()),
        EOF(KindSpec.eof()),
        BINARY(KindSpec.node()),
        ERROR(KindSpec.errorNode());

        static final EnumKinds<Kind> KINDS = EnumKinds.of(Kind.class);

        private final KindSpec spec;

        Kind(KindSpec spec) {
            this.spec = spec;
        }

        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }

    // 2. The lexer and the precedence of the operators.
    static final Language CALC = Language.builder("calc", Kind.KINDS,
            RuleLexer.builder(Kind.KINDS)
                    .whitespace(CharClass.PATTERN_WHITE_SPACE, Kind.WHITESPACE)
                    .number(NumberShape.decimalInteger(), Kind.NUMBER)
                    .punctuation()
                    .build())
            .build();

    static final OperatorTable OPERATORS = OperatorTable.builder(Kind.KINDS)
            .infixLeft(1, Kind.BINARY, Kind.PLUS)
            .infixLeft(2, Kind.BINARY, Kind.STAR)
            .operandLabel("number")
            .build();

    // 3. What the operators do. A missing operand arrives as null and counts as zero.
    static final PrattValues<Long> ARITHMETIC = new PrattValues<>() {
        @Override
        public Long infix(SyntaxKind operator, Long left, Long right) {
            long a = left == null ? 0 : left;
            long b = right == null ? 0 : right;
            return Kind.KINDS.require(operator) == Kind.PLUS ? a + b : a * b;
        }
    };

    // 4. The grammar: an ordinary class with ordinary methods.
    static final class Grammar extends ParserBase<Kind> {
        Grammar(Parser parser) {
            super(parser, Kind.KINDS);
        }

        Long sum() {
            Long result = Pratt.evaluate(this.parser(), OPERATORS, this::number, ARITHMETIC);
            if (result == null) {
                this.parser().errorExpected();
            }
            return result;
        }

        private Long number(Parser parser) {
            return this.at(Kind.NUMBER) ? this.takeLong(Kind.NUMBER) : null;
        }
    }

    public static void main(String[] args) {
        String text = args.length == 0 ? "1 + 2 * 3" : args[0];
        LanguageResult<Long> result = CALC.parseValue(text, Grammar::new, Grammar::sum);
        if (result.hasErrors()) {
            System.err.print(result.render());
        } else {
            System.out.println(result.value());
        }
    }
}
```

It prints `7`. Run it with `"1 + * 3"`, and it says what is wrong and where:

```text
error[AN0200]: expected number, found `*`
 --> <input>:1:4
  |
1 | 1 + * 3
  |    ^

error: aborting due to 1 previous error
```

The documented version of this program is
[`HelloMote`](aether-nodes-examples/src/main/java/de/splatgames/aether/nodes/examples/mote/hello/HelloMote.java) in the
examples, where the language then grows into one with variables, functions and tests.

## 📦 Installation

Every module is on Maven Central under the group `de.splatgames.aether.nodes`. Import the bill of materials once, and
leave the versions out everywhere else.

**Maven**

```xml
<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>de.splatgames.aether.nodes</groupId>
            <artifactId>aether-nodes-bom</artifactId>
            <version>0.2.0</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
    </dependencies>
</dependencyManagement>

<dependencies>
    <dependency>
        <groupId>de.splatgames.aether.nodes</groupId>
        <artifactId>aether-nodes-core</artifactId>
    </dependency>
</dependencies>
```

<details>
<summary>Gradle (Kotlin / Groovy)</summary>

```kotlin
// Kotlin
dependencies {
    implementation(platform("de.splatgames.aether.nodes:aether-nodes-bom:0.2.0"))
    implementation("de.splatgames.aether.nodes:aether-nodes-core")
}
```

```groovy
// Groovy
dependencies {
    implementation platform('de.splatgames.aether.nodes:aether-nodes-bom:0.2.0')
    implementation 'de.splatgames.aether.nodes:aether-nodes-core'
}
```

</details>

## 🧩 Modules

Start with `aether-nodes-core` and add a module when you need what it does.

| | Module | What it is for |
|---|---|---|
| **Read** | `aether-nodes-core` | Source text and positions, diagnostics, lexer, parser, syntax trees, pipelines |
| | `aether-nodes-combinator` 🧪 | Grammars declared with typed parser combinators instead of methods |
| | `aether-nodes-preprocess` | Includes, conditionals and macros, on text or on tokens |
| **Understand** | `aether-nodes-analysis` | Names, scopes, scope graphs, unification and lattices |
| | `aether-nodes-ir` | Control-flow graphs, SSA form and dataflow analysis |
| | `aether-nodes-query` 🧪 | Incremental queries that recompute only what changed |
| **Run and generate** | `aether-nodes-runtime` | An interpreter toolkit with execution limits and capabilities |
| | `aether-nodes-emit` | Generated source text with positions and source maps |
| | `aether-nodes-jvm` | JVM class files, through the class-file API of the JDK |
| | `aether-nodes-wasm` | WebAssembly binary modules |
| | `aether-nodes-process` | External tools such as C compilers, and tasks in isolated worker JVMs |
| **Ship** | `aether-nodes-driver` | The command line of a compiler: inputs, outputs, caching, SARIF and JSON reports |
| | `aether-nodes-maven-plugin` | Your compiler inside a Maven build |
| **Editors** | `aether-nodes-format` | Pretty printing within a line width |
| | `aether-nodes-ide` | Highlighting, hover, outline, folding, definitions, references and formatting |
| | `aether-nodes-lsp` | A Language Server Protocol server over those features |
| | `aether-nodes-json` | JSON and JSON-RPC |
| **Test** | `aether-nodes-testkit` | Snapshots, golden files, marked fixtures and parser invariants |
| | `aether-nodes-testkit-junit` | The test kit as JUnit dynamic tests |
| **Kits** | `aether-nodes-kit-lines` | Line-oriented formats: continuations, comments, sections, entries |
| | `aether-nodes-kit-config` | Layered configuration that knows where each value came from |
| | `aether-nodes-kit-jvmsig` | Java-like signatures compiled to JVM descriptors |

🧪 The whole module is experimental; see [Project Status](#-project-status).

`editors/` holds templates for a [VS Code extension](editors/vscode/README.md) and an
[IntelliJ plugin](editors/intellij/README.md) that start your language server. They are starting points to copy, not
published artifacts.

## 🔬 Examples

[`aether-nodes-examples`](aether-nodes-examples/src/main/java/de/splatgames/aether/nodes/examples) contains complete
small languages. They are compiled and tested with every build and are not published.

| Example | What it shows |
|---|---|
| `mote` | The tutorial language, from the first lexer to an evaluator, tests and a sandbox |
| `calc` | A calculator with an interpreter and a compiler driver |
| `conf` | A configuration language with a preprocessor, a formatter and a language server |
| `minic` | A C-like front end with token macros and hygienic names |
| `conf.script` | Scripts inside that configuration language, with limits and worker processes |
| `tiny` | A compiled language with WebAssembly, C and native output |
| `packets` | Packet layouts compiled to Java source and class files |
| `signatures` | Java-like signatures read with parser combinators |

The guides in [`docs/`](docs/topics) are the source of the documentation site, and every Java snippet in them comes from
these examples.

## 🤔 When to Use Something Else

| Your situation | Better choice |
|---|---|
| You want to write a grammar file and generate the parser | A parser generator such as ANTLR |
| You need a parser for a language that already exists | That language's own compiler or library |
| The tool has to run in a browser | A framework for JavaScript; Aether Nodes runs on a JDK |
| You write the language in Java and want to own its grammar, errors and backend | **Aether Nodes** |

## 🔧 Requirements

- JDK 25 or newer
- Maven 3.9.9 or newer for the Maven plugin and for building from source

## 🧭 Project Status

Version 0.2.0 is the current release.

- While the version starts with `0.`, a minor release (0.3.0) may change the API; a patch release (0.2.1) only fixes.
  [CHANGELOG.md](CHANGELOG.md) lists every change with the step you have to take.
- Experimental API carries `@ApiStatus.Experimental` and can change in any release. Among it are the whole combinator and
  query modules, macro hygiene and pattern macros, the raw protocol types of the language server and the
  garbage-collection types of the WebAssembly module.
- Types in packages named `internal` are not API.

## 🔨 Building from Source

```bash
git clone https://github.com/aether-framework/aether-nodes.git
cd aether-nodes
mvn -B clean verify
```

This runs the compiler with Error Prone and Aether Style Guard, Checkstyle, all tests, the architecture tests and the
JavaDoc build. The editor templates have builds of their own, described in their folders.

## 🤝 Contributing

Contributions are welcome: code, tests, documentation, or a small program that turns a vague report into a fixable one.

Start with **[CONTRIBUTING.md](CONTRIBUTING.md)**. Commits are signed off under the [DCO](DCO), AI-assisted work is
welcome under [AI_USAGE.md](AI_USAGE.md), and everyone taking part follows the [Code of Conduct](CODE_OF_CONDUCT.md).

## 🔒 Security

Please report vulnerabilities **privately**, never in a public issue:
[GitHub Security Advisories](https://github.com/aether-framework/aether-nodes/security/advisories/new) or
`security@splatgames.de`. The [security policy](SECURITY.md) says what the framework guarantees and how fast we answer.

> [!IMPORTANT]
> Limits inside one JVM are not a sandbox. Run code you do not trust in a separate process;
> [SECURITY.md](SECURITY.md) has the details.

## 📄 License

Released under the [Apache License 2.0](LICENSE); see [NOTICE](NOTICE).

Copyright 2026 [Splatgames.de Software](https://software.splatgames.de) and Contributors.
