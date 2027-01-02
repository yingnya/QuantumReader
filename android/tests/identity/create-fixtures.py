"""Ephemeral, non-installable mock HAPs with independent generated EC keys.
No device IDs, owner certificates, or private keys are written."""
import io, zipfile, json, struct, hashlib, datetime, base64, sys
from pathlib import Path
from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives.serialization import pkcs7
from cryptography.x509.oid import NameOID
out=Path(sys.argv[1]);out.mkdir(parents=True,exist_ok=True)
def make_cert(key,issuer_key,issuer_cert,name,ca):
    subject=x509.Name([x509.NameAttribute(NameOID.COMMON_NAME,name)])
    now=datetime.datetime.now(datetime.timezone.utc)
    return (x509.CertificateBuilder().subject_name(subject)
      .issuer_name(issuer_cert.subject if issuer_cert else subject).public_key(key.public_key())
      .serial_number(x509.random_serial_number()).not_valid_before(now-datetime.timedelta(days=1))
      .not_valid_after(now+datetime.timedelta(days=2)).add_extension(x509.BasicConstraints(ca=ca,path_length=None),True)
      .sign(issuer_key or key,hashes.SHA256()))
ca_key=ec.generate_private_key(ec.SECP384R1());ca=make_cert(ca_key,None,None,'Fixture CA',True)
app_key=ec.generate_private_key(ec.SECP256R1());cert=make_cert(app_key,ca_key,ca,'Fixture Reader developer',False)
def cms(payload,cert,key,digest):
    builder=pkcs7.PKCS7SignatureBuilder().set_data(payload).add_signer(cert,key,digest)
    if cert != ca: builder=builder.add_certificate(ca)
    return builder.sign(serialization.Encoding.DER,[pkcs7.PKCS7Options.Binary,pkcs7.PKCS7Options.NoCapabilities])
def profile_content(app,cert_for_profile):
    return json.dumps({'bundle-info':{'bundle-name':app,'development-certificate':cert_for_profile.public_bytes(serialization.Encoding.PEM).decode()}}).encode()
def make_hap(app,config_app,cert_for_profile,version,alg_id,h,hobj,name,inner=None):
    z=io.BytesIO()
    with zipfile.ZipFile(z,'w',zipfile.ZIP_STORED) as a:
        a.writestr('config.json',json.dumps({'app':{'bundleName':config_app}})) if inner is None else a.writestr('entry-debug-signed.bin',inner)
    orig=z.getvalue();e=orig.rfind(b'PK\x05\x06');cd=struct.unpack_from('<I',orig,e+16)[0]
    profile=cms(profile_content(app,cert_for_profile),ca,ca_key,hashes.SHA256())
    chunks=[]
    for section in (orig[:cd],orig[cd:e],orig[e:]):
        for off in range(0,len(section),1048576):
            chunk=section[off:off+1048576]; chunks.append(h(b'\xa5'+struct.pack('<I',len(chunk))+chunk).digest())
    digest=h(b'\x5a'+struct.pack('<I',len(chunks))+b''.join(chunks)+profile).digest()
    sign=cms(struct.pack('<IIIII',version,1,len(digest)+8,alg_id,len(digest))+digest,cert,app_key,hobj)
    size=24+len(profile)+len(sign)+32
    block=struct.pack('<IIIIII',0x20000002,len(profile),24,0x20000000,len(sign),24+len(profile))+profile+sign+struct.pack('<IQ',2,size)+b'HAP Sig Block 42'+struct.pack('<I',2)
    tail=bytearray(orig[e:]);struct.pack_into('<I',tail,16,cd+size)
    (out/name).write_bytes(orig[:cd]+block+orig[cd:e]+tail)
    return orig[:cd]+block+orig[cd:e]+tail
app='com.quantstrato.reader';data=make_hap(app,app,cert,2,0x201,hashlib.sha256,hashes.SHA256(),'formal-sha256.hap')
make_hap(app,app,cert,2,0x202,hashlib.sha384,hashes.SHA384(),'formal-sha384.hap')
make_hap(app,app,cert,2,0x203,hashlib.sha512,hashes.SHA512(),'formal-sha512.hap')
make_hap(app,'com.invalid.other',cert,2,0x201,hashlib.sha256,hashes.SHA256(),'wrong-package.hap')
other_key=ec.generate_private_key(ec.SECP256R1());other=make_cert(other_key,ca_key,ca,'Other developer',False)
make_hap(app,app,other,2,0x201,hashlib.sha256,hashes.SHA256(),'wrong-profile-cert.hap')
bad=bytearray(data);bad[45]^=1;(out/'tampered.hap').write_bytes(bad)
expected=app+'_'+base64.b64encode(app_key.public_key().public_bytes(serialization.Encoding.X962,serialization.PublicFormat.UncompressedPoint)).decode()
(out/'expected.txt').write_text(expected)

