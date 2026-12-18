final SlotScope scope = SlotScope.function("f");
scope.declare("number", null, SlotKind.PRIMITIVE);
scope.declare("value", null, SlotKind.OBJECT);
scope.close();
final Frame frame = new Frame(scope.layout(), null);
frame.setLong(0, 7L);
return frame.getLong(0) + " " + frame.get(0) + " " + frame.completionLabel();
