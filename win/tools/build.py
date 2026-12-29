#!/usr/bin/env python3
"""Ubah sesi-live.html (master) jadi versi Windows khusus Perform.
Dipakai: python3 build.py <sesi-live.html> <out/index.html>
Prinsip: buang yang berat dan tidak dipakai (library QR/HP), kunci mode Perform,
tambah Output L/R + Mono + pilih perangkat audio, dan pagar pengaman anti-error."""
import re, sys

src, out = sys.argv[1], sys.argv[2]
s = open(src, encoding='utf-8').read()
n0 = len(s)

def must(cond, msg):
    if not cond:
        sys.exit('GAGAL: ' + msg)

def sub1(old, new):
    global s
    must(s.count(old) == 1, 'pola tidak unik/tidak ada: ' + old[:70])
    s = s.replace(old, new)

# 1) buang library QR generator + scanner (dua <script> besar, hanya dipakai menu Sambung HP)
a = s.index('<script>//-', s.index('id="phSong"'))
b = s.index('<script>if(/[?&]app=desktop/')
must(b > a and (b - a) > 200000, 'blok library QR tidak ketemu')
s = s[:a] + s[b:]

# 2) media penjaga layar HP (base64) tidak dipakai di laptop
s, k1 = re.subn(r'(<audio id="phKeep"[^>]*?) src="data:[^"]*"', r'\1', s)
s, k2 = re.subn(r'(<video id="phNS"[^>]*?) src="data:[^"]*"', r'\1', s)
must(k1 == 1 and k2 == 1, 'media phKeep/phNS')

# 3) kunci mode Perform
sub1('<body class="tab-edit">', '<body class="tab-perf kbwin">')
sub1("const _st=setTab;\n  setTab=function(t){",
     "const _st=setTab;\n  setTab=function(t){if(!/^(perf|met|mas)$/.test(t))t='perf';")
sub1("if(cfg.mode==='perf')setTab('perf');", "cfg.mode='perf';setTab('perf');")

# 4) default output: L = click/cue, R = track; tambah preset + mono
sub1("outMode:'split',", "outMode:'split',outPreset:'split',outOv:{},mono:false,sinkId:'',")
sub1("clickOut:'st'", "clickOut:'L'")
sub1("padOut:'st'", "padOut:'R'")
sub1("latencyHint:'interactive'", "latencyHint:'playback'")

# routing efektif per track
sub1("const nch=Math.max(1,t.nch),o=t.out=normOut(t.out);",
     "const nch=Math.max(1,t.nch),o=t.out=effOut(t);")
sub1("const OUTSHORT={st:",
     "const OUTSHORT={st:")  # penanda keberadaan
# override manual dari strip Mixer disimpan per peran (berlaku untuk semua lagu)
sub1("  t.out=o;\n  if(k==='click'){cfg.clickOut=o;saveCfg()}",
     "  t.out=o;\n  if((cfg.outPreset||'split')!=='proj'){cfg.outOv=cfg.outOv||{};cfg.outOv[k]=o;saveCfg()}\n  if(k==='click'){cfg.clickOut=o;saveCfg()}")
# output pad per lagu dari proyek tidak boleh menimpa preset
sub1("{const so=sp.out?normOut(sp.out):null;if(so&&so!==padTrack.out)",
     "{const so=(cfg.outPreset==='proj'&&sp.out)?normOut(sp.out):null;if(so&&so!==padTrack.out)")

# mono: dua jalur paralel (stereo / mono) di-crossfade, tanpa putus-sambung node => tanpa klik
sub1("  merger=ctx.createChannelMerger(2);\n  merger.connect(masterGain);\n",
     """  merger=ctx.createChannelMerger(2);
  stG=ctx.createGain();moG=ctx.createGain();
  [stG,moG].forEach(x=>{x.channelCount=2;x.channelCountMode='explicit';x.channelInterpretation='discrete'});
  merger.connect(stG);stG.connect(masterGain);
  const mG=ctx.createGain();mG.channelCount=1;mG.channelCountMode='explicit';mG.channelInterpretation='speakers';
  const mM=ctx.createChannelMerger(2);
  merger.connect(mG);mG.connect(mM,0,0);mG.connect(mM,0,1);mM.connect(moG);moG.connect(masterGain);
  applyMono(true);
""")
sub1("let ctx,buses=[],", "let stG=null,moG=null;\nlet ctx,buses=[],")

