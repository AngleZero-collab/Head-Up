'use strict';
// In-memory fixtures only. The preview never requests or modifies member data.
let fixtures;
function previewData({start,end}){
 const list=['陳昱安','林品妤','王子翔','李欣怡','張哲維','許書晴','周子涵','黃柏翰'];
 const members=list.map((display_name,i)=>({id:'member-'+i,display_name,email:['yian','pinyu','sean','iris','jeff','chloe','zoe','hank'][i]+'@example.com',role:i===1?'family_manager':'user',subscription_tier:i<3?'family':'individual'}));
 const days=[];fixtures={aggregate:[],sample:[],report:[]};
 const series=[1.36,1.04,.76,1.18,.92,1.09,.69];
 for(let n=0;n<30;n++){
  const date=dateAgo(n);
  if(date<start||date>end)continue;
  for(let i=0;i<7;i++){
   if((i*3+n)%11===7)continue;
   const base={record_date:date,user_id:members[i].id};
   const t=Math.round((8200-i*800)*series[n%7]*(.85+Math.sin(i*2+n)*.16));
   const warning=Math.round(t*(.12+.06*Math.sin(n+i))),danger=Math.round(t*(.065+i*.009)),unknown=Math.floor(t*.035);
   const safe=t-warning-danger-unknown,reminders=Math.floor(danger/80),corrections=Math.max(0,reminders-((n+i)%3));
   const slouches=reminders+2,exp=Math.floor(safe/60),points=exp*2,longest=Math.floor(safe/4);
   const id='demo-'+n+'-'+i,samples=n<4&&i<4?28:0;
   days.push({date,user_id:base.user_id,source:'aggregate',safe:safe*1000,warning:warning*1000,danger:danger*1000,unknown:unknown*1000,reminders,corrections,slouches,exp,points,longest,aggregates:1,reports:1,samples,recovery:corrections*5,intercept_sum:.5});
   fixtures.aggregate.push({...base,id:id+'-a',mode:'GUARDING',green_seconds:safe,yellow_seconds:warning,red_seconds:danger,unknown_seconds:unknown,raw_points:exp,challenge_points:points,posture_score:Math.round(100*safe/(t-unknown)),longest_green_streak_seconds:longest,green_streak_count:5,green_streak_total_seconds:safe,reminder_count:reminders,successful_corrections:corrections,recovery_seconds_total:corrections*5,scoring_version:1,updated_at:date+'T11:00:00Z'});
   fixtures.report.push({...base,id:id+'-r',slouch_count:slouches,pet_exp:exp,ai_intercept_rate:.5});
   for(let j=0;j<samples;j++){
    const angle=j%9===2?35:j%4===1?19:9+i,zone=angle>25?'DANGER':angle>15?'WARNING':'SAFE';
    fixtures.sample.push({...base,sample_id:id+'-'+j,timestamp_ms:Date.parse(date+'T20:30:00+08:00')-(Math.floor(j/5)*7200+i*40+j)*1000,offset_minutes:480,duration_ms:1000,zone,angle,raw_angle:angle+.2,neck_flexion:angle-2,shoulder_balance:i+1,screen_distance_cm:46-i,confidence:.97,rapid_fall:false,source:'foreground'});
   }
  }
 }
 return {members,days,can_read_samples:true};
}
function previewRecords({kind,member,zone,offset,limit,hour,start,end}){
 let list=fixtures[kind].filter(d=>(!member||member===d.user_id)&&(!zone||d.zone===zone));
 const hourly=[];
 if(kind==='sample' && start===end){
  hourly.push(...Array(24).fill(0));
  for(const r of list)hourly[+clock(r).slice(0,2)]+=r.duration_ms;
  if(hour!=null)list=list.filter(r=>+clock(r).slice(0,2)===hour);
 }
 return {total:list.length,rows:list.slice(offset,offset+limit),hourly};
}
