ENTRY(_start)
SECTIONS { . = DEFINED(prx) ? 0 : 0x08904000;
 .text : { *(.text.start) *(.text .text.*) }
 .sceStub.text : { *(.sceStub.text) }
 . = ALIGN(4); _stub = .; .lib.stub : { *(.lib.stub) } _stub_end = .;
 .rodata.sceModuleInfo : ALIGN(16) { *(.rodata.sceModuleInfo) }
 .rodata.sceNid : { *(.rodata.sceNid) }
 .rodata : { *(.rodata.names) *(.rodata .rodata.*) }
 .data : ALIGN(16) { *(.data .data.* .sdata .sdata.*) } _gp = .;
 .bss : ALIGN(64) { *(.bss .bss.* .sbss .sbss.* COMMON) }
 /DISCARD/ : { *(.reginfo) *(.MIPS.abiflags) *(.eh_frame) *(.comment) *(.pdr) *(.gnu.attributes) } }
