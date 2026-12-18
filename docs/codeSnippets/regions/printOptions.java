final PrintOptions options = PrintOptions.defaults()
        .withLineWidth(20)
        .withTabs(true);
final Doc arguments = Docs.join(
        Docs.concat(Docs.text(","), Docs.line()),
        List.of(Docs.text("alpha"), Docs.text("beta"), Docs.text("gamma")));
final Doc call = Docs.concat(Docs.text("print"), Docs.bracketed("(", arguments, ")"));
return DocPrinter.create(options).print(call);
