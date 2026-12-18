final GreenCache cache = GreenCache.create();
final GreenToken one = cache.token(NUMBER, "1", List.of(), List.of());
final GreenToken plus = cache.token(PLUS, "+", List.of(), List.of());
final GreenToken two = cache.token(NUMBER, "2", List.of(), List.of());
final GreenNode first = cache.node(BINARY, List.of(one, plus, two));
final GreenNode second = cache.node(BINARY, List.of(one, plus, two));
final GreenNode wideFirst = cache.node(LIST, List.of(one, plus, two, one));
final GreenNode wideSecond = cache.node(LIST, List.of(one, plus, two, one));
final List<Boolean> result = List.of(
        first == second, wideFirst == wideSecond, wideFirst.isEquivalentTo(wideSecond));
// [true, false, true]
return result;
