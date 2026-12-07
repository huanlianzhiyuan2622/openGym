const params = new URLSearchParams(location.search);
function iso(d) {
  return [d.getFullYear(),String(d.getMonth()+1).padStart(2,'0'),String(d.getDate()).padStart(2,'0')].join('-');
}
const day = params.get('day') || iso(new Date());
const view = document.querySelector('#view');
function url(path, extra={}) { return path+'?'+new URLSearchParams({day,...extra}); }
const meals=['早餐','午餐','晚餐','加餐'];
function esc(v) {
  return String(v??'').replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('>','&gt;').replaceAll('"','&quot;');
}
function options(list, current) {
  return list.map(v=>`<option ${v===current?'selected':''}>${esc(v)}</option>`).join('');
}
function hidden(id='') {
  return `<input type="hidden" name="day" value="${esc(day)}"><input type="hidden" name="id" value="${esc(id)}">`;
}
async function read(path) {
  const response = await fetch(url('/api/'+path));
  if (response.status === 401) {
    const error = new Error('登录已过期。');
    error.status = 401;
    throw error;
  }
  if (!response.ok) throw Error('读取失败，请检查日期并刷新页面。');
  return response.json();
}
function controls(type,id,back='') {
  return `<a class="action" href="${url('/'+type,{id,back})}">编辑</a><form method="post" action="/${type}/delete">${hidden(id)}${back?`<input type="hidden" name="back" value="${back}">`:''}<button>删除</button></form>`;
}
function sum(rows) { return +rows.reduce((n,r)=>n+r.kcal,0).toFixed(3); }

