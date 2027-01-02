'use strict';
const canvas=document.querySelector('canvas');
const pen=canvas.getContext('2d');
const tau=Math.PI*2;
const motion=matchMedia('(prefers-reduced-motion: reduce)');
const buttons=[...document.querySelectorAll('[data-audio]')];
const replies={listen:'Слушаю, сэр.',boot:'Отправил сигнал включения, сэр.',ok:'Выполняю, сэр.',low:'Тихий режим включён.',fine:'Все системы в норме, сэр.',online:'Компьютер на связи, сэр.'};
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
function showState(id){
  buttons.forEach(b=>{
    const selected=b.dataset.audio===id;
    b.classList.toggle('active',selected);b.setAttribute('aria-pressed',String(selected));
    const icon=b.querySelector('.play');if(icon)icon.textContent=selected?'Ⅱ':'▶';
  });
  document.querySelector('#sampleLabel').textContent=id==='listen'?'Остановить':'Послушать голос';
}
function stop(){if(current)current.pause();current=null;showState(null);}
buttons.forEach(b=>b.addEventListener('click',()=>{
  const id=b.dataset.audio;
  const same=b.classList.contains('active');stop();if(same)return;
  const audio=new Audio('voice/'+id+'.wav');current=audio;showState(id);
  const feedback=document.querySelector(id==='listen'?'#audioStatus':'.response');
  feedback.textContent='«'+replies[id]+'»';
  audio.addEventListener('ended',()=>{if(current===audio)stop();});
  audio.play().catch(()=>{if(current===audio){stop();feedback.textContent='Не удалось воспроизвести аудио. Повторите попытку.';}});
}));
showState(null);
