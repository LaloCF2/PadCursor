#!/usr/bin/env python3
"""
Esculpe los controles de PadCursor y los guarda como mallas livianas.

Son diseños propios: cada familia conserva el acomodo de sus botones, sin logos ni piezas copiadas. Cada pieza es una
función de distancia; se convierte en triángulos, se simplifica y lleva horneada su sombra de contacto.

    python3 esculpir.py <carpeta de salida> [familia...]
"""
import sys, struct, numpy as np
from scipy import ndimage as nd, sparse as sp
from scipy.sparse.linalg import spsolve
from skimage.measure import marching_cubes
import fast_simplification as fs

W, H = 400, 290; CX = 200.0; CY = 140.0; SCALE = 180.0
# Qué pieza es cada una. El mismo orden que PadModel.Part en la app.
PARTS = ['front','back','grip','lb','rb','lt','rt','l3','r3','a','b','x','y','cross','up','down','left','right','select','start','mode','share','pad','light','hole','board','motorl','motorr','battery','metal','trim','chips']
# De qué se pinta: frente, atrás, agarres, botones, joysticks, gatillos, negro, metal, tarjeta, luz
MAT = dict(front=0,back=1,grip=2,lb=5,rb=5,lt=5,rt=5,l3=4,r3=4,a=3,b=3,x=3,y=3,cross=4,up=4,down=4,left=4,right=4,select=3,start=3,mode=9,share=3,pad=10,light=9,hole=6,board=8,motorl=7,motorr=7,battery=6,metal=7,trim=11,chips=6)

def bez(pts, n=24):
    """Contorno de media silueta: lista de (x, y) por los que pasa una curva suave."""
    p = np.array(pts, float); out = []
    for i in range(len(p) - 1):
        a = p[max(i-1,0)]; b = p[i]; c = p[i+1]; d = p[min(i+2,len(p)-1)]
        t = np.linspace(0, 1, n, endpoint=False)[:,None]
        out.append(0.5*((2*b)+(-a+c)*t+(2*a-5*b+4*c-d)*t**2+(-a+3*b-3*c+d)*t**3))
    out.append(p[-1:]); return np.concatenate(out)
def polysd(px, py, poly):
    """Distancia con signo a un polígono (negativa adentro)."""
    d = np.full(px.shape, 1e9); s = np.ones(px.shape); n = len(poly)
    for i in range(n):
        ax, ay = poly[i]; bx, by = poly[i-1]; ex, ey = bx-ax, by-ay; wx, wy = px-ax, py-ay
        t = np.clip((wx*ex+wy*ey)/(ex*ex+ey*ey+1e-9), 0, 1); d = np.minimum(d, (wx-ex*t)**2+(wy-ey*t)**2)
        c1 = py >= ay; c2 = py < by; c3 = ex*wy > ey*wx; s = np.where((c1&c2&c3)|(~c1&~c2&~c3), -s, s)
    return s*np.sqrt(d)
def smin(a, b, k): h = np.clip(0.5+0.5*(b-a)/k, 0, 1); return b+(a-b)*h-k*h*(1-h)
def smax(a, b, k): return -smin(-a, -b, k)
def step(a, b, x): t = np.clip((x-a)/(b-a), 0, 1); return t*t*(3-2*t)
def rbox(x, y, hx, hy, r): qx = np.abs(x)-hx+r; qy = np.abs(y)-hy+r; return np.hypot(np.maximum(qx,0),np.maximum(qy,0))+np.minimum(np.maximum(qx,qy),0)-r
def ext(d2, z, h, r=0.0): a = d2+r; b = np.abs(z)-h+r; return np.hypot(np.maximum(a,0),np.maximum(b,0))+np.minimum(np.maximum(a,b),0)-r

