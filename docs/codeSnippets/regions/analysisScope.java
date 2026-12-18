final Scope<Var> root = Scope.root();
final Var length = new Var(Name.of("length"), Ns.VALUE);
root.declare(length);
root.freeze();
final Scope<Var> block = root.child();
block.declare(new Var(Name.of("width"), Ns.VALUE));
block.freeze();
final Resolution<Var> resolved = block.resolve(Name.of("length"), Ns.VALUE);
return resolved instanceof Resolution.Found<Var>(final Var symbol)
        ? symbol.name() + " " + block.visible(Ns.VALUE).size()
        : "missing";