async function home() {
  const [{foods,workouts,checked},schedule]=await Promise.all([read('day'),read('schedule')]);
  const sections=meals.map(meal=>{
    const items=foods.filter(r=>r.meal===meal);
    if (!items.length) return '';
    return `<h3>${meal} · ${sum(items)} kcal</h3>`+items.map(r=>`<div class="row"><strong>${esc(r.name)} ${esc(r.portion || (r.grams!=null?r.grams+' 克':''))}</strong>${r.kcal} kcal${controls('food',r.id)}</div>`).join('');
  }).join('');
  const logs=workouts.map(r=>{
    const desc=r.minutes!=null?r.minutes+' 分钟':r.sets.map(s=>s.reps+' 次'+(s.kg==null?'':' × '+s.kg+' kg')).join(' / ');
    return `<div class="row"><strong>${esc(r.name)}</strong>${desc}${controls('training',r.id)}</div>`;
  }).join('');
  view.innerHTML=`<header><small>每日记录</small><h1>${esc(day)}</h1><form method="post" action="/check">${hidden()}<button name="value" value="${checked?0:1}">${checked?'已打卡 · 撤销':'签到打卡'}</button></form></header>
    <section><h2>今日安排</h2><form method="post" action="/schedule/save" class="inline-form">${hidden()}<input name="title" maxlength="120" required placeholder="写下一件今天想完成的事"><button>添加</button></form>${schedule.map(x=>`<div class="row"><form method="post" action="/schedule/toggle">${hidden(x.id)}<button class="check-button">${x.done?'✓':'○'}</button></form><strong class="${x.done?'done':''}">${esc(x.title)}</strong><form method="post" action="/schedule/delete">${hidden(x.id)}<button class="secondary-button">删除</button></form></div>`).join('')||'<p class="muted">写下一件想做的事，完成后给自己一个勾。</p>'}</section>
    <section><div class="row"><h2>饮食</h2><a class="action" href="${url('/food')}">查看饮食 →</a></div><div class="metric">${foods.length?sum(foods)+' kcal':'尚未记录'}</div>${sections||'<p>今天还没有饮食记录</p>'}</section>
    <section><div class="row"><h2>训练</h2><a class="action" href="${url('/training')}">开始训练 →</a></div>${logs||'<p>尚未记录训练</p>'}</section>`;
}
function edited(rows) {
  const id=params.get('id');
  if (!id) return {};
  const row=rows.find(r=>String(r.id)===id);
  if (!row) throw Error('记录不存在');
  return row;
}
function field(label,key,value,attrs='') {
  return `<label>${label}<input name="${key}" value="${esc(value)}" ${attrs}></label>`;
}
const numeric='type="number" step="any" min="0" max="1000000"';
async function foodForm() {
  const {foods}=await read('day');
  return catalogForm(foods, edited(foods));
}
async function foodView(){
 const {foods}=await read('day');const groups=meals.map(m=>{const rows=foods.filter(f=>f.meal===m);return rows.length?`<section><h2>${m} · ${sum(rows)} kcal</h2>${rows.map(f=>`<div class="row"><strong>${esc(f.name)} · ${esc(f.portion||`${f.grams} 克`)}</strong><span>${f.kcal} kcal</span>${controls('food',f.id,'food')}</div>`).join('')}<a class="action" href="${url('/food',{meal:m})}">＋ 添加到${m}</a></section>`:''}).join('');
 view.innerHTML=`<header><small>${esc(day)} · 饮食记录</small><h1>${foods.length?sum(foods)+' kcal':'今天吃了什么？'}</h1><a class="action" href="${url('/food',{meal:meals[0]})}">＋ 记录饮食</a></header>${groups||`<section><h2>还没有饮食记录</h2><p>记下今天吃的食物，逐步了解自己的饮食习惯。</p><a class="action" href="${url('/food')}">开始记录 →</a></section>`}`;
}
async function library() {
  const rows=await read('library');
  const filter=(key,label)=>`<label>${label}<select name="${key}"><option value="">全部</option>${options([...new Set(rows.map(r=>r[key]))],params.get(key))}</select></label>`;
  const matches=rows.filter(r=>r.name.includes(params.get('q')||'') && ['gear','area'].every(k=>!params.get(k)||r[k]===params.get(k)));
  view.innerHTML=`<section><small>训练中心</small><h1>训练</h1><p>查找动作、记录训练，或安排适合自己的训练节奏。</p><a class="action" href="/plans">管理训练计划 →</a></section><section><h2>动作库</h2><form>${hidden()}${field('动作名称','q',params.get('q'))}${filter('area','部位')}${filter('gear','器械')}<button>查找动作</button></form></section>`+
    (matches.map(r=>`<section><small>${esc(r.area)} / ${esc(r.gear)}</small><details><summary>${esc(r.name)}</summary><dl><dt>起始姿势</dt><dd>${esc(r.posture)}</dd><dt>动作步骤</dt><dd>${esc(r.steps)}</dd><dt>常见错误</dt><dd>${esc(r.mistakes)}</dd></dl><a class="action" href="${url('/training',{exercise:r.id})}">记入训练</a></details></section>`).join('')||'<p>未找到匹配动作</p>');
}
async function profile() {
  await loadAccount(); document.querySelector('#account').open=true;
  view.innerHTML=`<section><small>个人空间</small><h1>主页</h1><p>管理你的账号与登录方式。</p><div id="profileAccount"></div></section>`;
  document.querySelector('#profileAccount').append(document.querySelector('#account'));
}
async function foodPage(){await foodForm();}
async function records(){
 const data=await read('history'), checked=new Set(data.checked), trained=new Set(data.trained);
 const all=Array.from(new Set([...checked,...trained])).sort(); let streak=0; const cursor=new Date(); cursor.setHours(12,0,0,0);
 const today=iso(cursor); if(!checked.has(today))cursor.setDate(cursor.getDate()-1);
 while(checked.has(iso(cursor))){streak++;cursor.setDate(cursor.getDate()-1);}
 const now=new Date(day+'T12:00:00'), first=new Date(now.getFullYear(),now.getMonth(),1,12), last=new Date(now.getFullYear(),now.getMonth()+1,0,12);let cells='<span></span>'.repeat((first.getDay()+6)%7);
 for(let n=1;n<=last.getDate();n++){const d=iso(new Date(now.getFullYear(),now.getMonth(),n,12));cells+=`<a class="${d===day?'selected':''} ${checked.has(d)?'marked':''}" title="${checked.has(d)?'已打卡':'未打卡'}" href="${url('/history',{day:d})}">${n}${checked.has(d)?' ✓':''}</a>`;}
 const milestone=[365,100,30,7].find(n=>all.length>=n), next=[7,30,100,365].find(n=>all.length<n)||null;
 view.innerHTML=`<header class="feedback"><small>每一次回来，都算数</small><h1>${streak} 天连续打卡</h1><p>${milestone?`已解锁 ${milestone} 次坚持里程碑！`:next?`累计记录 ${all.length} 天，向 ${next} 天里程碑继续前进。`:'你的坚持值得庆祝。'}</p></header><section><div class="row"><a class="action" href="${url('/history',{day:iso(new Date(now.getFullYear(),now.getMonth()-1,1,12))})}">← 上月</a><h2>${day.slice(0,7)} · 活跃 ${all.filter(d=>d.startsWith(day.slice(0,7))).length} 天</h2><a class="action" href="${url('/history',{day:iso(new Date(now.getFullYear(),now.getMonth()+1,1,12))})}">下月 →</a></div><div class="grid">${[...'一二三四五六日'].map(x=>'<b>'+x+'</b>').join('')}${cells}</div><p class="muted">浅绿日期表示已签到 · 选择日期查看当天记录</p></section><section><h2>这一周</h2><p>签到 ${checked.size?data.checked.filter(d=>d>=iso(new Date(now.getFullYear(),now.getMonth(),now.getDate()-((now.getDay()+6)%7),12))&&d<=iso(new Date(now.getFullYear(),now.getMonth(),now.getDate()-((now.getDay()+6)%7)+6,12))).length:0} 天 · 训练 ${trained.size} 天</p><p>累计活跃 ${all.length} 天 · ${next?`距离下个里程碑还有 ${next-all.length} 天`:'已达到最高展示里程碑'}</p></section>`;
}
async function planPage(){
 const {plans,library}=await read('plans');
 view.innerHTML=`<section><small>训练计划</small><h1>安排你的训练</h1><p>循环训练按顺序推进；周计划固定在选择的星期进行。</p></section><section><h2>新建计划</h2><form method="post" action="/plans/save" id="plan-form"><label>计划名称<input name="name" maxlength="80" required placeholder="例如：每周三练"></label><label>排程方式<select name="mode" id="plan-mode"><option value="cycle">循环训练</option><option value="weekly">固定星期</option></select></label><div id="plan-days"><div class="plan-day"><label>训练日名称<input name="label" required value="训练日 A"></label><label>动作<select name="exercise">${library.map(e=>`<option value="${e.id}">${esc(e.name)}</option>`).join('')}</select></label><label class="weekday" hidden>星期<select name="weekday">${[...'一二三四五六日'].map((x,i)=>`<option value="${i+1}">星期${x}</option>`).join('')}</select></label></div></div><button type="button" id="add-plan-day" class="secondary-button">＋ 添加训练日</button><button>保存计划</button></form></section>${plans.map(p=>`<section><div class="row"><h2>${esc(p.name)}</h2><span>${p.mode==='cycle'?'循环训练':'固定周计划'} · ${p.active?'启用中':'已暂停'}</span><form method="post" action="/plans/toggle"><input type="hidden" name="id" value="${p.id}"><input type="hidden" name="back" value="plans"><input type="hidden" name="day" value="${day}"><button class="secondary-button">${p.active?'暂停':'启用'}</button></form><form method="post" action="/plans/delete"><input type="hidden" name="id" value="${p.id}"><input type="hidden" name="back" value="plans"><input type="hidden" name="day" value="${day}"><button class="secondary-button">删除</button></form></div>${p.days.map(d=>`<p>${esc(d.label)} · ${esc(library.find(e=>String(e.id)===String(d.exercise_id))?.name||'动作')}${d.weekday?' · 星期'+['','一','二','三','四','五','六','日'][d.weekday]:''}</p>`).join('')}</section>`).join('')}`;
 const sync=()=>document.querySelectorAll('.weekday').forEach(x=>x.hidden=document.querySelector('#plan-mode').value!=='weekly');
 document.querySelector('#plan-mode').onchange=sync;sync();
 document.querySelector('#add-plan-day').onclick=()=>{const clone=document.querySelector('.plan-day').cloneNode(true);clone.querySelector('input').value=`训练日 ${String.fromCharCode(65+document.querySelectorAll('.plan-day').length)}`;document.querySelector('#plan-days').append(clone);sync();};
}
async function trainingForm() {
  const [journal,library]=await Promise.all([read('day'),read('library')]);
  const r=edited(journal.workouts);
  const exercise=library.find(e=>r.id?e.name===r.name:String(e.id)===params.get('exercise'));
  if (!exercise) throw Error('动作不存在');
  const cardio=exercise.kind==='有氧';
  function setRow(s={}) {
    return `<div class="sets">${field('次数','reps',s.reps,'type="number" min="1" max="100000" required')}${field('重量 kg（选填）','kg',s.kg,numeric)}<button type="button" class="remove">移除组</button></div>`;
  }
  view.innerHTML=`<section><small>${esc(day)} / ${esc(exercise.kind)}</small><h1>${esc(exercise.name)}</h1><form method="post" action="/training/save">${hidden(r.id)}<input type="hidden" name="exercise" value="${exercise.id}">
    ${cardio?field('时长（分钟）','minutes',r.minutes,'type="number" step="any" min="0.1" required'):`<div id="sets">${(r.sets||[{}]).map(setRow).join('')}</div><button type="button" id="add">＋ 一组</button>`} <button>保存训练</button></form></section>`;
  if (!cardio) {
    const sets=document.querySelector('#sets');
    document.querySelector('#add').onclick=()=>sets.insertAdjacentHTML('beforeend',setRow());
    sets.onclick=e=>{if(e.target.matches('.remove') && sets.children.length>1)e.target.parentElement.remove();};
  }
}
async function calendar() {
  const data=await read('history');
  const selected=new Date(day+'T12:00:00');
  const date=n=>new Date(selected.getFullYear(),selected.getMonth(),n,12);
  const offset=d=>(d.getDay()+6)%7;
  const last=date(0+32);
  last.setDate(0);
  let grid='<span></span>'.repeat(offset(date(1)));
  for(let n=1;n<=last.getDate();n++){
    const d=iso(date(n));
    grid+=`<a class="${d===day?'selected':''}" href="${url('/history',{day:d})}">${n}${data.checked.includes(d)?'✓':''}</a>`;
  }
  const week=Array.from({length:7},(_,i)=>iso(date(selected.getDate()-offset(selected)+i)));
  view.innerHTML=`<section><h1>历史日历</h1><div class="row"><strong>${esc(day.slice(0,7))}</strong><a class="action" href="${url('/history',{day:iso(date(0))})}">上月</a><a class="action" href="${url('/history',{day:iso(date(last.getDate()+1))})}">下月</a></div><div class="grid">${[...'一二三四五六日'].map(x=>'<b>'+x+'</b>').join('')}${grid}</div><a class="action" href="${url('/')}">查看或补录 ${esc(day)} 的日志 →</a></section>
    <section><small>${week[0]} — ${week[6]}</small><h2>每周统计</h2><p>签到 ${week.filter(d=>data.checked.includes(d)).length} 天 · 训练 ${week.filter(d=>data.trained.includes(d)).length} 天</p>
    ${week.map(d=>{const e=data.energy.find(x=>x.day===d);return `<div class="row"><strong>${d.slice(5)}</strong>${e?+e.kcal.toFixed(3)+' kcal':'未记录'}</div>`;}).join('')}</section>`;
}
const screens={'/history':calendar,'/records':records,'/library':library,'/training':library,'/plans':planPage,'/food':foodView,'/profile':profile};
const isRecordForm=['/training','/food'].includes(location.pathname)&&params.has('id');
(location.pathname==='/profile'?Promise.resolve():loadAccount()).then(()=> (isRecordForm?(location.pathname==='/food'?foodForm:trainingForm):(screens[location.pathname] || home))()).catch(error => {
  if (error.status === 401) location.replace(loginPage());
  else view.textContent = error.message;
});