INNER=('board','chips','motorl','motorr','battery')
class Body:
    """Carcasa inflada desde una silueta: gruesa en medio, redonda en las orillas y con los agarres caídos hacia atrás."""
    def __init__(s, half, hf, hb, droop, soft=15.0, lift=None):
        h = bez(half); full = np.concatenate([h, np.stack([2*CX-h[::-1,0], h[::-1,1]],1)]); s.poly = full
        gy, gx = np.mgrid[0:H, 0:W].astype(float); pts = full[::3]; sd = polysd(gx, gy, pts); inside = sd < 0
        idx = -np.ones((H,W),int); idx[inside] = np.arange(inside.sum()); n = inside.sum(); k = 1/soft**2
        yy, xx = np.nonzero(inside); rows=[np.arange(n)]; cols=[np.arange(n)]; vals=[np.full(n,-(4+k))]
        for dy,dx in ((1,0),(-1,0),(0,1),(0,-1)):
            j = idx[yy+dy, xx+dx]; ok = j>=0; rows.append(np.nonzero(ok)[0]); cols.append(j[ok]); vals.append(np.ones(ok.sum()))
        A = sp.csr_matrix((np.concatenate(vals),(np.concatenate(rows),np.concatenate(cols))),shape=(n,n)); phi = np.zeros((H,W)); phi[inside] = spsolve(A, np.full(n,-k)); phi[~inside] = -sd[~inside]/soft
        s.phi = nd.gaussian_filter(phi, 1.0); s.sd = sd; s.hf, s.hb, s.droop = hf, hb, droop
    def at(s, m, x, y): return nd.map_coordinates(m, [np.clip(y,0,H-1), np.clip(x,0,W-1)], order=1, mode='nearest')
    def sheets(s, x, y):
        zc = s.droop(x, y); return zc, s.hf(x, y), s.hb(x, y)
    def sdf(s, x, y, z):
        u = 1-s.at(s.phi, x, y); zc, hf, hb = s.sheets(x, y); w = z-zc; h = np.where(w>0, hf, hb); u = np.maximum(u,0)
        return (np.sqrt(u*u+(w/h)**2)-1)*np.minimum(h, 30)
    def top(s, x, y):
        """Altura del frente en un punto."""
        x = np.asarray(x,float); y = np.asarray(y,float); u = np.clip(1-s.at(s.phi, np.atleast_1d(x), np.atleast_1d(y)),0,1); zc,hf,hb = s.sheets(np.atleast_1d(x),np.atleast_1d(y)); return zc+hf*np.sqrt(1-u*u)
    def norm(s, x, y):
        e=2.0; z=lambda a,b: s.top(a,b)[0]; n=np.array([-(z(x+e,y)-z(x-e,y))/(2*e), -(z(x,y+e)-z(x,y-e))/(2*e), 1.0]); return n/np.linalg.norm(n)

def refine(v, t, far):
    """Parte las orillas más largas que `far`: los triángulos alargados hacen rayas en la sombra."""
    for _ in range(3):
        e=np.sort(np.concatenate([t[:,[0,1]],t[:,[1,2]],t[:,[2,0]]]),1); u,inv=np.unique(e,axis=0,return_inverse=True); inv=inv.ravel(); L=np.linalg.norm(v[u[:,0]]-v[u[:,1]],axis=1); big=L>far
        if not big.any(): break
        mid=-np.ones(len(u),int); mid[big]=len(v)+np.arange(big.sum()); v=np.concatenate([v,(v[u[big,0]]+v[u[big,1]])/2]); m=mid[inv].reshape(3,-1).T; n=(m>=0).sum(1); out=[t[n==0]]
        k=n==3; a,b,c=t[k].T; x,y,z=m[k].T; out+=[np.stack(q,1) for q in ((a,x,z),(x,b,y),(z,y,c),(x,y,z))]
        for i in range(3):
            j,l=(i+1)%3,(i+2)%3; A,B,C=t[:,i],t[:,j],t[:,l]; x,y,z=m[:,i],m[:,j],m[:,l]
            k=(n==1)&(x>=0); out+=[np.stack((A[k],x[k],C[k]),1),np.stack((x[k],B[k],C[k]),1)]
            k=(n==2)&(z<0); out+=[np.stack((x[k],B[k],y[k]),1),np.stack((A[k],x[k],y[k]),1),np.stack((A[k],y[k],C[k]),1)]
        t=np.concatenate(out)
    return v,t