# A Lite v1000 signed BIN: arbitrary, intentionally non-installable payload,
# signed table and provisioning CMS form the exact chunk-digested prefix.
inner_app='com.example.reader.7fixture'
def inner_bin(package, profile_app, profile_cert=cert, corrupt_digest=False):
    package=package.encode(); body=b'\xbe'+struct.pack('>I',len(package))+package+b'\x5a'*9300
    profile=cms(profile_content(profile_app,profile_cert),ca,ca_key,hashes.SHA256())
    po=len(body)+16; so=po+len(profile)
    prefix=body+struct.pack('>IIII',0x02000000|len(profile),po,0,so)+profile
    digest=hashlib.sha256(b''.join(hashlib.sha256(prefix[i:i+4096]).digest() for i in range(0,len(prefix),4096))).digest()
    if corrupt_digest:digest=bytes([digest[0]^1])+digest[1:]
    sign=cms(bytes.fromhex('31303030003000010088000600000020')+digest,cert,app_key,hashes.SHA256())
    return prefix+sign+b'hw signed app   1000'+struct.pack('>III',16+len(profile)+len(sign)+32,2,0)
def wrap_bin(body,name,entry='signed.bin',descriptor=False,extra_entry=False):
    class NonSeekable(io.BytesIO):
        def seekable(self):return False
        def seek(self,*args):raise io.UnsupportedOperation('seek')
    z=NonSeekable() if descriptor else io.BytesIO()
    with zipfile.ZipFile(z,'w',zipfile.ZIP_DEFLATED) as a:
        a.writestr(entry,body)
        if extra_entry:a.writestr('other.txt','fixture')
    (out/name).write_bytes(z.getvalue())
    return z.getvalue()
inner=inner_bin(inner_app,inner_app)
wrap_bin(inner,'inner-only.hap')
wrap_bin(inner,'inner-descriptor.hap',descriptor=True)
wrap_bin(inner,'inner-debug-name.hap',entry='entry-debug-signed.bin')
valid_dual=make_hap(inner_app,inner_app,cert,2,0x201,hashlib.sha256,hashes.SHA256(),'double-layer.hap',inner)
wrap_bin(inner_bin(inner_app,'com.example.other'),'inner-package-mismatch.hap')
wrap_bin(inner_bin(inner_app,inner_app,other),'inner-cert-mismatch.hap')
wrap_bin(inner_bin(inner_app,inner_app,corrupt_digest=True),'inner-signed-wrong-digest.hap')
mut=bytearray(inner);mut[5000]^=1;wrap_bin(mut,'inner-tampered-payload.hap')
mut=bytearray(inner);mut[-6]^=1;wrap_bin(mut,'inner-tampered-footer.hap')
wrap_bin(inner[:-100],'inner-truncated.hap')
wrap_bin(b'\xbe'+struct.pack('>I',len(inner_app))+inner_app.encode()+b'unsigned'*100,'inner-unsigned.hap')
wrap_bin(inner,'inner-extra-entry.hap',extra_entry=True)
# Damaged outer magic must not fall back to inner signer; malformed valid-looking
# outer with inner-only signed content must still reject.
mut=bytearray(valid_dual);e=mut.rfind(b'PK\x05\x06');cd=struct.unpack_from('<I',mut,e+16)[0];mut[cd-20]^=1;(out/'outer-magic-damaged.hap').write_bytes(mut)
mut=bytearray(valid_dual);mut[cd-28]^=1;(out/'outer-size-damaged.hap').write_bytes(mut)
mut=bytearray(valid_dual);mut[cd-40]^=1;(out/'outer-cms-damaged.hap').write_bytes(mut)
# Outer signature can be genuine while inner payload fails its independent digest.
mut=bytearray(inner);mut[5000]^=1;make_hap(inner_app,inner_app,cert,2,0x201,hashlib.sha256,hashes.SHA256(),'double-inner-tampered.hap',mut)
(out/'inner-expected.txt').write_text(inner_app+'_'+expected.split('_',1)[1])
