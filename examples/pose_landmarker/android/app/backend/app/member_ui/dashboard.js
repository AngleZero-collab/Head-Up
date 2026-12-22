'use strict';
const $ = id => document.getElementById(id);
const esc = value => String(value ?? '').replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const icons = {
 signal:'M1 12h5l4-9 4 18 4-9h5',
 grid:'M3 3h7v7H3zM14 3h7v7h-7zM3 14h7v7H3zM14 14h7v7h-7z',
 group:'M15 21v-2a5 5 0 0 0-5-5H7a5 5 0 0 0-5 5v2M12.5 7a4 4 0 1 1-8 0 4 4 0 0 1 8 0M16 3a4 4 0 0 1 0 8M18 14q4 1 4 6',
 list:'M5 4h14v17H5zM9 2h6v4H9zM9 11h6M9 15h6',
 help:'M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0M9 9a3 3 0 1 1 4 3q-1 0-1 2M12 17h.01',
 logout:'M10 4H4v16h6M9 12h12m-5-5 5 5-5 5', refresh:'M20 11a8 8 0 0 0-14-4L3 10m0-6v6h6M4 13a8 8 0 0 0 14 4l3-3m0 6v-6h-6',
 download:'M12 3v12m-5-5 5 5 5-5M4 16v5h16v-5',calendar:'M3 5h18v16H3zM3 10h18M7 3v4m10-4v4',
 close:'M6 6l12 12M18 6 6 18',search:'M17 10a7 7 0 1 1-14 0 7 7 0 0 1 14 0M15 15l6 6',
 time:'M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0M12 6v6l4 2',
 safe:'M12 2 4 5v6q0 7 8 11 8-4 8-11V5zM8.5 12l2.5 2.5 5-5',
 bell:'M3 17h18l-2-4V9a7 7 0 0 0-14 0v4zM10 20q2 3 4 0',
};
const icon = key => `<svg viewBox="0 0 24 24" class="icon" aria-hidden="true"><path d="${icons[key]}"/></svg>`;
document.querySelectorAll('[data-icon]').forEach(b=>b.insertAdjacentHTML('afterbegin',icon(b.dataset.icon)));
document.querySelectorAll('.brand').forEach(b=>b.innerHTML='<svg viewBox="0 0 40 40" aria-hidden="true"><rect width="40" height="40" rx="12" fill="#4ed8f5"/><path d="M11 10v20m18-20v20M11 24C17 17 23 23 29 13" stroke="#082339" fill="none" stroke-width="3.6" stroke-linecap="round"/><circle cx="29" cy="9" r="4" fill="white"/></svg>Head Up');
const zoneKeys=['safe','warning','danger','unknown'], zoneNames=['安全','提醒','危險','未辨識'];
const colors=['#39d6ae','#ffbc62','#ff737c','#657693'];
const roles={admin:'系統管理員',family_manager:'家庭管理員',guest:'訪客',user:'一般成員',family_member:'家庭成員'};
const tiers={admin:'管理員',family:'家庭',guest:'訪客',individual:'個人'};
const titles={overview:'數據總覽',members:'成員名冊',profile:'成員分析',records:'紀錄查詢',live:'即時監控'};
const kinds={sample:'逐筆量測',aggregate:'監控統計',report:'日報批次'};
const defaultState=()=>({page:'overview',range:'7',start:dateAgo(6),end:dateAgo(0),member:'',kind:'aggregate',zone:'',query:'',sort:'duration',pageNo:0});
const dateKey=d=>[d.getFullYear(),pad(d.getMonth()+1),pad(d.getDate())].join('-');
const pad=v=>String(v).padStart(2,'0');
function dateAgo(n){const d=new Date();d.setDate(d.getDate()-n);return dateKey(d)}
function shift(s,n){const d=new Date(s+'T12:00:00');d.setDate(d.getDate()+n);return dateKey(d)}
const fmt=n=>Number(n).toLocaleString('zh-TW',{maximumFractionDigits:2});
const ratio=(a,b)=>b?(a*100/b).toFixed(1)+'%':'—';
const total=d=>d.safe+d.warning+d.danger+d.unknown;
const valid=d=>total(d)-d.unknown;
const safety=d=>ratio(d.safe,valid(d));
function duration(ms,compact=false){
 if(ms==null)return '—';
 const sec=Math.floor(ms/1000), h=Math.floor(sec/3600),m=Math.floor(sec%3600/60);
 if(compact)return h?`${h}h ${pad(m)}m`:m?m+' 分':fmt(ms/1000)+' 秒';
 return `${pad(h)}:${pad(m)}:${pad(sec%60)}`+(ms%1000?'.'+String(ms%1000).padStart(3,'0'):'');
}
function clock(r){return new Date(r.timestamp_ms+r.offset_minutes*60000).toISOString().slice(11,23)}
const name=m=>m.display_name||m.email.split('@')[0];
const tone=m=>['#4ed8f5','#baabff','#ffbc62','#39d6ae','#fd92ad'][members.indexOf(m)%5];
let state=defaultState(), historyStack=[],data=null,members=[],byId=new Map(),days=[],memberRows=[],daily=[],items=[],rows=[];
let key='',demo=false,revision=0,expiry,toastTimer,loaded='',recordCount=0;
const pageSize=20;
const tip=document.createElement('div');tip.id='tip';tip.hidden=true;document.body.append(tip);
function toast(msg){$('snack').textContent=msg;$('snack').hidden=false;clearTimeout(toastTimer);toastTimer=setTimeout(()=>$('snack').hidden=true,3800)}
function dialog(title,html){
 $('dialogTitle').textContent=title;$('dialogBody').innerHTML=html;$('modal').showModal();
}
$('close').onclick=()=>$('modal').close();
$('modal').onclose=()=>$('dialogBody').replaceChildren();
$('guide').onclick=()=>dialog('資料怎麼看？',`
 <h3>監控時長</h3><p>依成員裝置的紀錄日期加總安全、提醒、危險與未辨識秒數。只計 Head Up 監控時間，不代表全天螢幕時間。表格時間以時、分、秒顯示。</p>
 <h3>同日多個來源</h3><p>同一成員同一天優先使用監控統計，缺少統計時以已分享的量測時長估計。部分分享只代表已收到的時段。日報可有多筆批次，沒有時長時以「—」表示。</p>
 <h3>安全姿勢占比</h3><p>用安全秒數除以可辨識的總秒數。提醒時長為姿勢狀態，提醒次數為實際通知，兩者分開統計。活躍成員指期間內有正數監控時長的成員。</p>
 <h3>逐筆量測</h3><p>正式帳號可從新版 App「設定 → 資料管理 → 分享明細」單次分享或移除。只有系統管理員可查詢。家庭管理員僅能查詢自己家庭的統計和日報。</p>
 <h3>匯出範圍</h3><p>總覽與名冊匯出符合篩選的成員，成員分析匯出每日統計，紀錄查詢匯出目前條件下的全部頁面。請妥善保管匯出檔。</p>`);
