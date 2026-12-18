final SourceMap sources = SourceMap.create();
final SourceUnit root = sources.addRoot(
        SourceText.of("main.cfg", "@line 100 \"v.cfg\"\nx\n"));
final Diagnostics diagnostics = Diagnostics.create();
final TextPreprocessor processor = TextPreprocessor.builder()
        .directives(TextDirectiveSyntax.lineStart("@"))
        .directive("line", TextDirectives.line())
        .build();
final TextPreprocessResult _ = processor.run(PreprocessRequest.of(root, diagnostics));
return sources.presumedPosition(root.id(), 18, ColumnUnit.UTF16);
