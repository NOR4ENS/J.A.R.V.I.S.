'use strict';
const api = typeof browser === 'undefined' ? chrome : browser;
const styleId='jarvis-video-style';
function leave(){document.getElementById(styleId)?.remove();}
function fullscreen(){
  if(document.getElementById(styleId))return;
  const css=document.createElement('style');css.id=styleId;
  css.textContent='html,body{overflow:hidden!important} #movie_player{position:fixed!important;inset:0!important;width:100vw!important;height:100vh!important;z-index:2147483646!important;background:#000!important} #movie_player video.html5-main-video{width:100vw!important;height:100vh!important;top:0!important;left:0!important;object-fit:contain!important} #movie_player .ytp-chrome-bottom{width:calc(100vw - 24px)!important} #masthead-container,#secondary,#below{visibility:hidden!important}';
  document.documentElement.appendChild(css);
}
window.addEventListener('keydown',event=>{if(event.key==='Escape')leave();},true);
window.addEventListener('yt-navigate-start',leave);
window.addEventListener('pagehide',leave);
function firstVideo(query) {
  if(location.pathname!=='/results'||new URL(location.href).searchParams.get('search_query')!==query)return {status:'WAIT'};
  for(const item of document.querySelectorAll('ytd-video-renderer a#video-title[href], ytd-video-renderer a#thumbnail[href], yt-lockup-view-model a[href^="/watch?"]')){
    if(item.closest('ytd-ad-slot-renderer,ytd-promoted-video-renderer,ytd-promoted-sparkles-web-renderer,[hidden]'))continue;
    const url=new URL(item.href,location.href),id=url.searchParams.get('v');
    if(url.origin===location.origin&&url.pathname==='/watch'&&/^[A-Za-z0-9_-]{11}$/.test(id||''))return {status:'OK',videoId:id};
  }
  return {status:'WAIT'};
}
async function handle(message) {
  if(location.origin!=='https://www.youtube.com')return {status:'UNAVAILABLE'};
  if(message.op==='first')return firstVideo(message.query);
  if(message.op==='youtube_exit_fullscreen'){leave();return {status:'OK'};}
  if(location.pathname!=='/watch'||message.expected && new URL(location.href).searchParams.get('v')!==message.expected)return {status:'WAIT'};
  const video=document.querySelector('#movie_player video.html5-main-video');
  if(!video||video.readyState===0)return {status:'WAIT'};
  switch(message.op){
    case 'youtube_pause':video.pause();break;
    case 'youtube_resume':
      if(!video.paused)break;
      try{await Promise.race([video.play(),new Promise((_,reject)=>setTimeout(reject,3500))]);}catch{return {status:'PLAYBLOCKED'};}
      break;
    case 'youtube_seek':{
      if(!Number.isInteger(message.seconds)||Math.abs(message.seconds)>3600||!Number.isFinite(video.duration))return {status:'VIDEO'};
      video.currentTime=Math.max(0,Math.min(video.duration,video.currentTime+message.seconds));break;
    }
    case 'youtube_next':{
      const next=document.querySelector('#movie_player .ytp-next-button');
      if(!next||next.getAttribute('aria-disabled')==='true')return {status:'VIDEO'};
      next.click();break;
    }
    case 'youtube_fullscreen':fullscreen();break;
    default:return {status:'UNAVAILABLE'};
  }
  return {status:'OK'};
}
api.runtime.onMessage.addListener((request,sender,reply)=>{
  if(sender.id!==api.runtime.id)return false;
  handle(request).then(reply,()=>reply({status:'VIDEO'}));return true;
});
