final SlotScope outer = SlotScope.function("outer");
final Declaration declared = outer.declare("value", null, SlotKind.PRIMITIVE);
final SlotScope nested = outer.nestedFunction("nested");
final VariableRef captured = nested.resolve("value");
nested.close();
outer.close();
return declared + " " + captured + " captured "
        + outer.layout().isCaptured(SlotKind.PRIMITIVE, 0);
