OUTPUT_FORMAT("elf32-sh") OUTPUT_ARCH(sh) ENTRY(_start)
SECTIONS { . = 0x06004000; .text : { *(.text.start) *(.text*) *(.rodata*) } .data : { *(.data*) } _bss = .; .bss : { *(.bss*) *(COMMON) } . = ALIGN(4); _ebss = .; /DISCARD/ : { *(.eh_frame) *(.comment) } }