try{localStorage.removeItem('headup_admin_token')}catch{}
function logout(message=''){
 stopLive();
 ++revision;clearTimeout(expiry);key='';demo=false;data=null;loaded='';
 members=[];days=[];daily=[];memberRows=[];items=[];rows=[];byId.clear();historyStack=[];
 state=defaultState();$('modal').close();tip.hidden=true;tip.replaceChildren();$('snack').hidden=true;
 for(const id of ['board','heading','subhead','identity','initial','role','notice','dialogBody'])$(id).replaceChildren();
 $('shell').hidden=true;$('gate').hidden=false;$('login').reset();$('loginError').textContent=message;
 if(location.hash)history.replaceState(null,'',location.pathname);
}
async function start(user){
 $('gate').hidden=true;$('shell').hidden=false;
 $('identity').textContent=user.display_name||roles[user.role];
 $('initial').textContent=$('identity').textContent.slice(0,1);
 $('role').textContent=roles[user.role];
 $('connection').textContent=demo?'範例資料':'資料庫連線';
 $('connection').className=demo?'demo':'';
 $('logout').title=demo?'返回登入':'登出';
 await refresh();
 if(key||demo)startLive();
}
$('logout').onclick=()=>logout();
$('login').onsubmit=async e=>{
 e.preventDefault();const form=e.target;
 for(const b of form.querySelectorAll('button'))b.disabled=true;
 $('loginError').textContent='登入中…';
 try{
   const r=await fetch('/api/v1/auth/login',{method:'POST',body:new URLSearchParams({username:form.elements.email.value.trim(),password:form.elements.password.value})});
   if(!r.ok)throw Error('登入失敗，請確認信箱和密碼。');
   const user=await r.json();
   if(!['admin','family_manager'].includes(user.role))throw Error('此帳號沒有管理員權限。');
   const status=await fetch('/api/v1/auth/email/status',{headers:{Authorization:'Bearer '+user.access_token},cache:'no-store'});
   if(!status.ok)throw Error('暫時無法確認帳號狀態。');
   const mail=await status.json();
   if(mail.required&&!mail.verified){
     $('loginError').textContent='請先完成信箱驗證。';
     emailDialog(user);
   }else await enter(user);
 }catch(err){$('loginError').textContent=err.message}
 finally{form.elements.password.value='';for(const b of form.querySelectorAll('button'))b.disabled=false}
};
async function enter(user){
 key=user.access_token;$('login').reset();expiry=setTimeout(()=>logout('登入已過期，請重新登入。'),user.expires_in*1000);
 await start(user);
}
$('forgot').onclick=()=>emailDialog(null);
function emailDialog(user){
 const purpose=user?'email':'password';
 dialog(user?'驗證管理員信箱':'重設密碼',
  '<form id="dateForm">'+(user?'<p>請先寄送驗證碼到已登入帳號的信箱。</p>':'<label>電子信箱<input type="email" required name="email" autocomplete="username"></label>')+
  '<button type="button" id="sendMail">寄送驗證碼</button><p id="mailMessage" role="status"></p>'+
  '<label>8 位數驗證碼<input name="code" autocomplete="one-time-code" inputmode="numeric" required pattern="[0-9]{8}"></label>'+
  (user?'':'<label>新密碼<input name="password" type="password" required minlength="8" maxlength="128" autocomplete="new-password"></label>')+
  '<button class="primary">確認</button></form>');
 const form=$('dateForm'),message=$('mailMessage');
 async function submit(send){
  if(!user&&!form.elements.email.reportValidity())return;
  const headers={'Content-Type':'application/json'},body=user?{}:{email:form.elements.email.value.trim()};
  if(user)headers.Authorization='Bearer '+user.access_token;
  if(!send){body.code=form.elements.code.value;if(!user)body.password=form.elements.password.value}
  for(const b of form.querySelectorAll('button'))b.disabled=true;
  try{
   const path=send?'request':user?'verify':'reset';
   const r=await fetch('/api/v1/auth/'+purpose+'/'+path,{method:'POST',headers,body:JSON.stringify(body)});
   if(!form.isConnected||!$('modal').open)return;
   if(!r.ok)throw Error(r.status===503?'尚未設定寄信服務。':r.status===429?'請稍候再試。':'請檢查驗證碼、信箱或有效時間。');
   if(send){message.textContent=user?'請到信箱收取驗證碼。':'若此信箱已驗證，將會收到重設碼。';return}
   $('modal').close();
   if(user)await enter(user);else $('loginError').textContent='密碼已更新，請重新登入。';
  }catch(e){message.textContent=e.message}
  finally{for(const b of form.querySelectorAll('button'))b.disabled=false}
 }
 $('sendMail').onclick=()=>submit(true);form.onsubmit=e=>{e.preventDefault();submit(false)};
}
async function api(route,params){
 const version=revision;
 const r=await fetch('/api/v1/analytics/'+route+'?'+new URLSearchParams(params),{headers:{Authorization:'Bearer '+key},cache:'no-store'});
 if(version!==revision)throw Error('查詢條件已變更。');
 if(r.status===401||r.status===403){logout('權限不足或登入已過期，請重新登入。');throw Error('請重新登入。')}
 if(!r.ok)throw Error('查詢失敗，請檢查連線並重新整理。');
 return r.json();
}
function range(){return {start:state.start,end:state.end}}
function change(patch,push=false){
 if(push) historyStack.push({...state,scroll:window.scrollY});
 state={...state,pageNo:0,hour:null,...patch};
 if(push)window.scrollTo(0,0);
 refresh();
}
$('back').onclick=async()=>{state=historyStack.pop()||defaultState();await refresh();window.scrollTo(0,state.scroll||0)};
document.querySelectorAll('[data-page]').forEach(b=>b.onclick=()=>{
 historyStack=[];window.scrollTo(0,0);
 change({page:b.dataset.page,query:'',member:'',kind:'aggregate',zone:''});
});
$('ranges').onclick=e=>{
 const n=e.target.dataset.range;if(!n)return;
 change({range:n,start:n==='all'?'1970-01-01':dateAgo(+n-1),end:dateAgo(0)});
};
$('dates').onclick=()=>{
 dialog('選擇日期範圍',`<form id="dateForm"><label>開始日期<input type="date" required min="1970-01-01" max="2100-12-31" name="from" value="${state.start}"></label><label>結束日期<input type="date" name="to" min="1970-01-01" max="2100-12-31" required value="${state.end}"></label><button class="primary">套用日期</button></form>`);
 $('dateForm').onsubmit=e=>{e.preventDefault();const start=e.target.from.value,end=e.target.to.value;
 if(start>end)return toast('開始日期不可晚於結束日期。');
 $('modal').close();change({range:'custom',start,end})};
};
$('refresh').onclick=()=>refresh(true);
function sum(list){
 const r={safe:0,warning:0,danger:0,unknown:0,reminders:0,corrections:0,recovery:0,points:0,reports:0,aggregates:0,samples:0,slouches:0,exp:0,intercept_sum:0};
 const keys=Object.keys(r),active=new Set();let last='',longest=0;
 for(const d of list){
   for(const k of keys)r[k]+=Number(d[k]||0);
   if(total(d)>0)active.add(d.user_id);
   if(d.date>last)last=d.date;
   longest=Math.max(longest,d.longest||0);
 }
 return {...r,active:active.size,last,longest,live:list.some(d=>d.live),timed:r.aggregates+r.samples>0||list.some(d=>d.live)};
}
function group(list,field){
 const map=new Map();
 for(const row of list){const k=row[field];if(!map.has(k))map.set(k,[]);map.get(k).push(row)}
 return map;
}
function prepare(){
 members=data.members;byId=new Map(members.map(m=>[m.id,m]));
 const source=mergeLiveDays(data.days);
 const sets=group(source,'user_id');
 memberRows=members.map(m=>({m,...sum(sets.get(m.id)||[])}));
 days=state.member?sets.get(state.member)||[]:source;
 daily=[...group(days,'date')].map(([date,values])=>({date,...sum(values)})).sort((a,b)=>b.date.localeCompare(a.date));
}
function renderTop(){
 const page=state.page,m=byId.get(state.member);
 document.querySelector('.controls').hidden=page==='live';
 document.querySelectorAll('[data-page]').forEach(b=>b.classList.toggle('active',b.dataset.page===(page==='profile'?'members':page)));
 document.querySelectorAll('[data-range]').forEach(b=>b.classList.toggle('active',b.dataset.range===state.range));
 $('dates').classList.toggle('active',state.range==='custom');
 $('back').hidden=!historyStack.length;$('crumb').textContent=titles[page];
 $('heading').textContent=page==='profile'&&m?name(m):titles[page];
 const who=m?m.email:members.length+' 位成員';
 const period=state.range==='all'?'全部日期':state.start===state.end?state.start:state.start+' 至 '+state.end;
 $('subhead').textContent=page==='live'?who+'  ·  每 5 秒更新，超過 30 秒未回報即顯示離線':who+'  ·  '+period;
}
async function refresh(force=false){
 const rev=++revision;tip.hidden=true;$('notice').textContent='';$('export').disabled=true;
 $('board').innerHTML='<div class="empty">正在載入資料…</div>';
 try{
  const cache=JSON.stringify(range());
  if(force||loaded!==cache){
    const result=demo?previewData(range()):await api('summary',range());
    if(rev!==revision)return;
    data=result;loaded=cache;$('updated').textContent='更新於 '+new Date().toLocaleTimeString('zh-TW',{hour12:false});
  }
  if(!data.can_read_samples&&state.kind==='sample')state.kind='aggregate';
  prepare();renderTop();
  renderPresence();
  if(state.page==='records')await renderRecords(rev);
  else if(state.page==='live')$('board').replaceChildren();
  else renderSummary();
  if(rev===revision)$('export').disabled=false;
 }catch(err){
   if(rev!==revision)return;
   $('board').replaceChildren();$('notice').textContent=err.message+' 請點右上角重新整理。';
 }
}

