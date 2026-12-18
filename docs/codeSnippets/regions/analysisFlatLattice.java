final Lattice<Flat<Integer>> lattice = Flat.lattice();
final Flat<Integer> joined = lattice.join(Flat.known(1), Flat.known(2));
final Flat<Integer> met = lattice.meet(Flat.known(1), Flat.known(2));
final String answer = (joined instanceof Flat.Top<Integer> ? "top" : "other")
        + "/" + (met instanceof Flat.Bottom<Integer> ? "bottom" : "other");
