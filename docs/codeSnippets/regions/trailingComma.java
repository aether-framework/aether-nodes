final GroupId arrayGroup = GroupId.create("array");
final Doc array = Docs.group(arrayGroup,
        Docs.text("["),
        Docs.indent(
                Docs.softLine(),
                Docs.join(Docs.concat(Docs.text(","), Docs.line()),
                        List.of(Docs.text("one"), Docs.text("two"), Docs.text("three"))),
                Docs.ifBreak(Docs.text(","), Docs.empty(), arrayGroup)),
        Docs.softLine(),
        Docs.text("]"));
return DocPrinter.create(PrintOptions.defaults().withLineWidth(10)).print(array);
