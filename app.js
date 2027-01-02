'use strict';
const canvas=document.querySelector('.scope canvas');
const pen=canvas.getContext('2d');
const tau=Math.PI*2;
const motion=matchMedia('(prefers-reduced-motion: reduce)');
const buttons=[...document.querySelectorAll('[data-audio]')];
const replies={listen:'Слушаю, сэр.',boot:'Отправил сигнал включения, сэр.',ok:'Выполняю, сэр.',askantigravity:'Закрыть Антигравити? Скажите «подтверждаю».',low:'Тихий режим включён.',fine:'Все системы в норме, сэр.',online:'Компьютер на связи, сэр.',live:'Сэр, свет от Солнца доходит до Земли примерно за восемь минут.'};
let current=null,visible=true,frame=0,last=0;
function draw(t){
  pen.setTransform(1,0,0,1,500,500);
  pen.clearRect(-500,-500,1000,1000);
  function arc(radius,color,width=1,start=0,end=tau){
    pen.beginPath();pen.arc(0,0,radius,start,end);pen.strokeStyle=color;pen.lineWidth=width;pen.stroke();
  }
  function tick(a,r,len,color,width){
    pen.beginPath();pen.moveTo(Math.cos(a)*r,Math.sin(a)*r);pen.lineTo(Math.cos(a)*(r+len),Math.sin(a)*(r+len));
    pen.strokeStyle=color;pen.lineWidth=width;pen.stroke();
  }
  for(const r of [154,183,356,404,443])arc(r,'#30656999',1.4);
  for(let i=0;i<180;i++)tick(tau*i/180,406,i%15===0?29:i%5===0?18:8,i%15===0?'#88e6d8':'#36696e',2);
  for(let i=0;i<4;i++){
    const a=i*tau/4+t*.08;
    arc(377,'#50b9b4',3,a+.05,a+.48);arc(377,'#214c55',3,a+.52,a+1.5);
    arc(169,'#82f9e2',4,-a+.4,-a+1.33);
    tick(i*tau/4,436,22,'#91ffe6',4);
  }
  for(let i=0;i<320;i++){
    const a=tau*i/320;
    const w=Math.sin(a*3+t*.8)*Math.cos(a*5-t*.54)+Math.sin(13*a+t*.9)*.32;
    const peak=current?Math.cos(t*10+i*.12)*14+13:0;
    tick(a,260+w*33-peak*.5,25+44*Math.abs(w)+15*Math.sin(a*15+t)+peak,'rgba(108,251,223,'+(.55+.32*Math.sin(a*5-t))+')',2.8);
  }
  for(let k=0;k<22;k++){
    pen.beginPath();
    for(let i=0;i<=240;i++){
      const a=tau*i/240;
      const r=245+Math.sin(a*3+t*.7+k*.08)*49+Math.cos(a*7-t*.57+k*.075)*21+Math.sin(a*11+t+k*.12)*10;
      pen.lineTo(Math.cos(a)*r,Math.sin(a)*r);
    }
    pen.strokeStyle='rgba(104,238,208,'+(.08+.28*k/22)+')';pen.lineWidth=1.6;pen.stroke();
  }
}
function refresh(time){
  frame=0;
  if(!visible||document.hidden)return;
  if(time-last>45||motion.matches){last=time;draw(motion.matches?1:time/1000);}
  if(!motion.matches)frame=requestAnimationFrame(refresh);
}
function restart(){cancelAnimationFrame(frame);last=-100;refresh(performance.now());}
new IntersectionObserver(items=>{visible=items[0].isIntersecting;restart();}).observe(canvas);
motion.addEventListener('change',restart);document.addEventListener('visibilitychange',restart);restart();
// Peak levels sampled at equal intervals from voice/live.wav.
const levels=[0,14,25,33,32,86,92,96,97,76,59,32,37,32,46,64,89,89,71,22,100,87,25,30,32,26,83,83,81,61,58,27,29,70,74,29,94,98,67,20,19,77,79,75,57,75,69,28,22,79,84,68,33,38,69,70,66,65,66,75,73,67,9,65,69,76,57,60,71,96,94,69,60,72,73,55,32,62,93,85,42,55,72,78,70,31,30,56,63,58,58,59,59,56,54,50,48,40,30,10,24,19,11,4,1,0,0,0,0];
const wave=document.querySelector('#wave').getContext('2d');
const remaining=document.querySelector('#time');
function drawWave(progress=0,seconds=4){
  wave.clearRect(0,0,872,120);
  wave.lineWidth=5;
  wave.lineCap='round';
  levels.forEach((level,i)=>{
    const x=8*i+4,h=1+level/2;
    wave.strokeStyle=i<levels.length*progress?'#7cffd9':'#558f91';
    wave.beginPath();
    wave.moveTo(x,60-h);
    wave.lineTo(x,60+h);
    wave.stroke();
  });
  remaining.textContent='0:0'+Math.max(0,Math.ceil(seconds));
}
function showState(id){
  buttons.forEach(b=>{
    const selected=b.dataset.audio===id;
    b.classList.toggle('active',selected);
    b.setAttribute('aria-pressed',String(selected));
  });
  document.querySelector('#sampleLabel').textContent=id==='listen'?'Остановить':'Послушать приветствие';
  document.querySelector('.listen').setAttribute('aria-label',id==='listen'?'Остановить приветствие':'Послушать приветствие');
  document.querySelector('.play-live').setAttribute('aria-label',id==='live'?'Остановить пример синтеза':'Послушать пример синтеза на ПК');
  document.querySelector('#clipStatus').textContent=id==='live'?'Играет пример':'';
  drawWave();
}
function stop(){
  if(current)current.pause();
  current=null;
  showState(null);
}
buttons.forEach(b=>b.addEventListener('click',()=>{
  const id=b.dataset.audio;
  const same=b.classList.contains('active');
  stop();
  if(same)return;
  const audio=new Audio('voice/'+id+'.wav');
  current=audio;
  showState(id);
  const feedback=document.querySelector(id==='listen'?'#audioStatus':id==='live'?'#clipStatus':'.response');
  if(id==='live'){
    audio.addEventListener('timeupdate',()=>{
      if(current===audio&&audio.duration)drawWave(audio.currentTime/audio.duration,audio.duration-audio.currentTime);
    });
  }else{
    feedback.textContent='«'+replies[id].replace(/«/g,'„').replace(/»/g,'“')+'»';
  }
  audio.addEventListener('ended',()=>{if(current===audio)stop();});
  function failed(){
    if(current!==audio)return;
    stop();
    if(id==='listen')document.querySelector('#sampleLabel').textContent='Повторить воспроизведение';
    feedback.textContent='Не удалось воспроизвести аудио. Повторите попытку.';
  }
  audio.addEventListener('error',failed);
  audio.play().catch(failed);
}));
showState(null);

const menu=document.querySelector('#menu');
const nav=document.querySelector('#nav');
function toggleMenu(open){
  menu.setAttribute('aria-expanded',String(open));
  menu.textContent=open?'Закрыть':'Меню';
}
menu.addEventListener('click',()=>toggleMenu(menu.getAttribute('aria-expanded')!=='true'));
nav.addEventListener('click',()=>toggleMenu(false));
document.addEventListener('keydown',e=>{
  if(e.key==='Escape'&&menu.getAttribute('aria-expanded')==='true'){
    toggleMenu(false);
    menu.focus();
  }
});
