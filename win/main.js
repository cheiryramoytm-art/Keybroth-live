const {app,BrowserWindow,session,Menu,dialog,powerSaveBlocker}=require('electron');
const path=require('path');
const fs=require('fs');

// satu jendela saja: membuka dua kali saat live bisa merebut kartu suara
if(!app.requestSingleInstanceLock()){app.quit();process.exit(0)}
app.on('second-instance',()=>{if(win&&!win.isDestroyed()){if(win.isMinimized())win.restore();win.focus()}});

app.commandLine.appendSwitch('autoplay-policy','no-user-gesture-required');
app.commandLine.appendSwitch('enable-features','WebMidi');
// sesi live berjam-jam: audio dan timer jangan diperlambat saat jendela tertutup atau diminimalkan
app.commandLine.appendSwitch('disable-renderer-backgrounding');
app.commandLine.appendSwitch('disable-background-timer-throttling');
app.commandLine.appendSwitch('disable-features','CalculateNativeWinOcclusion');

let win=null,splash=null,closing=false,logFile=null;

function log(msg){
  try{
    if(!logFile)logFile=path.join(app.getPath('userData'),'error.log');
    try{if(fs.statSync(logFile).size>512*1024)fs.writeFileSync(logFile,'')}catch(e){}
    fs.appendFileSync(logFile,new Date().toISOString()+'  '+msg+'\n');
  }catch(e){}
}
process.on('uncaughtException',e=>log('main uncaught: '+(e&&e.stack||e)));
process.on('unhandledRejection',e=>log('main rejection: '+(e&&e.stack||e)));

function openMain(){
  if(!win||win.isDestroyed()||win.isVisible())return;
  win.setOpacity(0);win.show();
  let o=0;const t=setInterval(()=>{
    o+=.1;if(!win||win.isDestroyed()){clearInterval(t);return}
    win.setOpacity(Math.min(1,o));if(o>=1)clearInterval(t);
  },30);
  setTimeout(()=>{if(splash&&!splash.isDestroyed())splash.close();splash=null},500);
}

function create(){
  Menu.setApplicationMenu(null);
  const t0=Date.now();
  try{
    splash=new BrowserWindow({width:820,height:640,transparent:true,frame:false,resizable:false,movable:false,minimizable:false,maximizable:false,fullscreenable:false,skipTaskbar:true,alwaysOnTop:true,hasShadow:false,show:false,focusable:false,backgroundColor:'#00000000',webPreferences:{sandbox:true,contextIsolation:true}});
    splash.setIgnoreMouseEvents(true);
    splash.once('ready-to-show',()=>{if(splash)splash.showInactive()});
    splash.loadFile(path.join(__dirname,'splash.html'));
    splash.on('closed',()=>{splash=null});
  }catch(e){splash=null}

  win=new BrowserWindow({width:1280,height:800,minWidth:900,minHeight:600,backgroundColor:'#0b0b0d',title:'KEYBROTH Live',icon:path.join(__dirname,'icon.png'),autoHideMenuBar:true,show:false,webPreferences:{backgroundThrottling:false,contextIsolation:true,sandbox:true,spellcheck:false}});
  win.maximize();
  const load=()=>win.loadFile(path.join(__dirname,'www','index.html'),{query:{app:'desktop'}});
  load();
  let ready=false;
  win.once('ready-to-show',()=>{ready=true;const wait=Math.max(0,3250-(Date.now()-t0));setTimeout(()=>openMain(),wait)});
  setTimeout(()=>openMain(),9000);   // jaga-jaga kalau ready-to-show tidak datang

  // catat error halaman ke file (userData/error.log) supaya mudah dilacak
  win.webContents.on('console-message',(...a)=>{
    const d=a[0]&&a[0].message!==undefined?a[0]:{level:a[1],message:a[2],sourceId:a[4],lineNumber:a[3]};
    const lv=String(d.level);
    if(lv==='error'||lv==='3')log('page: '+d.message+' ('+(d.sourceId||'')+':'+(d.lineNumber||'')+')');
  });
  // halaman macet total atau mati: pulihkan, jangan biarkan layar beku
  win.webContents.on('render-process-gone',(e,d)=>{log('render gone: '+(d&&d.reason));if(win&&!win.isDestroyed())setTimeout(load,300)});
  win.webContents.on('did-fail-load',(e,code,desc,url,isMain)=>{if(isMain&&code!==-3){log('load fail '+code+' '+desc);setTimeout(()=>{if(win&&!win.isDestroyed())load()},1000)}});
  win.on('unresponsive',()=>log('window unresponsive'));
  app.on('child-process-gone',(e,d)=>log('child gone: '+d.type+' '+d.reason));

  // tombol yang bisa merusak sesi karena salah pencet
  win.webContents.on('before-input-event',(e,i)=>{
    if(i.type!=='keyDown')return;
    const k=(i.key||'').toLowerCase(),c=i.control||i.meta;
    if(k==='f11'){win.setFullScreen(!win.isFullScreen());e.preventDefault();return}
    if(k==='f5'||k==='f12'||(c&&(k==='r'||k==='w'||k==='+'||k==='-'||k==='='||k==='0'))||(c&&i.shift&&(k==='i'||k==='j'||k==='c'))){e.preventDefault()}
  });
  win.webContents.setZoomFactor(1);
  win.webContents.setVisualZoomLevelLimits(1,1).catch(()=>{});

  win.webContents.on('will-prevent-unload',e=>{
    const c=dialog.showMessageBoxSync(win,{type:'question',buttons:['Kembali','Keluar tanpa menyimpan'],defaultId:0,cancelId:0,title:'KEYBROTH Live',message:'Ada perubahan yang belum disimpan.',detail:'Pilih Kembali lalu simpan lewat tombol File (Ctrl+S).'});
    if(c===1)e.preventDefault();
  });

  // jangan sampai tertutup tidak sengaja saat lagu sedang jalan
  win.on('close',async e=>{
    if(closing)return;
    e.preventDefault();
    let playing=false;
    try{playing=await Promise.race([win.webContents.executeJavaScript('!!(typeof P!=="undefined"&&P.playing)'),new Promise(r=>setTimeout(()=>r(false),1500))])}catch(err){}
    if(playing){
      const r=await dialog.showMessageBox(win,{type:'warning',buttons:['Lanjut main','Tutup aplikasi'],defaultId:0,cancelId:0,title:'KEYBROTH Live',message:'Lagu sedang diputar.',detail:'Tutup aplikasi akan menghentikan suara.'});
      if(r.response===0)return;
    }
    closing=true;
    if(win&&!win.isDestroyed())win.close();
  });
  win.on('closed',()=>{win=null;if(splash&&!splash.isDestroyed())splash.close()});
}

app.whenReady().then(()=>{
  const ok=new Set(['midi','midiSysex','media','fullscreen','clipboard-sanitized-write','fileSystem']);
  session.defaultSession.setPermissionRequestHandler((wc,perm,cb)=>cb(ok.has(perm)));
  session.defaultSession.setPermissionCheckHandler((wc,perm)=>ok.has(perm));
  // layar dan sistem tidak boleh tidur selama aplikasi terbuka
  try{powerSaveBlocker.start('prevent-app-suspension')}catch(e){}
  try{powerSaveBlocker.start('prevent-display-sleep')}catch(e){}
  create();
  app.on('activate',()=>{if(!BrowserWindow.getAllWindows().length)create()});
});
app.on('window-all-closed',()=>app.quit());
