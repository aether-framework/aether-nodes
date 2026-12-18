final SourceMap sources = SourceMap.create();
final SourceUnit root = sources.addRoot(
        SourceText.of("app.cfg", "@define f(p) <${p}>\nv ${f(v)}\n"));
final TextPreprocessResult result = TextPreprocessor.builder()
        .directives(TextDirectiveSyntax.lineStart("@"))
        .directive("define", TextDirectives.define())
        .substitution(SubstitutionSyntax.delimited("${", "}"))
        .build()
        .run(PreprocessRequest.of(root, Diagnostics.create()));
final SourceUnit output = result.output();
final ExpansionNavigator navigator = ExpansionNavigator.of(sources);
final Span argument = output.span(4, 5);
final Span bracket = output.span(3, 4);
return navigator.editableOrigin(argument) + " " + navigator.navigationTarget(bracket) + " "
        + navigator.renameFeasibility(List.of(output.span(1, 2), argument));
