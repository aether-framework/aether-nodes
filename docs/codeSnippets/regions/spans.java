final SourceUnit unit = SourceUnit.standalone(SourceText.of("input.calc", "1 + * 2"));
final Span star = unit.span(4, 5);
final String shown = star + " " + unit.map().text(star);
// "#0:4..5 *"
return shown;