class Sculpt:
    def __init__(s, name): s.name=name; s.fields={}; s.meshes=[]; s.spots={}
    def mesh(s, part, f, lo, hi, st, tris, pivot=(CX,CY,0), keep=None, blur=0.0, split=None):
        """Convierte una función de distancia en triángulos dentro de una caja."""
        ax=[np.arange(lo[i],hi[i]+st,st) for i in range(3)]; X,Y,Z=np.meshgrid(*ax,indexing='ij'); F=f(X,Y,Z).astype(np.float32)
        if blur: F=nd.gaussian_filter(F,blur)
        if F.min()>0 or F.max()<0: print('  vacía',part); return
        v,t,_,_=marching_cubes(F,0.0,spacing=(st,)*3); v=v+np.array(lo)
        if len(t)>tris: v,t=fs.simplify(v.astype(np.float32),t.astype(np.int32),target_count=tris,agg=6)
        v=np.asarray(v,float); t=np.asarray(t)
        if split is not None: v,t=refine(v,t,7.5)
        g=lambda p: nd.map_coordinates(F,[(p[:,i]-lo[i])/st for i in range(3)],order=1,mode='nearest')
        e=st*0.9; n=np.stack([g(v+np.eye(3)[i]*e)-g(v-np.eye(3)[i]*e) for i in range(3)],1); ln=np.linalg.norm(n,axis=1,keepdims=True)+1e-9; n/=ln
        v=v-n*np.clip(g(v)[:,None]*2*e/ln,-0.8,0.8)   # de vuelta a la superficie
        # Que las caras miren hacia afuera.
        fn=np.cross(v[t[:,1]]-v[t[:,0]],v[t[:,2]]-v[t[:,0]]); flip=(fn*n[t].mean(1)).sum(1)<0
        if flip.mean()>0.5: t=t[:,::-1]
        t=np.asarray(t)
        if split is None: s.meshes.append([part,v,n,t,np.array(pivot,float)]); return
        # Se reparte ya simplificada: así las piezas comparten orilla y no quedan rendijas entre ellas.
        c=v[t].mean(1); free=np.ones(len(t),bool)
        for nm,kp,pv in split:
            k=free&kp(c[:,0],c[:,1],c[:,2]); free&=~k; u=np.unique(t[k]); m=-np.ones(len(v),int); m[u]=np.arange(len(u)); s.meshes.append([nm,v[u],n[u],m[t[k]],np.array(pv,float)])
    def bake(s, scene, inner):
        """Sombra de contacto: qué tan tapado está cada vértice por lo que tiene enfrente."""
        for m in s.meshes:
            v,n=m[1],m[2]; ao=np.zeros(len(v)); w=0
            for d in (1.5,3.5,7.0,13.0,22.0):
                q=v+n*d; f=(inner if m[0] in INNER else scene)(q[:,0],q[:,1],q[:,2]); k=1/(1+d*0.12); ao+=np.clip((d-f)/d,0,1)*k; w+=k
            m.append(np.clip(1-ao/w*0.95,0.06,1))
    def save(s, path):
        """PAD1, piezas, y por pieza: id, material, pivote, vértices (posición int16, normal int8, sombra) e índices."""
        b=bytearray(b'PAD1'+struct.pack('<HH',len(s.meshes),len(s.spots))); nt=0
        for part,v,n,t,pv,ao in s.meshes:
            q=np.stack([(v[:,0]-CX)/SCALE,-(v[:,1]-CY)/SCALE,v[:,2]/SCALE],1); nn=n*np.array([1,-1,1]); t=t[:,::-1]
            P=((pv-np.array([CX,CY,0]))/SCALE)*np.array([1,-1,1]); b+=struct.pack('<BBHfffI',PARTS.index(part),MAT[part],len(v),*P,t.size); assert len(v)<65536
            rec=np.zeros(len(v),dtype=[('p','<i2',3),('a','<i2'),('n','i1',4)]); rec['p']=np.clip(np.round(q*20000),-32767,32767); rec['a']=np.round(ao*32767); rec['n'][:,:3]=np.round(nn*127); b+=rec.tobytes()+t.astype('<u2').tobytes(); nt+=len(t)
            while len(b)%4: b+=b'\0'
        for k,(x,y,z,r,nn) in s.spots.items(): b+=struct.pack('<Bxxxfffffff',PARTS.index(k),(x-CX)/SCALE,-(y-CY)/SCALE,z/SCALE,r/SCALE,nn[0],-nn[1],nn[2])
        open(path,'wb').write(b); print(s.name,len(b)//1024,'KB',nt,'triángulos')

# ---------------------------------------------------------------- Las familias
def lathe(prof, ridges=0, amp=0.0):
    p=[(a,b) for a,b in prof]
    def f(r, z, th=None):
        if ridges and th is not None: r = r - amp*np.cos(th*ridges)*step(9,11,z)*step(17,18.5,r)
        return polysd(r, z, p)
    return f
CAP = lathe([(-3,-4),(7.5,-4),(8.5,4),(13,7.5),(18.6,9),(19.8,11.5),(19.4,15),(17.6,16.6),(15.2,15.4),(8,13.2),(-3,12.6)], 44, 0.35)

def family(name):
    S=Sculpt(name); ps=name in('ps3','ps4','ps5','stadia')
    sides=lambda v: [(CX-v,-1),(CX+v,1)]
    # --- Silueta y grosores
    if name=='xbox':
        half=[(200,57),(168,55.5),(140,50),(112,52),(86,64),(64,94),(46,138),(32,186),(27,228),(40,254),(64,254),(84,234),(102,213),(124,199),(160,191.5),(200,190)]
        hf=lambda x,y: 29+5*np.exp(-((y-120)/60)**2); hb=lambda x,y: 37+9*np.exp(-(((x-CX)/70)**2+((y-118)/55)**2)); droop=lambda x,y: -34*np.clip((y-120)/130,0,1.3)**1.7-5
    elif name=='switch':
        half=[(200,58),(160,56),(126,52),(98,56),(70,70),(50,100),(38,145),(30,190),(34,232),(52,252),(74,246),(92,226),(110,208),(140,199),(200,197)]
        hf=lambda x,y: 28+0*x; hb=lambda x,y: 40+0*x; droop=lambda x,y: -26*np.clip((y-120)/130,0,1.3)**1.7-4
    elif name=='ps3':
        half=[(200,62),(160,62),(138,58),(120,52),(96,52),(70,62),(52,88),(40,140),(28,196),(27,236),(44,256),(66,248),(82,222),(100,204),(120,201),(150,203),(176,190),(200,188)]
        hf=lambda x,y: 23+0*x; hb=lambda x,y: 27+10*step(95,140,np.abs(x-CX)); droop=lambda x,y: -22*np.clip((y-120)/130,0,1.3)**1.6-3
    elif name=='ps5':
        half=[(200,54),(150,54),(126,50),(100,50),(72,62),(52,92),(38,142),(26,196),(26,238),(42,260),(64,256),(82,236),(98,216),(118,207),(150,205),(200,204)]
        hf=lambda x,y: 27+3*np.exp(-((y-110)/60)**2); hb=lambda x,y: 40+4*step(80,130,np.abs(x-CX)); droop=lambda x,y: -32*np.clip((y-120)/130,0,1.3)**1.7-4
    elif name=='stadia':
        half=[(200,58),(150,57),(116,54),(88,62),(64,88),(46,136),(34,186),(32,224),(46,246),(70,244),(90,224),(110,209),(140,204),(200,203)]
        hf=lambda x,y: 27+0*x; hb=lambda x,y: 37+0*x; droop=lambda x,y: -26*np.clip((y-120)/130,0,1.3)**1.7-4
    else: # ps4
        half=[(200,56),(150,56),(128,52),(104,50),(76,60),(54,90),(40,140),(28,194),(27,236),(44,257),(66,251),(82,228),(98,209),(118,203),(150,203),(200,202)]
        hf=lambda x,y: 25+2*np.exp(-((y-110)/60)**2); hb=lambda x,y: 35+4*step(80,130,np.abs(x-CX)); droop=lambda x,y: -26*np.clip((y-120)/130,0,1.3)**1.7-3
    B=Body(half,hf,hb,droop,{'xbox':16,'ps3':13}.get(name,15)); zt=lambda x,y: float(B.top(x,y)[0])
    # --- Dónde va cada cosa
    if ps: L3=(148,167); R3=(252,167); D=(97,112); F=(303,112); K=25
    elif name=='switch': L3=(104,110); R3=(246,157); D=(154,157); F=(296,110); K=23.5
    else: L3=(106,111); R3=(248,159); D=(152,159); F=(294,111); K=24
    pad=None
    if name=='ps4': pad=(200,91,49,31,8)
    if name=='ps5': pad=(200,90,55,33,11)
    plate=lambda x,y: 0*x+999.0
    # --- Zonas de la carcasa: s<0 es agarre
    if name=='xbox': grip=lambda x,y,z: (np.hypot((np.abs(x-CX)-176)/1.0,(y-214)/1.55)-62)+np.maximum(0,z-8)*1.1
    elif name=='switch': grip=lambda x,y,z: np.hypot((np.abs(x-CX)-170),(y-212)/1.5)-58
    elif name=='ps5': grip=lambda x,y,z: -(np.abs(x-CX)-(47+0.0035*np.maximum(0,150-y)**2*0.55+np.maximum(0,y-118)*0.42))*-1.0
    elif name=='stadia': grip=lambda x,y,z: (y-176)*0-999.0*-1
    else: grip=lambda x,y,z: np.hypot((np.abs(x-CX)-170),(y-226)/1.7)-46
    if name=='ps5':
        # Dos tonos: en medio una pieza oscura que baja entre los joysticks.
        def grip(x,y,z): a=np.abs(x-CX); edge=62+18*step(70,140,y)+34*step(140,205,y)-10*step(40,70,y)*0; return np.where(y<126, 8+(126-y)*0.9, 0)*0+ (a-edge*step(118,150,y)-(1-step(118,150,y))*0)+np.maximum(0,130-y)*1.2
    seam=lambda x,y,z: z-(B.sheets(x,y)[0]-3)
    bump=(44 if ps else 46); by=(64 if ps else 69); bw=(128 if not ps else 124)
    def bumper(x,y,z):
        a=np.abs(x-CX); zc=B.sheets(x,y)[0]; lo,hi=((-19,24) if not ps else (-13,15)); inner=(bump if not ps else 72); yb=by+ (0.16*(a-46) if not ps else 0.16*(a-72)) + 0.0022*np.maximum(0,a-90)**2*2
        return smax(smax(y-yb, inner-a+ (0 if not ps else 0), 3), np.maximum(z-zc-hi, lo-(z-zc)), 4)
    f0=lambda x,y,z: B.sdf(x,y,z)
    wells=[L3,R3]; fb=[(F[0],F[1]+K),(F[0]+K,F[1]),(F[0]-K,F[1]),(F[0],F[1]-K)]; br=12.6 if name!='ps3' else 11.8
    small={}
    if ps:
        if name=='stadia': small={'select':(168,96,5.2,5.2),'start':(232,96,5.2,5.2),'share':(168,122,5.2,5.2)}
        elif name=='ps3': small={'select':(181,116,8,4.2),'start':(219,116,8,4.4)}
        else: small={'select':((139 if name=='ps4' else 134),76,4.2,9),'start':((261 if name=='ps4' else 266),76,4.2,9)}
        mode=(200,170,9.5) if name!='ps3' else (200,146,10.5)
        if name=='ps5': small['share']=(200,190,9,3)
        if name=='stadia': mode=(200,172,11)
    elif name=='switch': small={'select':(172,84,6.5,6.5),'start':(228,84,6.5,6.5),'share':(181,111,5.4,5.4)}; mode=(219,111,7.5)
    else: small={'select':(173,110,8,8),'start':(227,110,8,8),'share':(200,133,8.5,4.6)}; mode=(200,82,12.5)
    zs={k:zt(v[0],v[1]) for k,v in small.items()}; zm=zt(mode[0],mode[1]); zf=[zt(*q) for q in fb]; zl=zt(*L3); zr=zt(*R3); zd=zt(*D)
    dr=27.5 if not ps else 29
    def shell(x,y,z):
        F0=f0(x,y,z)
        if name=='ps3' : pass
        for (px,py),h in ((L3,zl),(R3,zr)):
            r=np.hypot(x-px,y-py); F0=smin(F0, np.hypot(r-27.0, z-h+1.2)-3.2, 4); F0=smax(F0, -ext(r-25.2, z-h-20, 36), 1.6)
        for (px,py),h in zip(fb,zf): F0=smax(F0, -ext(np.hypot(x-px,y-py)-(br+0.9), z-h, 9), 0.9)
        r=np.hypot(x-D[0],y-D[1])
        if not ps: F0=smax(F0, -ext(r-dr, z-zd, 9), 1.0)
        else:
            for q in arrows(x,y,1.1): F0=smax(F0,-ext(q, z-zd, 8),0.8)
        for k,(px,py,hx,hy) in small.items(): F0=smax(F0,-ext(rbox(x-px,y-py,hx+.7,hy+.7,min(hx,hy)+.7),z-zs[k],6),0.6)
        F0=smax(F0,-ext(np.hypot(x-mode[0],y-mode[1])-(mode[2]+2.6),z-zm,5),0.6)
        if pad: q=rbox(x-pad[0],y-pad[1],pad[2]+3.4,pad[3]+3.4,pad[4]+3); F0=smax(F0,-np.maximum(q,-(z-10)),0.8)
        # Entradas: carga arriba o adelante, audífonos abajo.
        F0=smax(F0,-ext(rbox(x-CX,z-(float(droop(CX,60))-2),9,3.4,3.3),y-(half[0][1]),7),0.5)
        F0=smax(F0,-ext(np.hypot(x-CX,z-(float(droop(CX,190))-6))-3.6,y-(half[-1][1]),8),0.5)
        # Uniones entre piezas: surcos finos.
        def groove(F0,s,w=1.05,dp=2.3): return np.maximum(F0,-np.maximum(np.abs(s)-w,-(F0+dp)))
        F0=groove(F0,seam(x,y,z)); g=grip(x,y,z); F0=groove(F0,g); F0=groove(F0,bumper(x,y,z),1.1,3.5); return F0
    def arrows(x,y,grow=0.0):
        # Cuatro flechas que apuntan al centro.
        out=[]; u,v=x-D[0],y-D[1]; a,b,c,w=(8.2,17,25.5,9.0) if name!='stadia' else (7,15,24,8.4)
        poly=[(-w,-c),(w,-c),(w,-b),(0,-a+1.5),(-w,-b)]
        for (p,q) in ((u,v),(u,-v),(v,u),(-v,-u)):
            # arriba, abajo, izquierda, derecha
            out.append(polysd(p,q,poly)-1.6-grow)
        return [out[0],out[1],polysd(v,u,poly)-1.6-grow,polysd(v,-u,poly)-1.6-grow]
    st=1.25; lo,hi=(8,30,-112),(392,284,52)
    isb=lambda x,y,z: bumper(x,y,z)<0; isg=lambda x,y,z: grip(x,y,z)<0; isf=lambda x,y,z: seam(x,y,z)>0
    fields=[shell]
    ins=[]
    def part(nm,f,lo,hi,stp,tris,pivot=(CX,CY,0),keep=None,blur=0.0): (ins if nm in INNER else fields).append(f); S.mesh(nm,f,lo,hi,stp,tris,pivot,keep,blur)
    import itertools
    print(name,'carcasa')
    S.mesh('front',shell,lo,hi,st,42000,split=[('lb',lambda x,y,z: isb(x,y,z)&(x<CX),(CX-87,60,0)),('rb',lambda x,y,z: isb(x,y,z)&(x>CX),(CX+87,60,0)),('grip',isg,(CX,CY,0)),('front',isf,(CX,CY,0)),('back',lambda x,y,z: np.ones(x.shape,bool),(CX,CY,0))])
    # --- Gatillos
    tw=(31 if not ps else 24); tx=(86 if not ps else 84); zc0=float(droop(CX,60))
    prof={'ps3':[(66,-2),(46,-5),(37,-14),(35,-26),(40,-38),(52,-42),(66,-34)],'ps4':[(66,-9),(48,-11),(37,-18),(31,-30),(28,-43),(32,-49),(40,-46),(52,-38),(66,-33)],'switch':[(66,-8),(50,-10),(40,-17),(36,-29),(40,-42),(52,-45),(66,-38)]}.get(name,[(70,-8),(50,-12),(38,-20),(31,-33),(27,-50),(28,-58),(35,-59),(45,-51),(56,-43),(72,-38)])
    prof=[(a,b+zc0+4) for a,b in prof]; poly=bez(prof+[prof[0]],6)[:-1]
    for nm,cx,sg in (('lt',CX-tx,-1),('rt',CX+tx,1)):
        def trig(x,y,z,cx=cx,sg=sg):
            u=(x-cx)*sg; yy=y-0.0065*np.maximum(0,u+4)**2; d=polysd(yy,z,poly[::1]); w=tw+0*y; return ext(d, u, w, 9.0)+0.0
        def trig2(x,y,z,f=trig): return np.maximum(f(x,y,z), -(shell(x,y,z)-1.0))
        part(nm,trig2,(cx-36,8,-84+zc0),(cx+36,72,10),1.25,3400,(cx,60,-18+zc0),None,0.9)
    # --- Joysticks
    for nm,(px,py),h in (('l3',L3,zl),('r3',R3,zr)):
        def cap(x,y,z,px=px,py=py,h=h): r=np.hypot(x-px,y-py); return CAP(r,z-h-1,np.arctan2(y-py,x-px))*0.95
        part(nm,cap,(px-23,py-23,h-6),(px+23,py+23,h+21),0.62,7000,(px,py,h-13),None,0.5)
        def dish(x,y,z,px=px,py=py,h=h): r=np.hypot(x-px,y-py); return np.maximum(np.maximum(r-26.5, z-(h-13+0.012*r*r)), (h-17)-z)
        part('hole',dish,(px-29,py-29,h-19),(px+29,py+29,h+2),1.3,900)
        S.spots[nm]=(px,py,h+14.5,20,(0,0,1))
    # --- Botones de la derecha
    for nm,(px,py),h in zip('abxy',fb,zf):
        n=B.norm(px,py); tall=6.2 if name!='ps5' else 4.6
        def btn(x,y,z,px=px,py=py,h=h,n=n,tall=tall): zz=z-h+(n[0]*(x-px)+n[1]*(y-py))/n[2]; r=np.hypot(x-px,y-py); return ext(r-br, zz-(tall-9)+r*r*0.006, 9, 2.2)
        part(nm,btn,(px-16,py-16,h-14),(px+16,py+16,h+10),0.75,1300,(px,py,h),None,0.5); S.spots[nm]=(px,py,h+tall+0.25,br*0.86,tuple(n))
    # --- Cruceta
    if not ps:
        def cross(x,y,z):
            u,v=x-D[0],y-D[1]; r=np.hypot(u,v); disc=np.maximum(ext(r-(dr-1.0),z-zd+4,9,1.4),0*r-99); bowl=(z-(zd+1.2+0.0055*r*r)) ; base=smax(disc,bowl,0.8)
            arm=smin(rbox(u,v,8.0,24.0,2.5),rbox(u,v,24.0,8.0,2.5),1.5); return smin(base, ext(arm,z-zd-(-1.0+0.004*r*r),6.6,1.5),0.7) if name=='xbox' else ext(arm,z-zd+2-0.004*r*r,7.5,1.6)
        part('cross',cross,(D[0]-31,D[1]-31,zd-14),(D[0]+31,D[1]+31,zd+13),0.95,4200,(D[0],D[1],zd-4),None,0.5)
        if name=='switch': part('hole',lambda x,y,z: ext(np.hypot(x-D[0],y-D[1])-dr,z-zd+8,2.5),(D[0]-31,D[1]-31,zd-14),(D[0]+31,D[1]+31,zd-2),1.3,500)
        S.spots['cross']=(D[0],D[1],zd+6,27,(0,0,1))
    else:
        for i,nm in enumerate(('up','down','left','right')):
            def arr(x,y,z,i=i): return ext(arrows(x,y)[i],z-zd+2.5-0.02*0,8,1.6)
            part(nm,arr,(D[0]-31,D[1]-31,zd-13),(D[0]+31,D[1]+31,zd+9),0.9,1100,(D[0],D[1],zd-2),None,0.5)
        S.spots['cross']=(D[0],D[1],zd+5.5,27,(0,0,1))
    # --- Botones chicos
    for k,(px,py,hx,hy) in small.items():
        part(k,lambda x,y,z,px=px,py=py,hx=hx,hy=hy,h=zs[k]: ext(rbox(x-px,y-py,hx,hy,min(hx,hy)-0.05),z-h+4.2,6.2,1.3),(px-hx-4,py-hy-4,zs[k]-12),(px+hx+4,py+hy+4,zs[k]+5),0.6,700,(px,py,zs[k]),None,0.4); S.spots[k]=(px,py,zs[k]+2.3,min(hx,hy)*0.95 if min(hx,hy)>5 else 0.0,(0,0,1))
    part('mode',lambda x,y,z: ext(np.hypot(x-mode[0],y-mode[1])-mode[2],z-zm+4.0,5.4,1.6),(mode[0]-17,mode[1]-17,zm-12),(mode[0]+17,mode[1]+17,zm+5),0.6,900,(*mode[:2],zm),None,0.4); S.spots['mode']=(mode[0],mode[1],zm+1.7,mode[2]*0.9,(0,0,1))
    def ringf(x,y,z): r=np.hypot(x-mode[0],y-mode[1]); return ext(np.abs(r-(mode[2]+1.5))-0.75,z-zm+1.8,2.0,0.3)
    part('light' if name in('xbox','switch','stadia','ps3') else 'trim',ringf,(mode[0]-19,mode[1]-19,zm-6),(mode[0]+19,mode[1]+19,zm+3),0.5,900,(*mode[:2],zm))
    # --- Panel táctil y su luz
    if pad:
        front=lambda x,y,z: f0(x,y,z)
        def slab(x,y,z): return smax(front(x,y,z)-0.9, np.maximum(rbox(x-pad[0],y-pad[1],pad[2],pad[3],pad[4]), 8-z), 1.6)
        part('pad',slab,(pad[0]-60,pad[1]-40,6),(pad[0]+60,pad[1]+40,38),1.1,2600,(pad[0],pad[1],20),None,0.4); S.spots['pad']=(pad[0],pad[1],zt(pad[0],pad[1])+0.9,pad[3],(0,0,1))
        def glow(x,y,z): q=rbox(x-pad[0],y-pad[1],pad[2]+1.9,pad[3]+1.9,pad[4]+1.5); return np.maximum(np.maximum(np.abs(q)-0.95, front(x,y,z)+0.15), 10-z)
        part('light',glow,(pad[0]-64,pad[1]-44,8),(pad[0]+64,pad[1]+44,38),0.8,3800)
    if name=='ps3':
        for i in range(4): part('light',lambda x,y,z,i=i: ext(rbox(x-(182+i*12),y-72,3.4,1.2,1.1),z-zt(182+i*12,72)+1.2,2.2,0.4),(176+i*12,68,10),(189+i*12,76,30),0.5,160,(182+i*12,72,20+i*0))
    # --- Lo de adentro, para cuando la carcasa es transparente
    part('board',lambda x,y,z: np.maximum(f0(x,y,z)+13, np.abs(z-4-B.sheets(x,y)[0]*0.2)-1.6)+0.0,(24,56,-12),(376,202,18),1.9,2200)
    def chips(x,y,z):
        o=np.full(x.shape,99.0)
        for (a,b,c,d,e) in ((200,150,15,11,4),(172,138,8,8,3),(226,138,10,6,3),(200,112,20,7,3),(128,140,6,10,3),(272,120,7,7,3),(182,172,6,4,3),(222,170,9,4,2.5),(150,100,7,4,3),(250,100,7,4,3)): o=np.minimum(o,ext(rbox(x-a,y-b,c,d,1),np.abs(z-4-B.sheets(x,y)[0]*0.2)-e*0.6-1,e*0.6,0.4))
        return o
    part('chips',chips,(110,88,-16),(290,186,16),1.4,2200)
    for nm,sx,r in (('motorl',-1,17),('motorr',1,13)):
        mx=CX+sx*(134 if name!='xbox' else 136); my=198; mz=float(droop(mx,my))-8
        def mot(x,y,z,mx=mx,my=my,mz=mz,r=r): a=(y-my)*0.94+(z-mz)*-0.34; b=(y-my)*0.34+(z-mz)*0.94; rr=np.hypot(x-mx,b); w=ext(rr-r,a+10,9,1.2); s=ext(rr-3,a,22,0.5); wt=np.maximum(ext(rr-(r-1),a-9,6,0.8),-(x-mx)-2); return np.minimum(np.minimum(w,s),wt)
        part(nm,mot,(mx-22,my-30,mz-26),(mx+22,my+30,mz+26),1.3,1700,(mx,my,mz))
    part('battery',lambda x,y,z: ext(rbox(x-CX,z+20+abs(zc0)*0.3,46,9.5,4),y-128,24,2.0),(145,98,-40),(255,158,-4),1.9,700)
    for (sx,sy) in itertools.product((-1,1),((90,92),(70,150),(150,222))):
        px=CX+sx*sy[0]; py=sy[1]; zc,hf_,hb_=B.sheets(np.array([px]),np.array([py])); u=np.clip(1-B.at(B.phi,np.array([px]),np.array([py])),0,1); zb=float((zc-hb_*np.sqrt(1-u*u))[0]); part('metal',lambda x,y,z,px=px,py=py,zb=zb: np.maximum(ext(np.hypot(x-px,y-py)-3.6,z-zb-1.5,2.4,0.6),-np.maximum(np.minimum(np.abs(x-px),np.abs(y-py))-0.7,z-zb+0.1)),(px-5,py-5,zb-3),(px+5,py+5,zb+6),0.5,260)
    # Las piezas de adentro no deben oscurecer la carcasa.
    vis=[f for f in fields]; S.bake(lambda x,y,z: np.minimum.reduce([f(x,y,z) for f in vis]), lambda x,y,z: np.minimum.reduce([f(x,y,z) for f in ins]))
    for nm,k in (('lb',-1),('rb',1)): S.spots[nm]=(CX+k*87,54,0,12,(0,0,1))
    for nm,k in (('lt',-1),('rt',1)): S.spots[nm]=(CX+k*tx,34,-20,14,(0,0,1))
    return S

if __name__=='__main__':
    import os,time
    out=sys.argv[1]; os.makedirs(out,exist_ok=True)
    for n in sys.argv[2:] or ['xbox','ps3','ps4','ps5','switch','stadia']:
        t=time.time(); family(n).save(f'{out}/{n}.pad'); print('  %.0f s'%(time.time()-t))
