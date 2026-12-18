(module
  (type (;0;) (func (param i64)))
  (type (;1;) (func))
  (import "env" "print" (func (;0;) (type 0)))
  (func (;1;) (type 1)
    i32.const 0
    i64.load8_u
    call 0
  )
  (memory (;0;) 1)
  (export "run" (func 1))
  (data (;0;) (offset i32.const 0) "A")
)
