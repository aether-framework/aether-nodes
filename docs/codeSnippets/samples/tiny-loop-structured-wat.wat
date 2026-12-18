(module
  (type (;0;) (func (result i64)))
  (func $run (;0;) (type 0) (result i64)
    (local i64 i64 i64 i64 i64 i64)
    i64.const 10
    local.set 0
    i64.const 0
    local.set 1
    local.get 1
    local.set 2
    loop
      local.get 2
      local.get 0
      i64.lt_s
      i64.extend_i32_u
      local.set 3
      local.get 3
      i64.const 0
      i64.ne
      if
        i64.const 1
        local.set 4
        local.get 2
        local.get 4
        i64.add
        local.set 5
        local.get 5
        local.set 2
        br 1
      else
        local.get 2
        return
      end
    end
    unreachable
  )
  (export "run" (func $run))
)
