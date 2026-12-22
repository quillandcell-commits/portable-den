	.set noreorder
	.section .text.start,"ax"
	.globl _start
_start:	la $gp,_gp
	jal main
	nop
	.macro lib name, n
	.section .lib.stub,"a"
	.word 9f
	.2byte 0, 0x4001
	.byte 5, 0
	.2byte \n
	.word 7f
	.word 8f
	.section .rodata.names,"a"
9:	.asciz "\name"
	.balign 4
	.section .rodata.sceNid,"a"
7:
	.section .sceStub.text,"ax"
8:
	.endm
	.macro fn name, nid
	.section .rodata.sceNid,"a"
	.word \nid
	.section .sceStub.text,"ax"
	.globl \name
\name:	jr $ra
	nop
	.endm
	lib sceDisplay, 3
	fn sceDisplaySetMode, 0x0E20F177
	fn sceDisplaySetFrameBuf, 0x289D82FE
	fn sceDisplayWaitVblankStart, 0x984C27E7
	lib sceGe_user, 2
	fn sceGeListEnQueue, 0xAB49E76A
	fn sceGeDrawSync, 0xB287BD61
	lib sceCtrl, 2
	fn sceCtrlReadBufferPositive, 0x1F803938
	fn sceCtrlSetSamplingMode, 0x1F4011E6
	.section .rodata.sceModuleInfo,"a"
	.2byte 0
	.byte 0, 1
	.ascii "PortableDenDemo"
	.space 15
	.word _gp, _stub, _stub, _stub, _stub_end
