import sys,base64,hashlib,io
from PIL import Image
w=int(sys.argv[1])
for f in sys.argv[2:]:
    b=io.BytesIO(); i=Image.open(f).convert('RGB'); i.resize((w,i.height*w//i.width),Image.LANCZOS).save(b,'JPEG',quality=88); b=b.getvalue()
    print('IMG',f); print('SHA',hashlib.md5(b).hexdigest())
    h=base64.b32encode(b).decode()
    for k in range(0,len(h),4000): print(h[k:k+4000])
    print('END',flush=True)