# 5) blok kode baru (fungsi routing) diletakkan sebelum audio graph
ROUTE_JS = r"""
/* ---------- output: L = click/cue, R = track; Mono; perangkat audio ---------- */
const DEF_L={click:1,cue:1,vox:1};
function effOut(t){
  const k=t.id==='click'?'click':t.id==='pad'?'pad':t.role,p=cfg.outPreset||'split';
  if(p==='proj')return normOut(t.out);
  const ov=cfg.outOv&&cfg.outOv[k];if(ov)return normOut(ov);
  if(p==='st')return 'st';
  return DEF_L[k]?'L':'R';
}
function applyMono(now){
  if(!ctx||!stG||!moG)return;
  const n=ctx.currentTime,m=!!cfg.mono,tc=now?0.0001:0.012;
  stG.gain.setTargetAtTime(m?0:1,n,tc);moG.gain.setTargetAtTime(m?1.41:0,n,tc);
}
function rerouteAll(){
  if(!ctx)return;
  [clickTrack,padTrack].forEach(t=>{if(t&&t.in)routeTrack(t)});
  songs.forEach(s=>s.tracks.forEach(t=>{if(t.in)routeTrack(t)}));
}
"""
sub1("/* ---------- audio graph ---------- */", ROUTE_JS + "\n/* ---------- audio graph ---------- */")

# 6) kartu Output di sisi Perform
CARD = """    <div class="card" id="pvOut">
      <h3>Output</h3>
      <div class="row2" id="oPre">
        <button data-pre="split">L Click/Cue · R Track</button>
        <button data-pre="st">Stereo</button>
        <button data-pre="proj">Sesuai Proyek</button>
      </div>
      <button id="monoBtn" class="monoBtn">Mono: Mati</button>
      <label class="ctl">Perangkat Audio<select id="devSel"></select></label>
      <div class="stat" id="oStat"></div>
    </div>
"""
sub1('    <div class="card">\n      <h3>Volume</h3>\n      <div class="pv-vol">',
     CARD + '    <div class="card">\n      <h3>Volume</h3>\n      <div class="pv-vol">')

CSS = """
<style id="kbwinCss">
body.kbwin [data-tab="edit"],body.kbwin [data-tab="chd"],body.kbwin [data-tab="pad"],
body.kbwin #syncBtn,body.kbwin #phoneView,body.kbwin .navLbl{display:none!important}
body.kbwin.tab-perf .tabs :is([data-tab=met],[data-tab=mas],#fileBtn,#kmToggle){display:flex!important}
#pvOut .row2{flex-wrap:wrap;gap:6px}
#pvOut .row2 button{flex:1 1 auto;min-width:0}
#pvOut button.on,.monoBtn.on{background:var(--acc,#ff6a1a);color:#111;border-color:transparent}
.monoBtn{width:100%;margin:8px 0}
#oStat{margin-top:6px;white-space:pre-wrap}
#kbToast{position:fixed;left:50%;bottom:18px;transform:translateX(-50%);background:#2a0d0d;color:#ffb4b4;border:1px solid #7a2a2a;border-radius:10px;padding:8px 14px;font:600 13px system-ui;z-index:99999;display:none;max-width:80vw}
</style>
"""
sub1("</head>", CSS + "</head>")
sub1('<div id="modal">', '<div id="kbToast" role="status"></div>\n<div id="modal">')

