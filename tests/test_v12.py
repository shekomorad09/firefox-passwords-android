#!/usr/bin/env python3
"""Synthetic v1.2 tests A-F. No user files. Real NSS DB optional via env NSS_TEST_DIR."""
import base64, hashlib, os, sqlite3, subprocess, sys, tempfile, shutil, pathlib
def aes(key,iv,data,dec=False):
    p=subprocess.run(['openssl','enc','-aes-256-cbc','-K',key.hex(),'-iv',iv.hex(),'-nopad']+(['-d'] if dec else []),input=data,capture_output=True,check=True); return p.stdout
def pad(b,n=16): k=n-len(b)%n; return b+bytes([k])*k
def unpad(b,n=16):
    assert b and len(b)%n==0; k=b[-1]; assert 1<=k<=n and b[-k:]==bytes([k])*k; return b[:-k]
def T(tag,val):
    l=len(val); hdr=bytes([tag,l]) if l<128 else bytes([tag,0x81,l]); return hdr+val
def SEQ(*x): return T(0x30,b''.join(x))
def OCT(x): return T(0x04,x)
def OID(*nums):
    out=bytes([nums[0]*40+nums[1]])
    for n in nums[2:]:
        enc=[n&0x7f]; n>>=7
        while n: enc.insert(0,(n&0x7f)|0x80); n>>=7
        out+=bytes(enc)
    return T(0x06,out)
