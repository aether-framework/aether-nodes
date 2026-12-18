final SourceMap sources = SourceMap.create();
final SourceUnit unit = sources.addRoot(SourceText.of(
        "physical.cfg", "a\nb\n#line 100 \"virtual.cfg\"\nc\nd\ne\n"));
sources.setLineRemaps(unit.id(), List.of(new LineRemap(4, 100, "virtual.cfg")));
final int offset = unit.text().asString().indexOf("e\n");
final PresumedPosition position = sources.presumedPosition(unit.id(), offset, ColumnUnit.UTF16);
return position.name() + ":" + position.line() + ":" + position.column();
