"""What each kind of drawing leaves behind in Skia's GPU cache (3.1.1, the Scene's memory: Fresh.kt).

Android draws with the same library. Every shape is drawn 200 times, a little different each time, as the road is; the
last column is what stays behind per frame. "+" rows are the same shapes the way Fresh draws them.
  pip install skia-python PyOpenGL glfw numpy; Xvfb :77 -screen 0 1280x800x24 +extension GLX &
  DISPLAY=:77 LIBGL_ALWAYS_SOFTWARE=1 python3 bench.py [name ...]
"""
import sys,math,random,ctx,skia
ctx.make(); W,H=2944,1840
gr=skia.GrDirectContexts.MakeGL(); gr.setResourceCacheLimit(780*1024*1024)
info=skia.ImageInfo.MakeN32Premul(W,H)
S=skia.Surface.MakeRenderTarget(gr,skia.Budgeted.kNo,info); c=S.getCanvas()
random.seed(1)
import ctypes
_gl=ctypes.CDLL("libGL.so.1"); _is=_gl.glIsTexture; _is.restype=ctypes.c_ubyte
def use(): return sum(1 for i in range(1,30000) if _is(i)), gr.getResourceCachePurgeableBytes()
def P(pts,close=True):
  p=skia.Path(); p.moveTo(*pts[0]); [p.lineTo(*q) for q in pts[1:]]; close and p.close(); return p
def blur(s): return skia.MaskFilter.MakeBlur(skia.kNormal_BlurStyle,s)
SK=lambda **k: skia.Paint(AntiAlias=True,**k)
def road(f,j=0): # a curved ribbon like a road, changing every frame
  L=[];R=[]
  for i in range(30):
    y=1800-i*50; w=700*(1-i/32); x=1400+200*math.sin(i/9+f*.01+j)
    L.append((x-w/2,y));R.append((x+w/2,y))
  return P(L+R[::-1])
def concave(f): # junction-like shape
  a=f*.003; r=[]
  for i in range(16):
    q=i*math.pi/8+a; d=600 if i%2 else 250; r.append((1472+d*math.cos(q),900+d*math.sin(q)))
  return P(r)
def arc(f,p):
  c.drawArc(skia.Rect(2000,700,2300,1000),-90,20+40*(1+math.sin(f*.13)),False,p)
T={}
def t(fn): T[fn.__name__]=fn; return fn
@t
def nothing(f): pass
@t
def road_fill(f): c.drawPath(road(f),SK(Color=0xff202833))
@t
def junction_fill(f): c.drawPath(concave(f),SK(Color=0xff202833))
@t
def lines_stroke(f): 
  p=SK(Color=0xffffffff,Style=skia.Paint.kStroke_Style,StrokeWidth=5,StrokeJoin=skia.Paint.kRound_Join)
  for j in range(4): c.drawPath(P([(600+j*400+100*math.sin(i/7+f*.02+j),1800-i*55) for i in range(30)],False),p)
@t
def wheel_glow(f): arc(f,SK(Color=0xc837c8ff,Style=skia.Paint.kStroke_Style,StrokeWidth=16,MaskFilter=blur(3.7)))
@t
def wheel_leds(f):
  for i in range(52): c.drawArc(skia.Rect(2000,700,2300,1000),i*6-90,4.2,False,SK(Color=0xff37c8ff if i<f%52 else 0xff303840,Style=skia.Paint.kStroke_Style,StrokeWidth=16))
@t
def circle_glow(f): c.drawCircle(2000+f%200,300,18,SK(Color=0xaa00ff88,MaskFilter=blur(5+ (f%7)*.1)))
@t
def bar_glow(f): c.drawRoundRect(skia.Rect(500,300,520+f%180,316),8,8,SK(Color=0xaa00ff88,MaskFilter=blur(5)))
@t
def arrow_blur(f): c.drawPath(road(f),SK(Color=0x403090ff,MaskFilter=blur(18.7)))
@t
def arrow_clip(f):
  c.save(); c.clipPath(road(f),True); c.drawPath(road(f),SK(Color=0x55061c5f,Style=skia.Paint.kStroke_Style,StrokeWidth=16)); c.restore()
