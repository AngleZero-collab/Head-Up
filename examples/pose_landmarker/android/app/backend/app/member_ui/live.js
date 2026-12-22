'use strict';
let live={},heartbeat,livePending=false,lastSummary=0,liveError=false,liveSearch='',liveFilter='',samples=new Map();
const liveLabels={monitoring:'監控中',online:'在線',offline:'離線',private:'未分享',unavailable:'待連線'};
function stopLive(){
 clearInterval(heartbeat);live={};samples.clear();liveError=false;liveSearch='';liveFilter='';
 $('presence').replaceChildren();document.removeEventListener('visibilitychange',tick);
}
function startLive(){
 lastSummary=Date.now();
 clearInterval(heartbeat);heartbeat=setInterval(tick,5000);
 document.addEventListener('visibilitychange',tick);tick();
}
function mergeLiveDays(base){
 const result=[...base],index=new Map(base.map((r,i)=>[r.user_id+'|'+r.date,i]));
 for(const [id,row] of Object.entries(live)){
  if(!row.day||!byId.has(id)||row.day<state.start||row.day>state.end)continue;
  const i=index.get(id+'|'+row.day),previous=result[i];
  if(!total(row)||previous&&total(previous)>total(row))continue;
  const d={...previous,user_id:id,date:row.day,live:true,safe:row.safe,warning:row.warning,danger:row.danger,unknown:row.unknown};
  if(i==null)result.push(d);else result[i]=d;
 }
 return result;
}
function demoLive(){
 const n=Math.floor(Date.now()/5000);
 return Object.fromEntries(members.slice(0,7).map((m,i)=>{
   const status=i<4?'monitoring':i<6?'online':'offline';
   const seen=Math.floor(Date.now()/1000)-(i===6?380:i);
   if(i>=4)return [m.id,{status,seen}];
   const angle=Math.round(18+12*Math.sin(n/3+i));
   const d=data.days.find(d=>d.user_id===m.id&&d.date===dateAgo(0));
   return [m.id,{...d,status,seen,day:dateAgo(0),safe:(d?.safe||0)+(n%600)*5000,warning:d?.warning||0,danger:d?.danger||0,unknown:d?.unknown||0,
     seconds:840+i*95+n%600*5,reading:{zone:angle>25?'DANGER':angle>15?'WARNING':'SAFE',angle,neck:angle-4,shoulder:i+1,distance:42-i*4}}];
 }));
}
async function tick(){
 if(document.hidden||livePending||(!key&&!demo)||!data)return;
 const rev=revision;
 livePending=true;
 const controller=new AbortController(),timer=setTimeout(()=>controller.abort(),9000);
 try{
  let incoming;
  if(demo)incoming=demoLive();
  else{
   const r=await fetch('/api/v1/live',{headers:{Authorization:'Bearer '+key},signal:controller.signal,cache:'no-store'});
   if(rev!==revision)return;
   if([401,403].includes(r.status))return logout('請重新登入。');
   if(!r.ok)throw Error();
   incoming=await r.json();
  }
  if(rev!==revision)return;
  if(!demo&&(Date.now()-lastSummary>=60000||Object.keys(incoming).some(id=>!byId.has(id)))){
   const fresh=await api('summary',range());if(rev!==revision)return;
   data=fresh;lastSummary=Date.now();
  }
  live=incoming;liveError=false;
  for(const [id,row] of Object.entries(live)){
    if(!row.reading){samples.delete(id);continue}
    const prev=samples.get(id)||[];
    if(prev.at(-1)?.seen!==row.seen)samples.set(id,[...prev,{seen:row.seen,angle:row.reading.angle}].slice(-16));
  }
  for(const id of samples.keys())if(!live[id])samples.delete(id);
 }catch{
   if(rev!==revision)return;
   liveError=true;live={};samples.clear();
 }finally{clearTimeout(timer);livePending=false}
 if(rev!==revision)return;
 $('connection').textContent=demo?'範例資料':liveError?'更新中斷':'即時連線';
 $('connection').className=demo||liveError?'demo':'';
 $('updated').textContent=liveError?'等待重新連線':'更新於 '+new Date().toLocaleTimeString('zh-TW',{hour12:false});
 prepare();renderPresence();
 if(!['overview','profile','members'].includes(state.page)||$('modal').open||$('export').disabled)return;
 if(!document.querySelector('#table')||document.activeElement?.matches('#board input,#board select')||!tip.hidden)return;
 const wrap=document.querySelector('.tablewrap'),x=wrap?.scrollLeft||0,y=wrap?.scrollTop||0;
 renderSummary();
 const table=document.querySelector('.tablewrap');if(table)table.scrollTo(x,y);
}
function liveCard(m){
 const v=live[m.id],r=v?.reading,s=liveError?'unavailable':v?.status||'private';
 const status=liveLabels[s],zone=r?readable(r.zone):'—',color=({SAFE:'good',WARNING:'warn',DANGER:'bad'})[r?.zone]||'muted';
 const time=v?.seen?new Date(v.seen*1000).toLocaleString('zh-TW',{month:'numeric',day:'numeric',hour:'2-digit',minute:'2-digit',second:'2-digit',hour12:false}):'—';
 const values=samples.get(m.id)?.map(d=>Math.abs(d.angle))||[];
 return `<article class="panel sensor"><div class="row">${person(m)}<b class="status ${s}">${status}</b></div>
 <div class="measure"><div><small>今日監控</small><strong>${v?.day?duration(total(v)):'—'}</strong></div><div><small>本次連續量測</small><strong>${s==='monitoring'&&r?duration(v.seconds*1000):'—'}</strong></div><div><small>姿勢</small><strong class="${color}">${zone}</strong></div></div>
 <div class="signal">${spark(values,'#4ed8f5','live'+members.indexOf(m))}<small>${values.length>1?'近期頭部角度':'等待更多量測'}</small></div>
 <div class="gauges">${[['頭部',r?.angle,'°'],['頸部',r?.neck,'°'],['肩膀',r?.shoulder,'°'],['視距',r?.distance,' cm']].map(([label,value,u])=>`<span>${label} <b>${value==null?'—':value+u}</b></span>`).join('')}</div>
 <div class="row"><small>最近回報 ${time}</small>${state.page==='live'?`<button class="link" data-person="${esc(m.id)}">個人分析 →</button>`:''}</div></article>`;
}
function renderPresence(){
 const host=$('presence');
 const counts=members.map(m=>live[m.id]?.status);
 const watching=counts.filter(s=>s==='monitoring').length;
 const connected=watching+counts.filter(s=>s==='online').length;
 const label=liveError?'即時資料暫時無法取得':`${connected} 位在線　·　${watching} 位監控中`;
 if(state.page==='overview'){
   host.innerHTML=`<button class="liveBanner">${icon('signal')} ${label}<span>即時監控 →</span></button>`;
   host.firstChild.onclick=()=>change({page:'live',member:''},true);
 }else if(state.page==='profile'&&byId.has(state.member)){
   host.innerHTML=liveCard(byId.get(state.member));
 }else if(state.page==='live'){
   if(!$('liveCards')){
     host.innerHTML=`<div class="liveControls"><b id="liveCount"></b><div class="filters"><input type="search" aria-label="搜尋即時成員" placeholder="搜尋姓名或信箱" id="liveSearch">
     <select id="liveFilter" aria-label="篩選在線狀態"><option value="">全部狀態</option>${Object.entries(liveLabels).slice(0,4).map(([value,text])=>`<option value="${value}">${text}</option>`).join('')}</select></div></div><div id="liveCards"></div><p class="liveNote">顯示已授權成員的最新回報。本次連續量測從最近一次穩定偵測開始，當日監控以成員裝置日期為準。頭部角度趨勢只保留本頁最近 16 次回報。</p>`;
     $('liveSearch').value=liveSearch;$('liveFilter').value=liveFilter;
     $('liveSearch').oninput=e=>{liveSearch=e.target.value;renderPresence()};
     $('liveFilter').onchange=e=>{liveFilter=e.target.value;renderPresence()};
   }
   $('liveCount').textContent=label;
   const list=members.filter(m=>(!liveFilter||liveFilter===(live[m.id]?.status||'private'))&&(name(m)+' '+m.email).toLowerCase().includes(liveSearch.trim().toLowerCase()));
   $('liveCards').innerHTML=list.map(liveCard).join('')||'<p class="empty">目前沒有符合的成員。</p>';
   host.querySelectorAll('[data-person]').forEach(btn=>btn.onclick=()=>change({page:'profile',member:btn.dataset.person},true));
 }else host.replaceChildren();
}
