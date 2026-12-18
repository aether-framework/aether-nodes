final String message = KitJvmsigCodes.PRIMITIVE_TYPE_ARGUMENT.template()
        .bind(Arg.type("type", "int"))
        .toPlainString();
// message -> primitive type `int` cannot be a type argument
