final Elision<Integer> shown = Elision.of(List.of(1, 2, 3, 4, 5, 6, 7, 8, 9, 10), 6);
return shown.head() + " | " + shown.skipped() + " | " + shown.tail();
