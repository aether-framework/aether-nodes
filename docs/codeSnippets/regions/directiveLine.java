final SourceUnit unit = SourceUnit.standalone(SourceText.of(
        "main.cfg", "  %version  3.1 \nname = demo\n"));
final DirectiveLine line = DirectiveLine.of(
        unit, unit.span(0, 16), unit.span(3, 10));
return line.name() + " [" + line.argumentText() + "] " + line.argument();
