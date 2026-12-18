final CodeWriter c = CodeWriter.create();
c.write(CPrelude.standard().text());
c.line(CLineDirectives.directive(3, "main.pk"));
c.line("int32_t " + CNames.mangle("total") + "(int32_t a, int32_t b) {").indent();
c.line("return " + CArithmetic.wrappingAdd(
        CIntType.INT32, CAtom.variable("a"), CAtom.variable("b")) + ";");
c.dedent().line("}");
return c.toString();
