final LanguageResult<SyntaxTree> result = TINY.parse("a + b");
if (result.hasErrors()) {
    result.printDiagnostics();
}
final SyntaxTree tree = result.valueOrThrow();
return SyntaxDump.indented(tree.root());
