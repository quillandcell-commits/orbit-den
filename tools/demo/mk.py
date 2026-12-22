#!/usr/bin/env python3
"""Build one original demo disc: python3 mk.py out.cue|out.iso "TITLE" PRODNO SCENE [DISC n/m]"""
import subprocess,sys,os,struct
out,title,prod,scene=sys.argv[1:5]; disc=sys.argv[5] if len(sys.argv)>5 else "1/1"
dn=int(disc.split('/')[0]) if disc!="1/1" else 0
b=os.path.abspath("build/"+prod+"_"+disc[0]); os.makedirs(b+"/cd",exist_ok=True)
cc=["sh-elf-gcc","-m2","-mb","-O2","-fno-builtin","-ffreestanding","-nostdlib","-w","-fcommon","-T","link.ld",f"-DSCENE={scene}",f'-DTITLE="{title.upper()}"',f"-DDISCNO={dn}","crt0.S","main.c","-o",b+"/a.elf","-lgcc"]
subprocess.check_call(cc); subprocess.check_call(["sh-elf-objcopy","-O","binary",b+"/a.elf",b+"/cd/0.BIN"])
binsz=os.path.getsize(b+"/cd/0.BIN")
# Our own boot header: plain identification fields + a 3-instruction jump at 0xE00. Contains no console
# vendor boot/security code, so it only starts through an emulator's built-in BIOS replacement.
ip=bytearray(0x8000)
def put(o,s,n): ip[o:o+n]=s.encode().ljust(n)[:n]
put(0,"SEGA SEGASATURN ",16); put(0x10,"QUILL AND CELL",16); put(0x20,prod,10); put(0x2A,"V1.000",6); put(0x30,"20261221",8); put(0x38,"CD-"+disc,8); put(0x40,"JTUE",10); put(0x50,"JA",16); put(0x60,title.upper(),112)
struct.pack_into(">I",ip,0xE0,0x1000); struct.pack_into(">I",ip,0xE8,0x06100000); struct.pack_into(">I",ip,0xEC,0x06080000); struct.pack_into(">I",ip,0xF0,0x06004000); struct.pack_into(">I",ip,0xF4,binsz)
ip[0xE00:0xE0C]=bytes.fromhex("D001402B00090009")+struct.pack(">I",0x06004000)
open(b+"/ip.bin","wb").write(ip)
iso=b+"/d.iso"
subprocess.check_call(["mkisofs","-quiet","-sysid","SATURN HOMEBREW","-volid",prod.replace("-","_"),"-G",b+"/ip.bin","-o",iso,b+"/cd"],stderr=subprocess.DEVNULL)
d=open(iso,"rb").read(); d+=b"\0"*(max(0,2048*600-len(d)))
if out.endswith(".iso"): open(out,"wb").write(d)
else:
    n=os.path.basename(out)[:-4]; open(out[:-4]+".bin","wb").write(b"".join(d[i:i+2048] for i in range(0,len(d),2048)))
    open(out,"w").write(f'FILE "{n}.bin" BINARY\n  TRACK 01 MODE1/2048\n    INDEX 01 00:00:00\n')
print(out,binsz)
