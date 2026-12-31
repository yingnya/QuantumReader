"""Pin official pre-UI-split link snapshot in final unsigned API6 BIN.
Usage: python tests/pin-original-link-bc.py <unsigned.bin> <original-link.bc> <output.bin>
This version's link sources are unchanged; no other BIN resource may differ.
"""
from pathlib import Path
import sys,hashlib
raw,old,out=map(Path,sys.argv[1:]);data=bytearray(raw.read_bytes());bc=old.read_bytes()
assert len(bc)==33208 and bc.startswith(b'JRRY')
assert hashlib.sha256(bc).hexdigest()=='58221beff206f5f07e99b4fb22540d0e93162bbb4a2932df8c77a32d6bcad1f3'
i=1
def field():
 global i
 n=int.from_bytes(data[i:i+4],'big');i+=4;x=bytes(data[i:i+n]);i+=n;return x
assert data[0]==0xbe and field()==b'com.quantstrato.textprobe'
hits=0
while i<len(data):
 name=field();d=field();l=int.from_bytes(data[i:i+8],'big');i+=8
 if d+b'/'+name==b'/assets/js/default/pages/link/index.bc':
  assert l==len(bc) and data[i:i+4]==b'JRRY'
  data[i:i+l]=bc;hits+=1
 i+=l
assert i==len(data) and hits==1
orig=raw.read_bytes()
# Equal-length patch only in its known resource, never change paths, config, manifest, other resources.
assert len(data)==len(orig)
out.write_bytes(data)
print('Pinned exact original link BC, SHA',hashlib.sha256(bc).hexdigest())
