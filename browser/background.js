'use strict';
const api = typeof browser === 'undefined' ? chrome : browser;
const home = 'https://www.youtube.com/';
const sleep = ms => new Promise(resolve => setTimeout(resolve, ms));
let port, retry, managedTab;
const actions = new Set(['youtube','youtube_search','youtube_play','youtube_next','youtube_pause','youtube_resume','youtube_seek','youtube_fullscreen','youtube_exit_fullscreen']);
function valid(request) {
  if (!request || !actions.has(request.kind) || !/^[0-9a-f]{32}$/.test(request.id) || typeof request.arg !== 'string') return false;
  if (request.kind === 'youtube_seek') return /^-?[1-9][0-9]{0,3}$/.test(request.arg) && Math.abs(Number(request.arg)) <= 3600;
  if (['youtube_play','youtube_search'].includes(request.kind)) return request.arg.trim().length > 0 && request.arg.length <= 160;
  return request.arg === '';
}
function youtubeTab(t) { return !!t && !t.incognito && typeof t.url === 'string' && t.url.startsWith(home); }
async function findTab() {
  const tabs = (await api.tabs.query({url: home+'*'})).filter(youtubeTab);
  const current = (await api.tabs.query({active:true,lastFocusedWindow:true})).find(youtubeTab);
  return current || tabs.find(t => t.id === managedTab) || tabs.find(t => t.audible) || tabs.find(t => t.active) || tabs[0];
}
async function openTab(url) {
  const old = await findTab();
  // The assistant only replaces a tab it created. Leave the user's other pages intact.
  let tab;
  if (old && old.id === managedTab) tab = await api.tabs.update(old.id, {url,active:true});
  else {
    const wins = await api.windows.getAll({windowTypes:['normal']});
    const win = wins.find(w => w.focused && !w.incognito) || wins.find(w => !w.incognito);
    if (!win) return null;
    tab = await api.tabs.create({url,active:true,windowId:win.id});
  }
  managedTab=tab.id;
  await api.windows.update(tab.windowId,{focused:true});
  return tab;
}
async function sendToPage(tabId, message, deadline) {
  do {
    let tab;
    try {tab = await api.tabs.get(tabId);} catch {return {status:'VIDEO'};}
    if(tab.incognito) return {status:'UNAVAILABLE'};
    if(youtubeTab(tab)) {
      try {
        const reply = await api.tabs.sendMessage(tabId,message,{frameId:0});
        if(reply && reply.status!=='WAIT') return reply;
      } catch { /* the YouTube document is being replaced */ }
    } else if(tab.status==='complete' && tab.url && !tab.url.startsWith('about:'))return {status:'VIDEO'};
    await sleep(220);
  }while(Date.now()<deadline);
  return {status:'VIDEO'};
}
async function execute(request) {
  if(!valid(request))return 'UNAVAILABLE';
  const {kind,arg}=request;
  if(kind==='youtube'||kind==='youtube_search'||kind==='youtube_play') {
    const url = kind==='youtube'?home:home+'results?search_query='+encodeURIComponent(arg);
    const tab=await openTab(url);
    if(!tab)return 'UNAVAILABLE';
    if(kind!=='youtube_play')return 'OK';
    const result=await sendToPage(tab.id,{op:'first',query:arg},Date.now()+10500);
    if(!/^[A-Za-z0-9_-]{11}$/.test(result.videoId||''))return 'RESULTS';
    await api.tabs.update(tab.id,{url:home+'watch?v='+result.videoId,active:true});
    return (await sendToPage(tab.id,{op:'youtube_resume',expected:result.videoId},Date.now()+9500)).status;
  }
  const tab=await findTab();if(!tab)return 'VIDEO';
  if(kind==='youtube_fullscreen'||kind==='youtube_exit_fullscreen') {
    await api.tabs.update(tab.id,{active:true});
    await api.windows.update(tab.windowId,{focused:true});
    const on=kind==='youtube_fullscreen';
    const response=await sendToPage(tab.id,{op:kind},Date.now()+4000);
    if(response.status!=='OK')return response.status;
    try{
      const win=await api.windows.get(tab.windowId);
      if(on && win.state!=='fullscreen'){
        await api.storage.session.set({['restore'+tab.windowId]:win.state==='maximized'?'maximized':'normal'});
        await api.windows.update(tab.windowId,{state:'fullscreen'});
      }else if(!on && win.state==='fullscreen'){
        const key='restore'+tab.windowId, restore=(await api.storage.session.get(key))[key];
        if(restore)await api.windows.update(tab.windowId,{state:restore});
        await api.storage.session.remove(key);
      }
    }catch{if(on)await sendToPage(tab.id,{op:'youtube_exit_fullscreen'},Date.now()+1000);return 'FULLBLOCKED';}
    return 'OK';
  }
  return (await sendToPage(tab.id,{op:kind,seconds:Number(arg)||0},Date.now()+4500)).status;
}
function badge(value){api.action.setBadgeText({text:value});api.action.setBadgeBackgroundColor({color:value==='ON'?'#187557':'#864522'});}
function connect() {
  if(port)return;
  clearTimeout(retry);
  try{
    const channel=api.runtime.connectNative('local.jarvis.app.video');port=channel;
    badge('ON');
    channel.onDisconnect.addListener(()=>{
      void api.runtime.lastError;
      if(port===channel){port=null;badge('OFF');retry=setTimeout(connect,15000);}
    });
    channel.onMessage.addListener(async request=>{
      let status='UNAVAILABLE';
      try {status=await execute(request);} catch { /* Only fixed status codes leave the browser. */ }
      if(port===channel && request && typeof request.id==='string')channel.postMessage({id:request.id,status});
    });
  }catch{port=null;badge('OFF');retry=setTimeout(connect,15000);}
}
api.action.onClicked.addListener(connect);
api.runtime.onStartup.addListener(connect);
api.runtime.onInstalled.addListener(connect);
connect();