# 7) logika UI Output + pagar pengaman (script terpisah di akhir body)
GUARD_JS = r"""
<script>
'use strict';
(function(){
  /* ---- pagar pengaman: error apa pun tidak boleh menghentikan lagu ---- */
  const toast=$('#kbToast');let tt=null;
  function say(m){try{toast.textContent=m;toast.style.display='block';clearTimeout(tt);tt=setTimeout(()=>toast.style.display='none',4000)}catch(e){}}
  window.addEventListener('error',e=>{try{console.error('[kb]',e.message,e.filename+':'+e.lineno)}catch(_){} e.preventDefault&&e.preventDefault()});
  window.addEventListener('unhandledrejection',e=>{try{console.error('[kb] promise',e.reason)}catch(_){} e.preventDefault()});
  ['dragover','drop'].forEach(ev=>window.addEventListener(ev,e=>{if(!e.defaultPrevented&&!(e.target&&e.target.closest&&e.target.closest('input[type=file]')))e.preventDefault()}));
  document.addEventListener('contextmenu',e=>e.preventDefault());

  /* ---- UI Output ---- */
  const monoBtn=$('#monoBtn'),devSel=$('#devSel'),oStat=$('#oStat');
  const NAMES={click:'Click',cue:'Cue',vox:'Vocal',seq:'Instrumen',perc:'Perc',pad:'Pad'};
  const side=o=>o==='L'?'L':o==='R'?'R':'L+R';
  function outUI(){
    const p=cfg.outPreset||'split';
    document.querySelectorAll('#oPre [data-pre]').forEach(b=>b.classList.toggle('on',b.dataset.pre===p));
    monoBtn.classList.toggle('on',!!cfg.mono);
    monoBtn.textContent=cfg.mono?'Mono: Nyala (L = R)':'Mono: Mati';
    const rows=['click','cue','vox','seq','perc','pad'].map(k=>{
      let t=trkOf(k);const o=t?side(t.out||effOut(t)):(k==='click'||k==='cue'||k==='vox'?'L':'R');
      return NAMES[k]+' '+(cfg.mono?'L+R':o)});
    oStat.textContent=rows.join(' · ');
  }
  window.outUI=outUI;
  $('#oPre').addEventListener('click',e=>{
    const b=e.target.closest('[data-pre]');if(!b)return;
    cfg.outPreset=b.dataset.pre;cfg.outOv={};saveCfg();
    try{rerouteAll()}catch(err){console.error(err)}
    try{if(typeof syncMixer==='function')syncMixer()}catch(_){}
    outUI();
  });
  monoBtn.addEventListener('click',()=>{cfg.mono=!cfg.mono;saveCfg();try{applyMono(false)}catch(e){}outUI()});

  /* ---- pilih perangkat audio (kartu suara USB / interface) ---- */
  let devs=[];
  async function devRefresh(){
    try{
      const all=await navigator.mediaDevices.enumerateDevices();
      devs=all.filter(d=>d.kind==='audiooutput'&&d.deviceId!=='default'&&d.deviceId!=='communications');
    }catch(e){devs=[]}
    const cur=cfg.sinkId||'';
    const blank=devs.some(d=>!d.label);
    devSel.innerHTML='<option value="">Default Windows</option>'+devs.map((d,i)=>'<option value="'+esc(d.deviceId)+'">'+esc(d.label||('Perangkat '+(i+1)))+'</option>').join('')+(blank?'<option value="__names">Tampilkan nama perangkat…</option>':'');
    if(cur&&!devs.some(d=>d.deviceId===cur)){cfg.sinkId='';saveCfg();devSel.value='';if(ctx&&ctx.setSinkId)ctx.setSinkId('').catch(()=>{});say('Perangkat audio hilang, pindah ke Default Windows')}
    else devSel.value=cur;
  }
  async function devApply(){
    const id=cfg.sinkId||'';
    try{if(ctx&&ctx.setSinkId)await ctx.setSinkId(id)}catch(e){cfg.sinkId='';saveCfg();devSel.value='';say('Perangkat audio gagal dipakai, kembali ke Default')}
  }
  devSel.addEventListener('change',async()=>{
    if(devSel.value==='__names'){
      try{const st=await navigator.mediaDevices.getUserMedia({audio:true});st.getTracks().forEach(x=>x.stop())}catch(e){say('Nama perangkat tidak bisa dibaca (mikrofon ditolak)')}
      await devRefresh();return;
    }
    cfg.sinkId=devSel.value;saveCfg();devApply();
  });
  try{navigator.mediaDevices.addEventListener('devicechange',devRefresh)}catch(e){}
  devRefresh();

  /* ---- jaga AudioContext tetap hidup ---- */
  let wasBad=false;
  setInterval(()=>{
    try{
      if(!ctx)return;
      if(ctx.state!=='running'){ctx.resume().catch(()=>{});if(!wasBad){wasBad=true;say('Audio terhenti, mencoba hidupkan lagi')}}
      else if(wasBad){wasBad=false;devApply()}
    }catch(e){}
  },1000);
  /* setelah audio pertama hidup: pasang perangkat pilihan + mono + status */
  let armed=false;
  const iv=setInterval(()=>{
    if(!ctx||armed)return;armed=true;clearInterval(iv);
    try{applyMono(true)}catch(e){}
    devApply();outUI();
    try{ctx.onstatechange=()=>{if(ctx.state!=='running')ctx.resume().catch(()=>{})}}catch(e){}
  },300);
  outUI();
})();
</script>
"""
sub1("</body>", GUARD_JS + "</body>")

# 8) teks yang menyuruh ke tab Editor
s, kk = re.subn(r'Belum ada section\. Buat dulu di tab Editor dengan \+ Section\.',
                'Belum ada section di lagu ini. Siapkan lagu di versi Editor, lalu buka proyeknya lewat File.', s)
must(kk >= 1, 'teks tab Editor')
open(out, 'w', encoding='utf-8').write(s)
print('OK  %.1f MB -> %.1f MB' % (n0 / 1e6, len(s) / 1e6))
