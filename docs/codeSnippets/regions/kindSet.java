final KindSet operators = CalcKind.KINDS.setOf(CalcKind.PLUS, CalcKind.MINUS, CalcKind.STAR);
final boolean containsStar = operators.contains(CalcKind.KINDS.kind(CalcKind.STAR));
// true
return containsStar;
