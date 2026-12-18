record Interpolation(int braceDepth) implements LexMode { }
final ModeStack base = ModeStack.of(new Interpolation(0));
final ModeStack nested = base.push(new Interpolation(1));
final ModeStack restored = nested.pop();
final ModeTable modes = ModeTable.create(base);
final int state = modes.intern(nested);
return List.of(restored.equals(base), state, modes.stack(state).top());
