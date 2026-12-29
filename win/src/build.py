import sys
a=open('/home/claude/winapp/app.html',encoding='utf-8').read()
logo=open('/home/claude/winapp/logo_defs.svg',encoding='utf-8').read()
pad=open('/home/claude/winapp/pad.json',encoding='utf-8').read()
assert a.count('<!--LOGO-->')==1 and a.count('<!--PAD-->')==1
a=a.replace('<!--LOGO-->',logo).replace('<!--PAD-->',pad)
open(sys.argv[1],'w',encoding='utf-8').write(a)
print('ok %.1f MB'%(len(a)/1e6))
