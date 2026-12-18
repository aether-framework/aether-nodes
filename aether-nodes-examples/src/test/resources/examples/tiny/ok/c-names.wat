(module
  (type (;0;) (func (param i64 i64) (result i64)))
  (type (;1;) (func (result i64)))
  (func $auto (;0;) (type 0) (param i64) (param i64) (result i64)
    local.get 0
    local.get 1
    i64.add
    local.set 1
    local.get 1
    return
  )
  (func $main (;1;) (type 1) (result i64)
    (local i64 i64)
    i64.const 20
    local.set 0
    i64.const 22
    local.set 1
    local.get 0
    local.get 1
    call $auto
    local.set 1
    local.get 1
    return
  )
  (export "auto" (func $auto))
  (export "main" (func $main))
)
