'use strict';
const vm=require('node:vm'),fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict'),crypto=require('node:crypto');
const read=(name)=>fs.readFileSync(path.join(__dirname,'..','browser',name),'utf8');
const chromeManifest=JSON.parse(read('chromium.json')),firefox=JSON.parse(read('firefox.json'));
let extensionId=[...crypto.createHash('sha256').update(Buffer.from(chromeManifest.key,'base64')).digest('hex').slice(0,32)].map(c=>String.fromCharCode(97+parseInt(c,16))).join('');
assert.equal(extensionId,'iepgkomhgglmpndagkingnfcckhpjoal');assert.equal(firefox.browser_specific_settings.gecko.id,'youtube@jarvis.local');
for(const m of [chromeManifest,firefox]){assert.deepEqual(m.host_permissions,['https://www.youtube.com/*']);assert.deepEqual(m.permissions,['nativeMessaging','storage']);}
const event=()=>({addListener(fn){this.handler=fn;}});
let next=false,played=false,style,blocked=false,fullscreenDenied=false,links=[],sent,tabId=100;
const tabs=[],win={id:5,state:'maximized',focused:true,incognito:false},session={};
const video={duration:400,currentTime:10,paused:true,readyState:4,pause(){this.paused=true;},async play(){if(blocked)throw Error();played=true;this.paused=false;}};
const location=new URL('https://www.youtube.com/');
const port={onMessage:event(),onDisconnect:event(),postMessage(x){sent=x;}};
const document={querySelectorAll(){return links;},querySelector(selector){return selector.includes('next-button')?{click(){next=true;},getAttribute(){return null;}}:video;},getElementById(){return style;},createElement(){return {remove(){style=null;}};},documentElement:{appendChild(x){style=x;}}};
const api={runtime:{id:extensionId,onMessage:event(),onStartup:event(),onInstalled:event(),connectNative(name){assert.equal(name,'local.jarvis.app.video');return port;}},
 action:{setBadgeText(){},setBadgeBackgroundColor(){},onClicked:event()},
 tabs:{async get(id){const tab=tabs.find(x=>x.id===id);if(!tab)throw Error();return tab;},async query(q){return tabs.filter(t=>!q.active||t.active);},
  async create(o){let t={...o,id:++tabId,status:'complete',incognito:false};tabs.push(t);location.href=t.url;return t;},
  async update(id,options){let t=await this.get(id);Object.assign(t,options);location.href=t.url;return t;},
  async sendMessage(id,msg,opts){assert.equal(opts.frameId,0);return await new Promise(resolve=>api.runtime.onMessage.handler(msg,{id:extensionId},resolve));}},
 windows:{async getAll(){return [win];},async get(){return win;},async update(id,options){if(fullscreenDenied&&options.state)throw Error();Object.assign(win,options);return win;}},
 storage:{session:{async set(o){Object.assign(session,o);},async get(k){return {[k]:session[k]};},async remove(k){delete session[k];}}}};
const common={URL,chrome:api,setTimeout:(fn,ms)=>setTimeout(fn,ms).unref(),clearTimeout};
vm.runInNewContext(read('player.js'),{...common,window:{addEventListener(){}},document,location});
vm.runInNewContext(read('background.js'),{...common});
let n=0;
async function check(kind,arg='',expected='OK'){
 const id=crypto.randomBytes(16).toString('hex');sent=null;await port.onMessage.handler({id,kind,arg});assert.equal(sent?.id,id);assert.equal(sent?.status,expected,kind);n++;
}
(async()=>{
 await check('youtube_pause','','VIDEO');
 await check('youtube');assert.equal(location.pathname,'/');
 await check('youtube_search','космос & часы?');assert.equal(location.searchParams.get('search_query'),'космос & часы?');
 links=[{closest:()=>true,href:'https://www.youtube.com/watch?v=ADADADADADA'},{closest:()=>false,href:'https://example.com/watch?v=12345678901'},{closest:()=>false,href:'https://www.youtube.com/watch?v=abc_123-YZA&list=fake'}];
 await check('youtube_play','топ 10 фактов о лифтах');assert.equal(location.href,'https://www.youtube.com/watch?v=abc_123-YZA');assert(played);assert.equal(tabs.length,1);
 await check('youtube_pause');assert(video.paused);blocked=true;await check('youtube_resume','','PLAYBLOCKED');blocked=false;await check('youtube_resume');assert(!video.paused);
 await check('youtube_seek','120');assert.equal(video.currentTime,130);await check('youtube_seek','-350');assert.equal(video.currentTime,0);
 await check('youtube_seek','3600');assert.equal(video.currentTime,400);await check('youtube_seek','3601','UNAVAILABLE');
 await check('youtube_fullscreen');assert.equal(win.state,'fullscreen');assert(style);await check('youtube_exit_fullscreen');assert.equal(win.state,'maximized');assert(!style);
 fullscreenDenied=true;await check('youtube_fullscreen','','FULLBLOCKED');assert(!style);fullscreenDenied=false;
 await check('youtube_next');assert(next);await check('youtube_play','','UNAVAILABLE');await check('OFF','','UNAVAILABLE');await check('shell','anything','UNAVAILABLE');
 tabs[0].incognito=true;await check('youtube_pause','','VIDEO');
 assert.equal(api.runtime.onMessage.handler({op:'youtube_pause'},{id:'elsewhere'},()=>{}),false);
 console.log('Browser tests: '+n+' commands, URL encoding, playback, permission errors, seeks, blocked fullscreen, incognito and extension identity OK');
})().catch(e=>{console.error(e);process.exitCode=1;});
