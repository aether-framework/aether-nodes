final Interner<Name> names = Interner.create();
final Name canonical = names.intern(Name.of("x"));
final Name again = names.intern(Name.of("x"));
final IndexedInterner<Name> indexed = IndexedInterner.create();
final int x = indexed.idOf(Name.of("x"));
final int y = indexed.idOf(Name.of("y"));
return (canonical == again) + " " + x + " " + y + " " + indexed.valueOf(y);