function spark(values,color,id,cover=false){
 if(!values.some(Number)||values.length<2)return '';
 const max=Math.max(...values),w=cover?480:104,h=cover?178:38;
 const dots=values.map((v,i)=>[i*w/(values.length-1),h-5-v/max*(h-12)]);
 let d='M'+dots[0].join(' ');
 for(let i=1;i<dots.length;i++){
   const [x,y]=dots[i], [p,q]=dots[i-1], cx=(x+p)/2;
   d+=` C${cx} ${q} ${cx} ${y} ${x} ${y}`;
 }
 return `<svg viewBox="0 0 ${w} ${h}" class="${cover?'':'spark'}" preserveAspectRatio="none" aria-hidden="true">
 <defs><linearGradient id="${id}" x2="0" y2="1"><stop stop-color="${color}" stop-opacity=".35"/><stop offset="1" stop-color="${color}" stop-opacity=".01"/></linearGradient></defs>
 <path d="${d} L${w} ${h}H0Z" fill="url(#${id})"/><path d="${d}" fill="none" stroke="${color}" stroke-width="${cover?3:2}"/>
 ${cover?dots.map(([x,y])=>`<circle cx="${x}" cy="${y}" r="5" stroke="#0d2638" stroke-width="3" fill="${color}"/>`).join(''):''}</svg>`;
}
$('illustration').innerHTML=spark([1,2,1.8,4,3.5,6,3.8,6.7,7,10],'#4ed8f5','cover',true);
function chartDays(){
 if(!daily.length)return [];
 const start=state.range==='all'?daily.at(-1).date:state.start, end=state.range==='all'?daily[0].date:state.end;
 const n=Math.round((Date.parse(end)-Date.parse(start))/86400000)+1;
 const size=Math.max(1,Math.ceil(n/31)),result=[];
 const sets=new Map();
 for(const d of days){
   const k=Math.floor((Date.parse(d.date)-Date.parse(start))/86400000/size);
   if(!sets.has(k))sets.set(k,[]);sets.get(k).push(d);
 }
 for(let i=0;i<n;i+=size){
  result.push({start:shift(start,i),end:shift(start,Math.min(n-1,i+size-1)),...sum(sets.get(i/size)||[])});
 }
 return result;
}
function kpis(all,series,profile){
 const t=total(all),hr=Math.floor(t/3600000),min=Math.floor(t%3600000/60000);
 const time=!all.timed?'—':hr?`${hr}<em>時</em>${min}<em>分</em>`:min?`${min}<em>分</em>${Math.floor(t%60000/1000)}<em>秒</em>`:`${fmt(t/1000)}<em>秒</em>`;
 const card=(label,glyph,color,value,caption,calc)=>`<div class="stat" style="--accent:${color}"><div class="overview-label"><i>${icon(glyph)}</i>${label}</div>
 <div class="value">${value}</div><small>${caption}</small>${spark(series.map(calc),color,'spark'+glyph)}</div>`;
 return `<div class="stats">
 ${profile?card('監控天數','calendar','#4ed8f5',daily.filter(d=>total(d)>0).length+'<em>天</em>','有時長的日期',d=>Number(total(d)>0)):
 card('活躍成員','group','#4ed8f5',all.active+`<em> / ${members.length} 人</em>`,'期間有監控紀錄',d=>d.active)}
 ${card('累計監控','time','#b09bff',time,'含未辨識時段',total)}
 ${card('安全姿勢占比','safe',colors[0],safety(all),'依可辨識時長',d=>valid(d)?d.safe/valid(d):0)}
 ${card('姿勢提醒','bell',colors[1],all.aggregates?fmt(all.reminders)+'<em>次</em>':'—',all.aggregates?'成功調整 '+fmt(all.corrections)+' 次':'未提供統計',d=>d.reminders)}
 </div>`;
}
const dot=i=>`<i class="dot" style="color:${colors[i]}"></i>`;
function plots(all,series){
 const t=total(all),peak=Math.max(...series.map(total),0);
 const unit=peak>=3600000?3600000:peak>=60000?60000:1000;
 const label=unit===3600000?'時':unit===60000?'分':'秒';
 const step=Math.max(1,Math.ceil(peak/unit/4)),top=step*4*unit;
 const ticks=Array.from({length:5},(_,i)=>`<div class="gridline" style="bottom:${i*25}%"><span>${i*step}${label}</span></div>`).join('');
 const bars=series.map((d,i)=>{
  const value=total(d);
  const title=(d.start===d.end?d.start:d.start+' – '+d.end)+' '+(d.timed?duration(value):'無監控時長');
  const show=i%Math.ceil(series.length/7)===0;
  return `<button class="bar" data-bar="${i}" aria-label="${title}">
   <span class="stack" style="height:${100*value/top}%">${zoneKeys.map((k,j)=>d[k]?`<i style="--c:${colors[j]};height:${100*d[k]/value}%"></i>`:'').join('')}</span>
   ${show?`<small>${d.start.slice(5).replace('-','/')}</small>`:''}</button>`;
 }).join('');
 let pos=0;
 const segments=zoneKeys.map((k,i)=>{
   const from=pos;pos+=100*all[k]/(t||1);
   return all[k]?`${colors[i]} ${from}% ${pos}%`:'';
 }).filter(Boolean).join(',');
 const legend=zoneNames.map((z,i)=>`<span>${dot(i)}${z}</span>`).join('');
 const list=zoneKeys.map((k,i)=>`<li title="${duration(all[k])} · ${ratio(all[k],t)}"><span>${dot(i)}${zoneNames[i]}</span><b>${all.timed?duration(all[k],true):'—'}</b></li>`).join('');
 return `<div class="plots">
 <section class="panel"><div class="cardhead"><h2>監控時長趨勢</h2><div class="legend">${legend}</div></div>
 ${peak?`<div class="plot"><div class="chart">${ticks}<div class="columns">${bars}</div></div><small>選取長條查看期間明細${series[0].end!==series[0].start?' · 長區間依日期分組':''}</small></div>`:
 '<div class="empty">這段期間尚無監控時長<br>可切換日期，或先從 App 同步統計。</div>'}
 </section>
 <section class="panel"><div class="cardhead"><h2>姿勢時間分布</h2><small>占總監控時長</small></div>
 <div class="breakdown"><div class="ring" style="background:${t?'conic-gradient('+segments+')':'#24344b'}"><div><b>${ratio(valid(all),t)}</b><small>可辨識占比</small></div></div>
 <ul>${list}</ul></div></section></div>`;
}
function openPeriod(d){
 const kind=d.samples?'sample':d.aggregates?'aggregate':'report';
 change({page:'records',kind,zone:'',range:'custom',start:d.start,end:d.end},true);
}
function bindBars(series){
 document.querySelectorAll('.bar').forEach(node=>{
  const day=series[+node.dataset.bar];
  node.onclick=()=>openPeriod(day);
  node.onpointerenter=node.onfocus=()=>{
   const b=node.getBoundingClientRect();
   tip.innerHTML='<b>'+node.getAttribute('aria-label')+'</b>'+zoneKeys.map((k,j)=>`<div><span>${dot(j)} ${zoneNames[j]}</span>${day.timed?duration(day[k]):'—'}</div>`).join('');
   tip.hidden=false;tip.style.left=Math.max(5,Math.min(b.left+b.width/2-tip.offsetWidth/2,innerWidth-tip.offsetWidth-6))+'px';
   tip.style.top=Math.max(4,b.top-tip.offsetHeight+20)+'px';
  };
  node.onpointerleave=node.onblur=()=>tip.hidden=true;
 });
}
window.addEventListener('scroll',()=>tip.hidden=true,{passive:true});
const person=m=>`<div class="person"><span class="avatar" style="--av:${tone(m)}">${esc(name(m).slice(0,1))}</span><div><b>${esc(name(m))}</b><small>${esc(m.email)}</small></div></div>`;
const meter=d=>valid(d)?`<span class="meter"><i style="width:${100*d.safe/valid(d)}%"></i></span>${safety(d)}`:'—';
const timing=d=>d.timed?duration(total(d)):'—';
const heading=labels=>'<thead><tr>'+labels.map(label=>'<th>'+label+'</th>').join('')+'</tr></thead>';
function table(labels,body,count,empty){
 const n=state.pageNo,pages=Math.ceil(count/pageSize);
 $('table').innerHTML=body?`<div class="tablewrap"><table>${heading(labels)}<tbody>${body}</tbody></table></div>
 <div class="pagers"><span>共 ${fmt(count)} 筆</span><div class="row">
 <button data-p="0" ${n===0?'disabled':''}>首頁</button><button data-p="${n-1}" ${n===0?'disabled':''}>上一頁</button>
 ${n+1} / ${pages}
 <button data-p="${n+1}" ${n+1>=pages?'disabled':''}>下一頁</button><button data-p="${pages-1}" ${n+1>=pages?'disabled':''}>末頁</button></div></div>`:
 `<div class="empty">${empty}</div>`;
 $('table').querySelectorAll('[data-p]').forEach(btn=>btn.onclick=()=>{
    state.pageNo=+btn.dataset.p;
    if(state.page==='records')refresh();else renderTable();
 });
}
function memberFilters(){return `<div class="filters"><label class="search">${icon('search')}<input id="search" placeholder="搜尋姓名或信箱" aria-label="搜尋姓名或信箱" value="${esc(state.query)}"></label>
 <select id="sort" aria-label="成員排序"><option value="duration">監控時長 ↓</option><option value="safety">安全占比 ↓</option><option value="last">最近紀錄 ↓</option><option value="name">依姓名</option></select></div>`}
