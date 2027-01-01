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
def make_hap(app,config_app,cert_for_profile,version,alg_id,h,hobj,name):
    z=io.BytesIO()
    with zipfile.ZipFile(z,'w',zipfile.ZIP_STORED) as a:
        a.writestr('config.json',json.dumps({'app':{'bundleName':config_app}}))
    orig=z.getvalue();e=orig.rfind(b'PK\x05\x06');cd=struct.unpack_from('<I',orig,e+16)[0]
    profile=cms(json.dumps({'bundle-info':{'bundle-name':app,'development-certificate':cert_for_profile.public_bytes(serialization.Encoding.PEM).decode()}}).encode(),ca,ca_key,hashes.SHA256())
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
