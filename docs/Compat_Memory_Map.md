Software Date Code and hardware memory addresses. 
returns a hex value to be interpeted as human readable decimal
$86 $07 $29 decodes litterally as YY MM DD so 86-07-29 or 1986 July 29

$0006   YY year
$0007   MM month
$0008   DD day

$0009 hold hardware version

older software returns $C3

case 1: bits 7-6-5 as 0-1-1 indicates PK-232 good hardware
case 2: bits 7-6-5 as 1-0-0 indicates unknown UDC-232 make popup telling user to email me
case 3: bits 4-3-2-1-0 as 0-0-0-1-0 indicates PK-232 good hardware
case 4: bits 4-3-2-1-0 as 0-1-0-0-1 indicates HK-232 good hardware

unknown if the low bits in cases 1+2 or high bits in cases 3+4 are relevant or if only need to match the specified bits.

assume unused bits in $0009 are dont care for now

known fingerprints given in groups of 2 chars  representing the recieved HEX byte

## Following the text inside the * are the 4 bytes from $0006-$0009
The first 3 represent YY-MM-DD
The last one is the Product Type Code
##


*Unsupported* 86 09 15 C3

*unsupported* 87 03 04 62

*unsupported* 87 06 25 62

*unsupported* 88 02 23 62

*unsupported* 89 10 31 C2

*unsupported* 90 07 19 C2

*unsupported* 91 08 01 C2

*supported v7.0* 93 03 05 C2

*supported v7.0a* 93 12 01 C2

*supported v7.1* 95 09 13 C2

*supported v7.2* 98 08 10 C2

*PK-900* 93 03 01 E3, 93 03 05 E3, 95 09 15 E3, 96 03 07 E3

*DSP-2232* 93 12 01 A3

*unsupported HK-232* 87 06 25 69

*unsupported HK-232* 88 02 23 69

*unsupported HK-232* 89 10 31 69


Since 2026-12-24 each of AEA's modems has its own driver. Byte $0009 tells them apart: C2 is a PK-232, E3 a PK-900, A3 a DSP-2232. A PK-900 with "PK-232" picked, or the other way round, stops with a message that says which to pick. There is no driver for the DSP-2232 yet.

Two builds have the date 93 03 05: one with Pactor, and "05.MAR.93 N" without. The date can't tell them apart, so the driver also asks for PT200. See PK232_Pactor_Settings.md.

*in testing …* fingerprints: non-blocking notify (starred text + "  Bugs may be present"), then Connect continues. None is listed as that at the moment.

all other unknown fingerprints should cause a popup error with unknown and the 4 byte fingerprint and instructions to email it to KJ7RBS@gmail.com