function rosterCharts(all,series){
 const rolesList=['一般成員','家庭管理員','訪客','系統管理員'];
 const counts=[0,0,0,0];
 for(const m of members)counts[({admin:3,guest:2,family_manager:1})[m.role]||0]++;
 let pos=0;
 const gradient=counts.map((n,i)=>{
   const start=pos;pos+=100*n/(members.length||1);
   return n?`${colors[i]} ${start}% ${pos}%`:'';
 }).filter(Boolean).join(',');
 const peak=Math.max(1,...series.map(d=>d.slouches));
 const bars=series.map((d,i)=>{
   const label=d.start+(d.end!==d.start?' 至 '+d.end:'')+' · '+(d.reports?d.slouches+' 次':'未提供');
   return `<button data-report="${i}" aria-label="${label}" title="${label}" ${d.reports?'':'disabled'}><i style="height:${d.slouches*100/peak}%"></i>${i%Math.ceil(series.length/7)?'':'<small>'+d.start.slice(5).replace('-','/')+'</small>'}</button>`;
 }).join('');
 return `<div class="plots"><section class="panel"><div class="cardhead"><h2>姿勢不良次數趨勢</h2><small>${fmt(all.reports)} 批日報</small></div>
 ${all.reports?`<div class="hours roster">${bars}</div><p class="note">累計 ${fmt(all.slouches)} 次　·　每批平均 AI 介入率 ${ratio(all.intercept_sum,all.reports)}　·　選取長條查看日報</p>`:'<div class="empty">期間內尚無日報批次</div>'}</section>
 <section class="panel"><div class="cardhead"><h2>帳號分布</h2></div><div class="breakdown"><div class="ring" style="background:${gradient?'conic-gradient('+gradient+')':'#24344b'}"><div><b>${members.length}</b><small>成員總數</small></div></div>
 <ul>${rolesList.map((v,i)=>`<li><span>${dot(i)}${v}</span><b>${counts[i]}</b></li>`).join('')}</ul></div></section></div>`;
}
function renderSummary(){
 const profile=state.page==='profile',series=chartDays(),all=sum(days);
 const details=profile?`<section class="panel"><div class="cardhead"><h2>每日統計</h2><button id="showRecords" class="link">查詢全部明細 →</button></div>
 <p class="note">最長連續安全 ${all.aggregates?duration(all.longest*1000):'—'}　·　提醒後改善率 ${ratio(all.corrections,all.reminders)}　·　平均恢復 ${all.corrections?fmt(all.recovery/all.corrections)+' 秒':'—'}　·　姿勢不良 ${all.reports?all.slouches+' 次':'—'}　·　寵物經驗 ${all.reports?all.exp:'—'}</p>`:
 `<section class="panel"><div class="cardhead"><h2>成員數據<small>${members.length} 人</small></h2>${memberFilters()}</div>`;
 $('board').innerHTML=(state.page==='members'?rosterCharts(all,series):kpis(all,series,profile)+plots(all,series))+details+'<div id="table"></div></section>';
 document.querySelectorAll('[data-report]').forEach(btn=>btn.onclick=()=>{
    const d=series[+btn.dataset.report];
    change({page:'records',kind:'report',zone:'',range:'custom',start:d.start,end:d.end},true);
 });
 bindBars(series);
 if(profile)$('showRecords').onclick=()=>change({page:'records',kind:all.samples?'sample':all.aggregates?'aggregate':'report',zone:''},true);
 else{
   $('sort').value=state.sort;
   $('sort').onchange=e=>{state.sort=e.target.value;state.pageNo=0;renderTable()};
   $('search').oninput=e=>{state.query=e.target.value;state.pageNo=0;renderTable()};
 }
 renderTable();
}
function renderTable(){
 const profile=state.page==='profile',q=state.query.trim().toLowerCase();
 const score=d=>valid(d)?d.safe/valid(d):-1;
 const sort={duration:(a,b)=>total(b)-total(a),safety:(a,b)=>score(b)-score(a),last:(a,b)=>b.last.localeCompare(a.last),name:(a,b)=>name(a.m).localeCompare(name(b.m),'zh-TW')};
 items=profile?daily:memberRows.filter(d=>(name(d.m)+' '+d.m.email).toLowerCase().includes(q)).sort(sort[state.sort]);
 const start=state.pageNo*pageSize;
 const body=items.slice(start,start+pageSize).map((d,i)=>`<tr data-open="${i+start}"><td>${profile?d.date:person(d.m)}</td>
 <td>${profile?(d.live?'即時監控':d.aggregates?'監控統計':d.samples?'量測估計':'僅日報'):esc(roles[d.m.role]||d.m.role)}</td>
 <td>${timing(d)}</td><td>${meter(d)}</td><td>${d.aggregates?fmt(d.reminders):'—'}</td>
 <td>${profile?(d.aggregates?fmt(d.corrections):'—'):d.last||'—'}</td>
 <td>${profile?fmt(d.samples+d.aggregates+d.reports):d.reports?fmt(d.slouches):'—'}</td>
 <td><button class="link">${profile?'明細':'查看'} →</button></td></tr>`).join('');
 table(profile?['日期','來源','監控時長','安全占比','提醒','成功調整','紀錄筆數','']:['成員','角色','監控時長','安全占比','提醒次數','最近紀錄','姿勢不良',''],body,items.length,q?'沒有符合的成員':'此期間尚無資料，請調整日期或同步紀錄。');
 $('table').querySelectorAll('tr[data-open]').forEach(tr=>tr.onclick=()=>{
  const d=items[+tr.dataset.open];
  if(profile)openPeriod({...d,start:d.date,end:d.date});
  else change({page:'profile',member:d.m.id},true);
 });
}

