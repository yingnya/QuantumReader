package com.quantstrato.linkdirect;

import android.util.Base64;
import java.io.*;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.cert.*;
import java.security.interfaces.ECPublicKey;
import java.util.*;
import java.util.zip.*;
import javax.security.auth.x500.X500Principal;
import org.json.JSONObject;

/** Extracts the application's actual EC signing key from a locally selected Lite Wearable HAP.
 * The outer application CMS is selected by block type (not the provisioning CMS), then its
 * SignerInfo issuer/serial is matched to a certificate and its signed attributes verified. */
final class HapIdentity {
    static final int LIMIT=48*1024*1024;
    final String app, fingerprint;
    private HapIdentity(String app,String fingerprint){this.app=app;this.fingerprint=fingerprint;}
    String tokenKey(String address){return "token_v2_"+fingerprint+"_"+address;}
    static HapIdentity manual(String text) throws Exception {
        text=text.trim(); int at=text.lastIndexOf('_');
        // Package names can themselves contain underscores; the final separator precedes Base64.
        if(at<1) throw invalid("格式需为 手表包名_签名公钥");
        String app=text.substring(0,at), enc=text.substring(at+1);
        checkApp(app);
        if(!enc.matches("[A-Za-z0-9+/]{87}=")) throw invalid("签名公钥格式错误");
        byte[] p=Base64.decode(enc,Base64.NO_WRAP);
        if(p.length!=65||p[0]!=4||!enc.equals(Base64.encodeToString(p,Base64.NO_WRAP))) throw invalid("需要65字节未压缩EC公钥");
        // Verify the point is actually on P-256, not merely a 65-byte string.
        BigInteger x=new BigInteger(1,Arrays.copyOfRange(p,1,33)), y=new BigInteger(1,Arrays.copyOfRange(p,33,65));
        BigInteger prime=new BigInteger("FFFFFFFF00000001000000000000000000000000FFFFFFFFFFFFFFFFFFFFFFFF",16);
        BigInteger b=new BigInteger("5AC635D8AA3A93E7B3EBBD55769886BC651D06B0CC53B0F63BCE3C3E27D2604B",16);
        if(x.compareTo(prime)>=0||y.compareTo(prime)>=0||!y.multiply(y).mod(prime).equals(x.pow(3).subtract(x.multiply(BigInteger.valueOf(3))).add(b).mod(prime))) throw invalid("签名公钥不在P-256曲线上");
        return new HapIdentity(app,text);
    }
    static HapIdentity read(InputStream in) throws Exception {
        byte[] b=readBounded(in,LIMIT);
        int e=-1;
        for(int i=b.length-22;i>=Math.max(0,b.length-65557);i--) if(le32(b,i)==0x06054b50&&i+22+le16(b,i+20)==b.length){e=i;break;}
        if(e<0)throw invalid("不是有效HAP ZIP");
        int cd=le32(b,e+16);
        if(cd<32||cd>e||!ascii(b,cd-20,"HAP Sig Block 42")&&!ascii(b,cd-20,"HAP Sig Block 58"))throw invalid("HAP没有可识别的应用签名；请先签名");
        int count=le32(b,cd-32), len=le32(b,cd-28);
        if(le32(b,cd-24)!=0||count<1||count>32||len<32+count*12||len>cd)throw invalid("应用签名块损坏");
        int start=cd-len;
        byte[] sign=null,profile=null; List<byte[]> optional=new ArrayList<>();
        for(int i=0;i<count;i++){
            int h=start+i*12,type=le32(b,h),size=le32(b,h+4),off=le32(b,h+8);
            if(size<=0||off<count*12||off>len-32||size>len-32-off)throw invalid("签名块长度错误");
            if(type==0x20000000){if(sign!=null)throw invalid("重复应用签名");sign=Arrays.copyOfRange(b,start+off,start+off+size);}
            if(type!=0x20000000)optional.add(Arrays.copyOfRange(b,start+off,start+off+size));
            if(type==0x20000002){if(profile!=null)throw invalid("重复签名Profile");profile=Arrays.copyOfRange(b,start+off,start+off+size);}
        }
        if(sign==null||profile==null)throw invalid("未找到应用签名或Profile");
        Cms sig=Cms.read(sign), prof=Cms.read(profile);
        verifyOuterDigest(b,start,cd,e,optional,sig.content);
        JSONObject bundle=new JSONObject(new String(prof.content,StandardCharsets.UTF_8)).getJSONObject("bundle-info");
        String app=bundle.getString("bundle-name");checkApp(app);
        String s=bundle.optString("development-certificate",bundle.optString("distribution-certificate",""));
        if(s.isEmpty())throw invalid("Profile缺少应用证书");
        X509Certificate profileCert=certificate(s.getBytes(StandardCharsets.UTF_8));
        if(!Arrays.equals(profileCert.getEncoded(),sig.cert.getEncoded()))throw invalid("应用签名证书与Profile不一致");
        String packageFromFile=null;
        try(ZipInputStream z=new ZipInputStream(new ByteArrayInputStream(b))){
            int entries=0, skipped=0;
            for(ZipEntry item;(item=z.getNextEntry())!=null;){
                if(++entries>4096)throw invalid("HAP条目过多");
                String n=item.getName();
                if(n.equals("config.json")){
                    if(packageFromFile!=null)throw invalid("HAP包含重复应用配置");
                    JSONObject config=new JSONObject(new String(readBounded(z,1024*1024),StandardCharsets.UTF_8));
                    packageFromFile=config.getJSONObject("app").getString("bundleName");
                }else if(n.equals("entry-debug-signed.bin")||n.equals("entry-release-signed.bin")||n.equals("entry-signed.bin")){
                    if(packageFromFile!=null)throw invalid("HAP含多个应用配置");
                    byte[] inner=readBounded(z,LIMIT);
                    if(inner.length<37)throw invalid("无效Lite Wearable BIN");
                    int nlen=be32(inner,1);
                    if(inner[0]!=(byte)0xbe||nlen<1||nlen>128||inner.length<5+nlen+32)throw invalid("无效Lite Wearable BIN");
                    packageFromFile=new String(inner,5,nlen,StandardCharsets.UTF_8);
                    // Signed Lite BIN: footer block length includes the footer. Two 8-byte heads
                    // at its start reference provisioning and signing CMS by absolute offsets.
                    int f=inner.length-32;
                    if(!ascii(inner,f,"hw signed app   1000"))throw invalid("BIN没有内层应用签名");
                    int blen=be32(inner,f+20),nblocks=be32(inner,f+24);
                    int first=inner.length-blen;
                    if(nblocks!=2||first<5+nlen||first+16>f)throw invalid("BIN签名块损坏");
                    int po=be32(inner,first+4),so=be32(inner,first+12);
                    if(po!=first+16||so<=po||so>=f)throw invalid("BIN签名偏移错误");
                    Cms innerProfile=Cms.read(Arrays.copyOfRange(inner,po,so));
                    Cms innerSign=Cms.read(Arrays.copyOfRange(inner,so,f));
                    if(!Arrays.equals(innerSign.cert.getEncoded(),sig.cert.getEncoded())||!Arrays.equals(innerProfile.content,prof.content))throw invalid("HAP内外签名身份不一致");
                } else {
                    byte[] scratch=new byte[8192];int nread;
                    while((nread=z.read(scratch))!=-1){if(nread>LIMIT-skipped)throw invalid("HAP解压数据过大");skipped+=nread;}
                }
            }
        }
        if(!app.equals(packageFromFile))throw invalid("HAP中应用包名与签名Profile不一致");
        if(!(sig.cert.getPublicKey() instanceof ECPublicKey))throw invalid("仅支持EC应用签名证书");
        ECPublicKey ec=(ECPublicKey)sig.cert.getPublicKey();
        if(ec.getParams().getCurve().getField().getFieldSize()!=256)throw invalid("应用证书不是P-256签名公钥");
        byte[] p=new byte[65];p[0]=4;point(ec.getW().getAffineX(),p,1);point(ec.getW().getAffineY(),p,33);
        return manual(app+"_"+Base64.encodeToString(p,Base64.NO_WRAP));
    }
    // Huawei HAP v2 signs chunked ZIP data before the signing block, central directory,
    // normalized EOCD, and all non-signature block payloads. Verify the actual archive too.
    private static void verifyOuterDigest(byte[] b,int start,int cd,int e,List<byte[]> optional,byte[] signed)throws Exception{
        if(signed.length<20||le32(signed,0)!=2||le32(signed,4)!=1)
            throw invalid("暂不支持此HAP签名摘要格式，请手动输入公开指纹");
        int id=le32(signed,12),len=le32(signed,16);
        String alg=id==0x201&&len==32?"SHA-256":id==0x202&&len==48?"SHA-384":id==0x203&&len==64?"SHA-512":null;
        if(alg==null||signed.length!=20+len||le32(signed,8)!=len+8)
            throw invalid("暂不支持此HAP签名摘要算法，请手动输入公开指纹");
        byte[] tail=Arrays.copyOfRange(b,e,b.length);putLe32(tail,16,start);
        int unit=1024*1024;
        int n=(start+unit-1)/unit+(e-cd+unit-1)/unit+(tail.length+unit-1)/unit;
        MessageDigest total=MessageDigest.getInstance(alg);
        byte[] head=new byte[5];head[0]=0x5a;putLe32(head,1,n);total.update(head);
        chunks(total,b,0,start);chunks(total,b,cd,e);chunks(total,tail,0,tail.length);
        for(byte[] value:optional)total.update(value);
        if(!MessageDigest.isEqual(total.digest(),Arrays.copyOfRange(signed,20,signed.length)))throw invalid("HAP文件摘要不匹配，文件可能损坏");
    }
    private static void chunks(MessageDigest total,byte[] b,int from,int end)throws Exception{
        for(int p=from;p<end;){int n=Math.min(1024*1024,end-p);byte[] h=new byte[5];h[0]=(byte)0xa5;putLe32(h,1,n);
            MessageDigest chunk=MessageDigest.getInstance(total.getAlgorithm());chunk.update(h);chunk.update(b,p,n);total.update(chunk.digest());p+=n;}
    }
    private static void putLe32(byte[] b,int i,int v){for(int j=0;j<4;j++)b[i+j]=(byte)(v>>>(8*j));}
    private static void point(BigInteger n,byte[] p,int off)throws Exception{byte[] b=n.toByteArray();if(b.length>33)throw invalid("EC坐标过长");int len=Math.min(32,b.length);System.arraycopy(b,b.length-len,p,off+32-len,len);}
    private static void checkApp(String a)throws Exception{if(a.length()>128||!a.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+"))throw invalid("手表应用包名无效");}
    private static IOException invalid(String s){return new IOException(s);}
    private static boolean ascii(byte[] b,int off,String s){if(off<0||off+s.length()>b.length)return false;for(int i=0;i<s.length();i++)if(b[off+i]!=(byte)s.charAt(i))return false;return true;}
    private static int le16(byte[] b,int i){return (b[i]&255)|((b[i+1]&255)<<8);}
    private static int le32(byte[] b,int i){return le16(b,i)|(le16(b,i+2)<<16);}
    private static int be32(byte[] b,int i){return (b[i]&255)<<24|(b[i+1]&255)<<16|(b[i+2]&255)<<8|b[i+3]&255;}
    private static byte[] readBounded(InputStream in,int limit)throws IOException{ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){if(n>limit-out.size())throw invalid("文件超过安全大小限制");out.write(buf,0,n);}return out.toByteArray();}
    private static X509Certificate certificate(byte[] b)throws Exception{return (X509Certificate)CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(b));}

