final Environment root = Environment.root();
root.define("x", 1L);
final Environment child = root.child();
child.define("y", 2L);
child.assign("x", 3L);
return root.lookup("x") + " " + child.lookup("y") + " "
        + root.isBound("y") + " " + child.localNames();
