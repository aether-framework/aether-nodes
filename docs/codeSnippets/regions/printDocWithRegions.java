final SourceMap sources = SourceMap.create();
final SourceUnit unit = sources.addRoot(SourceText.of("call.pk", "f(alpha, beta)"));
final Doc arguments = Docs.join(Docs.concat(Docs.text(","), Docs.line()), List.of(
        Docs.annotated(unit.span(2, 7), Docs.text("alpha")),
        Docs.annotated(unit.span(9, 13), Docs.text("beta"))));
final Doc call = Docs.annotated(new EmitAnnotation(unit.span(0, 14), "f"), Docs.group(
        Docs.text("f("), Docs.indent(Docs.softLine(), arguments), Docs.softLine(), Docs.text(");")));
final CodeWriter out = CodeWriter.create();
out.line("function main() {").indent();
out.print(call, DocPrinter.create(PrintOptions.defaults().withLineWidth(16)));
out.newline().dedent().line("}");
return out.toString();