    /** Minimal definite-length DER reader; never searches arbitrary byte sequences for certificates. */
    private static final class Der {
        final byte[] b;final int tag,start,p,end;
        Der(byte[] b,int start,int limit)throws IOException{
            this.b=b;this.start=start;if(start<0||start+2>limit)throw invalid("签名DER截断");
            tag=b[start]&255;int i=start+1,n=b[i++]&255;
            if(n>=128){int k=n&127;if(k<1||k>3||i+k>limit)throw invalid("签名DER长度不支持");n=0;for(int j=0;j<k;j++)n=(n<<8)|(b[i++]&255);}
            p=i;if(n<0||n>limit-p)throw invalid("签名DER长度错误");end=p+n;
        }
        List<Der> children()throws IOException{List<Der> a=new ArrayList<>();for(int i=p;i<end;){if(a.size()>=256)throw invalid("签名DER条目过多");Der d=new Der(b,i,end);a.add(d);i=d.end;}return a;}
        byte[] all(){return Arrays.copyOfRange(b,start,end);}
        byte[] value(){return Arrays.copyOfRange(b,p,end);}
        String oid(){StringBuilder s=new StringBuilder();for(byte x:value())s.append(String.format(Locale.ROOT,"%02x",x&255));return s.toString();}
    }
    private static final class Cms {
        final X509Certificate cert;final byte[] content;
        Cms(X509Certificate cert,byte[] content){this.cert=cert;this.content=content;}
        static Cms read(byte[] data)throws Exception{
            Der root=new Der(data,0,data.length);if(root.end!=data.length||root.tag!=48)throw invalid("签名CMS格式错误");
            List<Der> ci=root.children();
            if(ci.size()!=2||!ci.get(0).oid().equals("2a864886f70d010702"))throw invalid("不是SignedData");
            List<Der> sd=ci.get(1).children().get(0).children();
            List<Der> enc=sd.get(2).children();
            if(enc.size()!=2)throw invalid("签名缺少内容");
            Der content=enc.get(1).children().get(0);if(content.tag!=4)throw invalid("签名内容格式不支持");
            Der certs=null;
            for(Der d:sd)if(d.tag==0xa0){certs=d;break;}
            if(certs==null||sd.get(sd.size()-1).tag!=49)throw invalid("签名缺少证书");
            List<Der> signers=sd.get(sd.size()-1).children();if(signers.size()!=1)throw invalid("不支持多个签名者");
            List<Der> si=signers.get(0).children();if(si.size()<6||si.get(1).tag!=48||si.get(3).tag!=0xa0)throw invalid("签名者格式不支持");
            List<Der> sid=si.get(1).children();
            X500Principal issuer=new X500Principal(sid.get(0).all());BigInteger serial=new BigInteger(sid.get(1).value());
            X509Certificate leaf=null;
            for(Der c:certs.children()){
                if(c.tag!=48)continue;
                X509Certificate candidate=certificate(c.all());
                if(candidate.getSerialNumber().equals(serial)&&candidate.getIssuerX500Principal().equals(issuer)){if(leaf!=null&&!Arrays.equals(leaf.getEncoded(),candidate.getEncoded()))throw invalid("签名者证书不唯一");leaf=candidate;}
            }
            if(leaf==null)throw invalid("找不到实际应用签名者");
            String digest=si.get(2).children().get(0).oid();
            String alg=digest.equals("608648016503040201")?"SHA-256":digest.equals("608648016503040202")?"SHA-384":digest.equals("608648016503040203")?"SHA-512":null;
            if(alg==null)throw invalid("不支持的签名摘要");
            byte[] expected=null;
            for(Der a:si.get(3).children()){
                List<Der> fields=a.children();if(fields.get(0).oid().equals("2a864886f70d010904"))expected=fields.get(1).children().get(0).value();
            }
            if(expected==null||!MessageDigest.isEqual(expected,MessageDigest.getInstance(alg).digest(content.value())))throw invalid("CMS签名摘要不匹配");
            String keyAlg=leaf.getPublicKey().getAlgorithm();
            Signature verify=Signature.getInstance(alg.replace("-","")+"with"+(keyAlg.equalsIgnoreCase("EC")?"ECDSA":"RSA"));
            verify.initVerify(leaf);byte[] attrs=si.get(3).all();attrs[0]=0x31;verify.update(attrs);
            if(!verify.verify(si.get(5).value()))throw invalid("CMS签名验证失败");
            return new Cms(leaf,content.value());
        }
    }
}