@t
def layer_dstin(f):
  c.saveLayer(skia.Rect(0,600,880,1850)); c.drawRect(skia.Rect(0,600,880,1850),SK(Color=0x780a0e16))
  g=skia.GradientShader.MakeLinear([skia.Point(0,0),skia.Point(880,0)],[0,0xff000000,0xff000000,0],[0,.17,.83,1])
  c.drawRect(skia.Rect(0,600,880,1850),SK(BlendMode=skia.BlendMode.kDstIn,Shader=g)); c.restore()
@t
def layer_alpha(f): c.saveLayerAlpha(skia.Rect(0,0,W,H),100+f%100); c.drawPath(road(f),SK(Color=0xff202833)); c.restore()
@t
def shadow_oval(f):
  rx=200+f%50; c.save(); c.scale(1,.4)
  c.drawCircle(1400,2000,rx,SK(Shader=skia.GradientShader.MakeRadial(skia.Point(1400,2000),rx,[0x80000000,0x59000000,0],[0,.65,1]))); c.restore()
IM=skia.Image.fromarray(__import__('numpy').random.randint(0,255,(1024,2048,4),dtype='uint8'))
@t
def sprite(f): c.drawImageRect(IM,skia.Rect(256*(f%8),0,256*(f%8)+256,256),skia.Rect(1200,900,1200+180+f%60,1080+f%60),skia.SamplingOptions(skia.FilterMode.kLinear))
TF=skia.Typeface('DejaVu Sans'); F=skia.Font(TF,30)
@t
def text_num(f): c.drawString("%d ft"%(f*7),300,300,F,SK(Color=0xffffffff))
@t
def text_rot(f):
  c.save(); c.rotate(-(f*.7)%360,900,900); c.drawString("Some Street",800,900,F,SK(Color=0xffffffff)); c.restore()
@t
def text_outline(f): c.drawString("%d"%(f%90),300,900,skia.Font(TF,300+f%3),SK(Color=0xffffffff))
@t
def dashes(f):
  c.drawPath(P([(1300+60*math.sin(i/7+f*.02),1800-i*55) for i in range(30)],False),SK(Color=0xffffffff,Style=skia.Paint.kStroke_Style,StrokeWidth=9,PathEffect=skia.DashPathEffect.Make([60,90],f*3.)))
@t
def round_corner(f): c.drawPath(road(f),SK(Color=0xff3060ff,PathEffect=skia.CornerPathEffect.Make(14)))
E0=skia.CornerPathEffect.Make(0.01)          # Fresh's effect: seen nowhere, but such a path is never kept
def pe(**k): return SK(PathEffect=E0,**k)
@t
def road_fill_plus(f): c.drawPath(road(f),pe(Color=0xff202833))
@t
def junction_fill_plus(f): c.drawPath(concave(f),pe(Color=0xff202833))
@t
def arrow_blur_plus(f): c.drawPath(road(f),pe(Color=0x403090ff,MaskFilter=blur(18.7)))
@t
def dashes_plus(f):
  c.drawPath(P([(1300+60*math.sin(i/7+f*.02),1800-i*55) for i in range(30)],False),SK(Color=0xffffffff,Style=skia.Paint.kStroke_Style,StrokeWidth=9,PathEffect=skia.PathEffect.MakeCompose(skia.DashPathEffect.Make([60,90],f*3.),E0)))
if __name__=="__main__":
  names=sys.argv[1:] or list(T); N=200
  for n in names:
    gr.freeGpuResources(); a=None
    for f in range(N):
      c.clear(0xff101418); T[n](f); gr.flushAndSubmit() if hasattr(gr,'flushAndSubmit') else None
      if f==20: a=use()
    b=use(); k=N-21
    print("%-14s after 20 frames %5d pieces %7.1f MB | per frame +%.2f pieces +%.1f KB"%(n,a[0],a[1]/1e6,(b[0]-a[0])/k,(b[1]-a[1])/k/1e3),flush=True)
