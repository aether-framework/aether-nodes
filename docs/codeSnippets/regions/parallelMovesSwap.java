final ValueId left = new ValueId(0);
final ValueId right = new ValueId(1);
final ValueId temporary = new ValueId(2);
final List<Move> ordered = ParallelMoves.sequentialize(
        List.of(new Move(left, right), new Move(right, left)),
        () -> temporary);
return ordered.toString();
