final ParseResult<MethodSyntax> result = SignatureParser.parseMethod(
        SourceText.of("<signature>", "void foo(String s, int[] a)"));
final MethodSyntax method = result.value();
final String first = method.parameters().getFirst().name();
// first -> s
