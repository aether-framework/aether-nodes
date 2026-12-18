final SourceMap sources = SourceMap.create();
final SourceUnit root = sources.addRoot(SourceText.of(
        "ports.cfg", "@define PORT 8080\nport=${PORT}\n"));
final Diagnostics diagnostics = Diagnostics.create();
final TextPreprocessor processor = TextPreprocessor.builder()
        .directives(TextDirectiveSyntax.columnZero("@"))
        .directive("define", TextDirectives.define())
        .substitution(SubstitutionSyntax.delimited("${", "}"))
        .build();
final TextPreprocessResult result = processor.run(
        PreprocessRequest.of(root, diagnostics));
return result.text().asString()
        + "steps=" + result.report().steps()
        + ", macros=" + result.macros().names();
