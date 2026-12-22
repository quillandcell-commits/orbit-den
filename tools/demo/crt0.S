  .section .text.start,"ax"
  .global _start
_start:
  mov.l stk,r15
  mov.l bs,r0
  mov.l be,r1
  mov #0,r2
1: cmp/hs r1,r0
  bt 2f
  mov.l r2,@r0
  bra 1b
  add #4,r0
2: mov.l mn,r0
  jsr @r0
  nop
3: bra 3b
  nop
  .align 2
stk: .long 0x06100000
bs: .long _bss
be: .long _ebss
mn: .long _main
