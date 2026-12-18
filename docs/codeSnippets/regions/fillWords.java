final Doc words = Docs.fill(List.of(
        Docs.text("lorem"), Docs.line(), Docs.text("ipsum"), Docs.line(), Docs.text("dolor"),
        Docs.line(), Docs.text("sit"), Docs.line(), Docs.text("amet"), Docs.line(),
        Docs.text("consectetur")));
return DocPrinter.create(PrintOptions.defaults().withLineWidth(20)).print(words);