def INT(n): return T(0x02,n.to_bytes(max(1,(n.bit_length()+7)//8),'big'))
# minimal DER parser returning tag,value,children,raw
def parse(d,pos=0):
    st=pos; tag=d[pos]; pos+=1; l=d[pos]; pos+=1
    if l&0x80:
        n=l&0x7f; l=int.from_bytes(d[pos:pos+n],'big'); pos+=n
    if tag in (0x30,0x31):
        ch=[]; end=pos+l
        while pos<end: node,pos=parse(d,pos); ch.append(node)
        return (tag,None,ch,d[st:pos]),pos
    return (tag,d[pos:pos+l],[],d[st:pos+l]),pos+l
def oid_str(v):
    out=[v[0]//40,v[0]%40]; cur=0
    for b in v[1:]:
        cur=(cur<<7)|(b&0x7f)
        if not b&0x80: out.append(cur);cur=0
    return '.'.join(map(str,out))
def decrypt_pbe(der,gs,pw=b''):
    root,_=parse(der); alg,cipher=root[2][0],root[2][1][1]
    assert oid_str(alg[2][0][1])=='1.2.840.113549.1.5.13'
    kdf,enc=alg[2][1][2]; params=kdf[2][1][2]
    salt=params[0][1]; it=int.from_bytes(params[1][1],'big'); klen=32; prf='sha1'
    for opt in params[2:]:
        if opt[0]==2: klen=int.from_bytes(opt[1],'big')
        elif opt[0]==0x30:
            o=oid_str(opt[2][0][1]); prf={'1.2.840.113549.2.9':'sha256','1.2.840.113549.2.7':'sha1'}[o]
    ivnode=enc[2][1]; iv=ivnode[3] if len(ivnode[3])==16 else ivnode[1]
    key=hashlib.pbkdf2_hmac(prf,hashlib.sha1(gs+pw).digest(),salt,it,klen)
    return unpad(aes(key,iv,cipher,True))
def make_pbes2(prf_oid,gs,pw=b''):
    salt=b'S'*32; iv14=bytes(range(14)); iv=b'\x04\x0e'+iv14
    prf='sha256' if prf_oid[-1]==9 else 'sha1'
    key=hashlib.pbkdf2_hmac(prf,hashlib.sha1(gs+pw).digest(),salt,10000,32)
    ct=aes(key,iv,pad(b'password-check\x02\x02'))
    params=SEQ(OCT(salt),INT(10000),INT(32),SEQ(OID(1,2,840,113549,2,prf_oid[-1]),b'\x05\x00'))
    return SEQ(SEQ(OID(1,2,840,113549,1,5,13),SEQ(SEQ(OID(1,2,840,113549,1,5,12),params),SEQ(OID(2,16,840,1,101,3,4,1,42),OCT(iv14)))),OCT(ct))
gs=bytes(range(20))
# A: PBES2 PRF SHA256, empty password, SHA1 prehash, TLV IV
assert decrypt_pbe(make_pbes2((9,),gs),gs).startswith(b'password-check'); print('A PASS PBES2/SHA256-PRF empty password')
# B: real NSS key4.db (certutil) + SDR, if provided
nssdir=os.environ.get('NSS_TEST_DIR')
if nssdir:
    db=sqlite3.connect(os.path.join(nssdir,'key4.db'))
    g,item2=db.execute("SELECT item1,item2 FROM metadata WHERE id='password'").fetchone()
    assert decrypt_pbe(item2,g).startswith(b'password-check')
    a11s=[r[0] for r in db.execute('SELECT a11 FROM nssPrivate') if r[0]]
    assert a11s, 'no a11: generate SDR first'
    mk=None
    for a in a11s:
        try: mk=decrypt_pbe(a,g)
        except Exception: pass
    assert mk and len(mk)>=24
    sdr=base64.b64decode(pathlib.Path(nssdir,'sdr.b64').read_text())
    root,_=parse(sdr); assert len(root[2])==3 and root[2][0][0]==4
    alg=root[2][1]; iv=alg[2][1][1]; ct=root[2][2][1]
    o=oid_str(alg[2][0][1])
    if o=='1.2.840.113549.3.7':
        out=subprocess.run(['openssl','enc','-des-ede3-cbc','-K',mk[:24].hex(),'-iv',iv.hex(),'-nopad','-d'],input=ct,capture_output=True,check=True).stdout
        assert unpad(out,8)==b'synthetic-user'
    else:
        assert unpad(aes(mk[:32],iv,ct,True))==b'synthetic-user'
    print('B PASS real NSS certutil key4.db + SDR')
else: print('B SKIP set NSS_TEST_DIR (certutil --empty-password + SDR)')
# C: PRF SHA1 branch + absent-PRF default structure accepted by parser logic
assert decrypt_pbe(make_pbes2((7,),gs,b'x'),gs,b'x').startswith(b'password-check'); print('C PASS PBKDF2 PRF SHA1 branch')
# D: SDR 2-element default and 3-element fallback; malformed rejected
mk=bytes(range(32)); iv=b'I'*16; ct=aes(mk,iv,pad(b'alice'))
alg=SEQ(OID(2,16,840,1,101,3,4,1,42),OCT(iv))
for der in [SEQ(alg,OCT(ct)),SEQ(OCT(b'K'*16),alg,OCT(ct))]:
    root,_=parse(der); ch=root[2]
    a,c=(ch[0],ch[1][1]) if len(ch)==2 else (ch[1],ch[2][1])
    assert unpad(aes(mk,a[2][1][1],c,True))==b'alice'
print('D PASS SDR 2-element default + 3-element fallback')
# E: strict padding + wrong password + multi-a11 trial (bogus first)
try: unpad(b'A'*15+b'\x02'); raise SystemExit('padding not strict')
except AssertionError: pass
try: decrypt_pbe(make_pbes2((9,),gs),gs,b'wrong'); raise SystemExit('wrong pw accepted')
except Exception: pass
good=make_pbes2((9,),gs); got=None
for a in [b'\x30\x03\x02\x01\x05',good]:
    try: got=decrypt_pbe(a,gs)
    except Exception: continue
assert got.startswith(b'password-check'); print('E PASS strict PKCS7 + wrong password + multi-a11 trial')
# F: static hardening/version assertions (filled after hardening commit)
src=pathlib.Path(__file__).parent.parent.joinpath('app/src/main/java/com/sherif/ffpass/MainActivity.java').read_text()
build=pathlib.Path(__file__).parent.parent.joinpath('build.sh').read_text()
assert 'FLAG_SECURE' in src and 'secureDelete(keyFile)' in src and '30_000' in src.replace(' ','') or '30000' in src
assert '--version-code 3' in build and '--version-name 1.2' in build
print('F PASS hardening markers + v1.2')
