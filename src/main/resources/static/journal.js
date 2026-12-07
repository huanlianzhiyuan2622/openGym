const params = new URLSearchParams(location.search);
function iso(d) {
  return [d.getFullYear(),String(d.getMonth()+1).padStart(2,'0'),String(d.getDate()).padStart(2,'0')].join('-');
}
const day = params.get('day') || iso(new Date());
const view = document.querySelector('#view');
function url(path, extra={}) { return path+'?'+new URLSearchParams({day,...extra}); }
document.querySelector('#historyLink').href=url('/history');
document.querySelector('#libraryLink').href=url('/library');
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
  if (!response.ok) throw Error('读取失败，请检查日期并刷新页面。');
  return response.json();
}
function controls(type,id) {
  return `<a class="action" href="${url('/'+type,{id})}">编辑</a><form method="post" action="/${type}/delete">${hidden(id)}<button>删除</button></form>`;
}
function sum(rows) { return +rows.reduce((n,r)=>n+r.kcal,0).toFixed(3); }

async function home() {
  const {foods,workouts,checked}=await read('day');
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
    <section><h2>饮食摄入</h2><div class="metric">${foods.length?sum(foods)+' kcal':'尚未记录'}</div><a class="action" href="${url('/food')}">＋ 记录饮食</a>${sections}</section>
    <section><h2>训练日志</h2><a class="action" href="${url('/library')}">＋ 添加训练</a>${logs||'<p>尚未记录训练</p>'}</section>`;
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
  const r=edited(foods);
  if (r.catalog_id || (!r.id && !params.has('manual'))) {
    return catalogForm(foods, r);
  }
  view.innerHTML=`<section><small>${esc(day)}</small><h1>记录饮食</h1><form method="post" action="/food/save">${hidden(r.id)}
    <label>餐次<select name="meal">${options(meals,r.meal || params.get('meal'))}</select></label>${field('食物名称','name',r.name,'required maxlength="100"')}${field('份量描述（如一碗）','portion',r.portion)}
    <label>计算方式<select name="mode">${options(['整份热量','按克换算'],r.grams!=null?'按克换算':'整份热量')}</select></label>
    <div id="direct">${field('整份热量（kcal）','kcal',r.kcal,numeric+' required')}</div>
    <div id="weight">${field('重量（克）','grams',r.grams,numeric+' required')}${field('每 100 克热量（kcal）','density',r.density,numeric+' required')}</div>
    <button value="continue">保存并继续添加</button> <button value="day">保存并查看当天</button><p role="status"></p></form></section>`;
  const mode=view.querySelector('[name=mode]');
  function toggle() {
    for (const [i,id] of ['direct','weight'].entries()) {
      const group=document.getElementById(id);
      group.hidden=i!==mode.selectedIndex;
      group.querySelectorAll('input').forEach(input=>input.disabled=group.hidden);
    }
  }
  mode.onchange=toggle;
  toggle();
  const form=view.querySelector('form');
  form.onsubmit=async event=>{
    event.preventDefault();
    const more=event.submitter?.value==='continue';
    const data=new URLSearchParams(new FormData(form));
    const buttons=form.querySelectorAll('button');
    buttons.forEach(button=>button.disabled=true);
    try {
      const response=await fetch(form.action,{method:'POST',body:data,redirect:'manual'});
      if(response.type!=='opaqueredirect' && !response.ok) throw Error();
      location.assign(more?url('/food',{meal:data.get('meal')}):url('/'));
    } catch {
      form.querySelector('[role=status]').textContent='保存失败，请检查输入和网络后重试。';
      buttons.forEach(button=>button.disabled=false);
    }
  };
}
async function library() {
  const rows=await read('library');
  const filter=(key,label)=>`<label>${label}<select name="${key}"><option value="">全部</option>${options([...new Set(rows.map(r=>r[key]))],params.get(key))}</select></label>`;
  const matches=rows.filter(r=>r.name.includes(params.get('q')||'') && ['gear','area'].every(k=>!params.get(k)||r[k]===params.get(k)));
  view.innerHTML=`<section><h1>动作库</h1><form>${hidden()}${field('动作名称','q',params.get('q'))}${filter('area','部位')}${filter('gear','器械')}<button>查找动作</button></form></section>`+
    (matches.map(r=>`<section><small>${esc(r.area)} / ${esc(r.gear)}</small><details><summary>${esc(r.name)}</summary><dl><dt>起始姿势</dt><dd>${esc(r.posture)}</dd><dt>动作步骤</dt><dd>${esc(r.steps)}</dd><dt>常见错误</dt><dd>${esc(r.mistakes)}</dd></dl><a class="action" href="${url('/training',{exercise:r.id})}">记入训练</a></details></section>`).join('')||'<p>未找到匹配动作</p>');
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
const screens={'/history':calendar,'/library':library,'/training':trainingForm,'/food':foodForm};
(screens[location.pathname]||home)().catch(error=>view.textContent=error.message);
