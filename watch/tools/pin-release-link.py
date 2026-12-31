"""Reproduce the exact 1.0.46 independently compiled link snapshot in release."""
from pathlib import Path
import hashlib, shutil
root=Path(__file__).resolve().parent.parent
ref=root/'reproduce/original-link-source/entry/build/intermediates/js/debug/normal/lite/assets/js/default/pages/link/index.bc'
bc=ref.read_bytes()
assert len(bc)==33208 and bc.startswith(b'JRRY')
assert hashlib.sha256(bc).hexdigest()=='58221beff206f5f07e99b4fb22540d0e93162bbb4a2932df8c77a32d6bcad1f3'
dest=root/'entry/build/intermediates/js/release/normal/lite/assets/js/default/pages/link/index.bc'
assert len(dest.read_bytes())==len(bc)
raw=root/'entry/build/outputs/bin/release/entry-release-unsigned.bin'
data=bytearray(raw.read_bytes());i=1
def field():
 global i
 n=int.from_bytes(data[i:i+4],'big');i+=4;x=bytes(data[i:i+n]);i+=n;return x
assert data[0]==0xbe and field()==b'com.quantstrato.reader'
hits=0
while i<len(data):
 name=field();path=field();l=int.from_bytes(data[i:i+8],'big');i+=8
 if path+b'/'+name==b'/assets/js/default/pages/link/index.bc':
  assert l==len(bc) and data[i:i+4]==b'JRRY';data[i:i+l]=bc;hits+=1
 i+=l
assert hits==1 and i==len(data)
dest.write_bytes(bc);raw.write_bytes(data)
for p in [root/'entry/build/outputs/hap/release',root/'build/outputs/app/release']:
 if p.exists():shutil.rmtree(p)
print('Pinned original link BC. Re-run official packageReleaseHap packageReleaseApp, skipping JS generation and signature tasks.')
