final ListValue first = new ListValue(List.of(
        new ListValue.Element(IntegerValue.of(1), Span.of(0, 10, 11))));
final ListValue second = new ListValue(List.of(
        new ListValue.Element(IntegerValue.of(1), Span.of(1, 3, 4))));
// first.equals(second) -> false
// first.sameAs(second) -> true
