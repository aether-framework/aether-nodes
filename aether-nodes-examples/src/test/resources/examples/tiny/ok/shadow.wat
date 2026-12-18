(module
  (type (;0;) (func (param i64) (result i64)))
  (type (;1;) (func (result i64)))
  (func $pick (;0;) (type 0) (param i64) (result i64)
    (local i64)
    i64.const 1
    local.set 1
    local.get 0
    local.get 1
    i64.add
    local.set 1
    i64.const 2
    local.set 0
    local.get 1
    local.get 0
    i64.mul
    local.set 0
    local.get 0
    return
  )
  (func $main (;1;) (type 1) (result i64)
    (local i64)
    i64.const 4
    local.set 0
    local.get 0
    call $pick
    local.set 0
    local.get 0
    return
  )
  (export "pick" (func $pick))
  (export "main" (func $main))
)
