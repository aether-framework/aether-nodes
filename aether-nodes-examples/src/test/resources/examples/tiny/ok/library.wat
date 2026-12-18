(module
  (type (;0;) (func (param i64) (result i64)))
  (func $square (;0;) (type 0) (param i64) (result i64)
    local.get 0
    local.get 0
    i64.mul
    local.set 0
    local.get 0
    return
  )
  (export "square" (func $square))
)