const labels={
 sample_id:'量測編號',id:'紀錄編號',record_date:'日期',user_id:'成員編號',
 timestamp_ms:'量測時間戳 (ms)',offset_minutes:'UTC 時差 (分)',duration_ms:'時長 (ms)',zone:'姿勢狀態',angle:'頭部角度 (°)',raw_angle:'原始角度 (°)',neck_flexion:'頸部角度 (°)',shoulder_balance:'肩膀角度 (°)',screen_distance_cm:'視距 (cm)',confidence:'偵測信心值',rapid_fall:'快速低頭',source:'來源',
 mode:'模式',green_seconds:'安全 (秒)',yellow_seconds:'提醒 (秒)',red_seconds:'危險 (秒)',unknown_seconds:'未辨識 (秒)',raw_points:'原始積分',challenge_points:'挑戰積分',posture_score:'姿勢分數',longest_green_streak_seconds:'最長連續安全 (秒)',green_streak_count:'連續安全段數',green_streak_total_seconds:'連續安全總秒數',reminder_count:'提醒次數',successful_corrections:'成功調整',recovery_seconds_total:'恢復總秒數',scoring_version:'評分版本',updated_at:'統計更新時間',
 slouch_count:'姿勢不良次數',ai_intercept_rate:'AI 介入率 (0–1)',pet_exp:'寵物經驗'
};
const words={GUARDING:'守護',OBSERVATION:'觀察',SAFE:'安全',WARNING:'提醒',DANGER:'危險',foreground:'前景',background:'背景',other:'其他',true:'是',false:'否'};
const readable=v=>Object.hasOwn(words,v)?words[v]:v??'—';
function recordParams(offset,limit){
 const p={...range(),kind:state.kind,offset,limit};
 if(state.member)p.member=state.member;
 if(state.kind==='sample'&&state.zone)p.zone=state.zone;
 if(state.kind==='sample'&&state.hour!=null)p.hour=state.hour;
 return p;
}
async function loadRows(offset,limit){
 const p=recordParams(offset,limit);
 return demo?previewRecords(p):api('records',p);
}
function inspect(r){
 const who=byId.get(r.user_id);
 const pairs=[['成員',who?name(who):'—']];
 if(r.timestamp_ms)pairs.push(['裝置時間',clock(r)]);
 for(const [k,v] of Object.entries(r))pairs.push([labels[k]||k,readable(v)]);
 dialog(kinds[state.kind]+'明細',pairs.map(([label,value])=>`<div class="detailpair"><span>${esc(label)}</span><b>${esc(value)}</b></div>`).join(''));
}
function hoursPlot(hourly){
 const peak=Math.max(0,...hourly);
 if(!peak)return '';
 const caption=state.hour==null?'所有時段':pad(state.hour)+':00 – '+pad(state.hour)+':59';
 const bars=hourly.map((v,h)=>{
   const text=pad(h)+':00 · '+duration(v);
   return `<button data-hour="${h}" title="${text}" aria-label="${text}" aria-pressed="${state.hour===h}" ${v?'':'disabled'}>
     <i style="height:${100*v/peak}%"></i>${h%3===0?'<small>'+pad(h)+'</small>':''}</button>`;
 }).join('');
 return `<section class="panel"><div class="cardhead"><h2>單日量測時段<small>${caption}</small></h2>
 <button id="resetHour" class="link" ${state.hour==null?'disabled':''}>清除時段</button></div>
 <div class="hours">${bars}</div><div class="note">選取長條查看該小時的量測。${state.hour==null?'當日':'本時段'}已分享量測共 ${duration(state.hour==null?hourly.reduce((a,b)=>a+b,0):hourly[state.hour])}，依目前姿勢篩選加總。</div></section>`;
}
async function renderRecords(rev){
 const result=await loadRows(state.pageNo*pageSize,pageSize);if(rev!==revision)return;
 rows=result.rows;recordCount=result.total;
 const current=sum(days),k=state.kind;
 const options=members.map(m=>`<option value="${esc(m.id)}">${esc(name(m)+' · '+m.email)}</option>`).join('');
 const counts={sample:current.samples,aggregate:current.aggregates,report:current.reports};
 const tabs=Object.keys(kinds).filter(t=>t!=='sample'||data.can_read_samples).map(t=>
 `<button data-kind="${t}" class="${t===k?'active':''}">${kinds[t]} (${fmt(counts[t])})</button>`).join('');
 const info={aggregate:'每位成員、每天、每種監控模式各有一筆統計。點選任一列可查看完整安全時段、改善次數與積分。',
 report:'同一天可能分批上傳，每列為一個日報批次。日報不包含實際使用秒數。',
 sample:'僅顯示成員主動分享的量測。時間依分享時的裝置時區顯示，點選可查看全部欄位。'};
 $('board').innerHTML=`${hoursPlot(result.hourly)}<section class="panel"><div class="cardhead"><h2>原始紀錄<small>${fmt(recordCount)} 筆</small></h2><div class="seg">${tabs}</div></div>
 <p class="note">${info[k]}</p><div class="filters"><select id="member" aria-label="成員"><option value="">全部成員</option>${options}</select>
 ${k==='sample'?'<select id="zone" aria-label="姿勢狀態"><option value="">全部姿勢</option><option value="SAFE">安全</option><option value="WARNING">提醒</option><option value="DANGER">危險</option></select>':''}
 <label>單日 <input type="date" id="oneDay" min="1970-01-01" max="2100-12-31" value="${state.start===state.end?state.start:''}"></label>
 ${state.member?'<button class="link" id="profileLink">查看成員分析 →</button>':''}</div><div id="table"></div></section>`;
 document.querySelectorAll('[data-kind]').forEach(btn=>btn.onclick=()=>change({kind:btn.dataset.kind,zone:''}));
 document.querySelectorAll('[data-hour]').forEach(btn=>btn.onclick=()=>change({hour:+btn.dataset.hour}));
 if($('resetHour'))$('resetHour').onclick=()=>change({hour:null});
 $('member').value=state.member;$('member').onchange=e=>change({member:e.target.value});
 if($('zone')){$('zone').value=state.zone;$('zone').onchange=e=>change({zone:e.target.value})}
 if($('profileLink'))$('profileLink').onclick=()=>change({page:'profile'},true);
 $('oneDay').onchange=e=>{if(e.target.value&&e.target.validity.valid)change({range:'custom',start:e.target.value,end:e.target.value})};
 const columns={aggregate:['模式','監控時長','安全','提醒','危險','未辨識','通知 / 調整'],
  sample:['時間','持續','狀態','頭部','頸部','肩膀','視距'],report:['姿勢不良','AI 介入率','寵物經驗','批次編號']};
 function cells(r){
   if(k==='report')return [r.slouch_count,ratio(r.ai_intercept_rate,1),r.pet_exp,r.id.slice(0,8)];
   if(k==='sample')return [clock(r),duration(r.duration_ms),readable(r.zone),r.angle+'°',r.neck_flexion+'°',r.shoulder_balance+'°',r.screen_distance_cm==null?'—':r.screen_distance_cm+' cm'];
   const times=[r.green_seconds,r.yellow_seconds,r.red_seconds,r.unknown_seconds];
   return [readable(r.mode),duration(times.reduce((a,b)=>a+b,0)*1000),...times.map(v=>duration(v*1000)),r.reminder_count+' / '+r.successful_corrections];
 }
 const body=rows.map((r,i)=>`<tr data-open="${i}"><td>${esc(r.record_date)}</td><td>${byId.has(r.user_id)?person(byId.get(r.user_id)):'—'}</td>
 ${cells(r).map(v=>`<td class="${({安全:'good',提醒:'warn',危險:'bad'})[v]||''}">${esc(v)}</td>`).join('')}
 <td><button class="link">明細 →</button></td></tr>`).join('');
 table(['日期','成員',...columns[k],''],body,recordCount,k==='sample'?'沒有符合的量測。請確認日期、姿勢篩選與成員分享設定。':'這段期間沒有符合的紀錄。');
 $('table').querySelectorAll('tr[data-open]').forEach(tr=>tr.onclick=()=>inspect(rows[+tr.dataset.open]));
}
function csvRow(values){
 return values.map(v=>{
  let s=String(v??'');
  if(typeof v==='string'&&/^\s*[=+\-@\t\r\n]/.test(s))s="'"+s;
  return '"'+s.replaceAll('"','""')+'"';
 }).join(',')+'\r\n';
}
$('export').onclick=async()=>{
 const rev=revision, parts=['\ufeff'];
 $('export').disabled=true;
 try{
  if(state.page==='records'){
    if(!recordCount)return toast('目前沒有可匯出的紀錄。');
    const fields=Object.keys(rows[0]),expected=recordCount;
    parts.push(csvRow(['姓名','信箱','裝置時間',...fields.map(k=>labels[k]||k)]));
    for(let n=0;n<expected;n+=500){
      const result=await loadRows(n,500);if(rev!==revision)return;
      if(result.total!==expected||result.rows.length!==Math.min(500,expected-n))throw Error('紀錄已有變動，請重新整理後再匯出。');
      parts.push(result.rows.map(r=>{
        const m=byId.get(r.user_id);return csvRow([m?name(m):'',m?.email,r.timestamp_ms?clock(r):'',...fields.map(k=>readable(r[k]))]);
      }).join(''));
    }
  }else{
    if(!items.length)return toast('目前沒有可匯出的統計。');
    parts.push(csvRow(['姓名','信箱','方案','起日','迄日','紀錄日期','最近紀錄','監控秒數','安全秒數','提醒秒數','危險秒數','未辨識秒數','安全占比','提醒次數','成功調整','恢復總秒數','最長連續安全秒數','姿勢不良','寵物經驗','挑戰積分','量測筆數','統計筆數','日報批次']));
    for(const d of items){
      const m=d.m||byId.get(state.member);
      parts.push(csvRow([name(m),m.email,tiers[m.subscription_tier]||m.subscription_tier,state.start,state.end,d.date,d.last,
       ...[total(d),d.safe,d.warning,d.danger,d.unknown].map(t=>d.timed?t/1000:null),safety(d),
       ...[d.reminders,d.corrections,d.recovery,d.longest].map(v=>d.aggregates?v:null),
       d.reports?d.slouches:null,d.reports?d.exp:null,d.aggregates?d.points:null,
       data.can_read_samples?d.samples:null,d.aggregates,d.reports]));
    }
  }
  const url=URL.createObjectURL(new Blob(parts,{type:'text/csv;charset=utf-8'})),a=document.createElement('a');
  a.href=url;a.download=`HeadUp-${demo?'範例-':''}${state.page==='records'?kinds[state.kind]:titles[state.page]}-${state.start}-${state.end}.csv`;
  a.click();setTimeout(()=>URL.revokeObjectURL(url),3000);
 }catch(err){if(rev===revision)toast(err.message)}
 finally{if(rev===revision)$('export').disabled=false}
};
$('preview').onclick=()=>{demo=true;start({display_name:'預覽模式',role:'admin'})};
if(location.hash==='#preview')$('preview').click();
