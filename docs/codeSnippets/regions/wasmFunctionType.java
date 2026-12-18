final FuncType add = FuncType.of(List.of(NumType.I32, NumType.I32), List.of(NumType.I64));
final FuncType callback = FuncType.of(List.of(RefType.FUNCREF), List.of());
return add + " | " + callback;
