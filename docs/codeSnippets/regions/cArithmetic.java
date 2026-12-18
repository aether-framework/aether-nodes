final CAtom a = CAtom.variable("a");
final CAtom b = CAtom.variable("b");
final CAtom count = CAtom.literal(CIntType.INT32, 33);
return String.join("\n",
        "int32_t sum = " + CArithmetic.wrappingAdd(CIntType.INT32, a, b) + ";",
        "int32_t quotient = " + CArithmetic.divide(CIntType.INT32, a, b) + ";",
        "int32_t shifted = " + CArithmetic.shiftLeft(CIntType.INT32, a, count) + ";");
