final GreenNode green = GreenNode.of(
        FILE,
        List.of(GreenToken.of(IDENT, "x")));
final String result = SyntaxDump.indented(SyntaxTree.detached(green).root());
// FILE@0..1\n  IDENT@0..1 "x"\n
return result;
