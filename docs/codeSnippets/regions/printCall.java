final Doc arguments = Docs.join(
        Docs.concat(Docs.text(","), Docs.line()),
        List.of(Docs.text("alpha"), Docs.text("beta"), Docs.text("gamma")));
final Doc call = Docs.concat(Docs.text("print"), Docs.bracketed("(", arguments, ")"));
final String narrow = DocPrinter.create(PrintOptions.defaults().withLineWidth(20)).print(call);
final String wide = DocPrinter.defaults().print(call);
return narrow + "|" + wide;
