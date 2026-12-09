function showPlannedTraining(container, training) {
  const linkText = training.hasPlans ? '管理训练计划' : '创建训练计划';
  container.innerHTML = `<div class="card-heading"><h2>今日训练计划</h2>
    <a class="action" href="${esc(url('/plans'))}">${linkText} →</a></div>
    ${
      training.plans
        .map(
          plan => `
      <article class="planned-session">
        <h3>${esc(plan.name)}</h3>
        ${plan.days
          .map(
            session => `<div class="plan-occurrence"><p><strong>${esc(session.label)}</strong></p>
          <ul>${session.exercises
            .map(
              exercise => `<li><a class="action" href="${esc(url('/training', {exercise: exercise.id}))}">${esc(exercise.name)}</a>
            <small class="exercise-muscles">${esc(muscleLabels(exercise))}</small></li>`
            )
            .join('')}</ul>
          ${
            session.completed
              ? '<p>本训练日已完成</p>'
              : training.canComplete
                ? `<a class="journal-button" href="${esc(url('/training', {plan: plan.id, session: session.id}))}"
              aria-label="开始训练：${esc(plan.name)} · ${esc(session.label)}">开始训练</a>`
                : ''
          }</div>`
          )
          .join('')}
      </article>`
        )
        .join('') || `<p>${training.hasPlans ? '这一天没有训练安排。' : '还没有训练计划。'}</p>`
    }`;
}

async function plannedTrainingForm() {
  const training = await read('planned-training');
  const plan = training.plans.find(item => String(item.id) === params.get('plan'));
  const session = plan?.days.find(item => String(item.id) === params.get('session'));
  const homeLink = url('/') + '#planned-training';
  if (!session || session.completed || !training.canComplete) {
    view.innerHTML = `<section><h1>${session?.completed ? '本训练日已完成' : '当前训练安排不可用'}</h1>
      <a class="action" href="${esc(homeLink)}">返回训练计划</a></section>`;
    return;
  }
  view.innerHTML = `<section class="planned-workout"><h1>${esc(plan.name)}</h1>
    <p>${esc(day)} · ${esc(session.label)}</p>
    <form>
      ${session.exercises
        .map(
          exercise => `<fieldset class="planned-exercise">
        <legend>${esc(exercise.name)}</legend>
        <label class="skip-exercise"><input type="checkbox" class="skip-input"> 跳过此动作</label>
        <fieldset class="exercise-inputs" aria-label="${esc(exercise.name)}的训练数据">
          ${
            isTimed(exercise)
              ? field('时长（分钟）', 'minutes', '', durationInput)
              : `<div class="training-sets">${strengthSetRow()}</div>
            <button type="button" class="secondary-button add-set">添加一组</button>`
          }
        </fieldset></fieldset>`
        )
        .join('')}
      <div class="form-actions"><button type="submit">完成并保存训练</button>
        <a class="action" href="${esc(homeLink)}">返回计划</a></div>
      <p class="form-status" role="status"></p>
    </form></section>`;
  const form = view.querySelector('form');
  const status = form.querySelector('[role="status"]');
  const submit = form.querySelector('button[type="submit"]');
  // 按计划顺序提交动作，包括用户标记为跳过的动作，供服务端核对。
  const editors = Array.from(form.querySelectorAll('.planned-exercise'), (editor, index) => {
    const skip = editor.querySelector('.skip-input');
    const inputs = editor.querySelector('.exercise-inputs');
    const sets = editor.querySelector('.training-sets');
    if (sets) setupStrengthSets(sets, editor.querySelector('.add-set'));
    skip.onchange = () => {
      inputs.hidden = inputs.disabled = skip.checked;
      status.textContent = '';
    };
    return () => ({
      exerciseId: session.exercises[index].id,
      skipped: skip.checked,
      minutes: skip.checked ? null : (inputs.querySelector('[name="minutes"]')?.valueAsNumber ?? null),
      sets:
        skip.checked || !sets
          ? []
          : Array.from(sets.children, row => ({
              reps: row.querySelector('[name="reps"]').valueAsNumber,
              kg:
                row.querySelector('[name="kg"]').value === ''
                  ? null
                  : row.querySelector('[name="kg"]').valueAsNumber
            }))
    });
  });
  form.onsubmit = async event => {
    event.preventDefault();
    if (submit.disabled) return;
    const exercises = editors.map(values => values());
    if (exercises.every(exercise => exercise.skipped)) {
      status.textContent = '请至少记录一个已完成的动作。';
      return;
    }
    submit.disabled = true;
    status.textContent = '正在保存…';
    try {
      const response = await fetch(url(`/api/plans/${plan.id}/complete`, {dayId: session.id}), {
        method: 'POST',
        headers: {'Content-Type': 'application/json'},
        body: JSON.stringify({planName: plan.name, dayLabel: session.label, mode: plan.mode, exercises})
      });
      if (response.status === 401) {
        location.assign(loginPage());
        return;
      }
      if (response.status === 404 || response.status === 409) {
        status.textContent = '这项训练安排已变更或已结束。请返回计划查看。';
        return;
      }
      if (response.status === 400) {
        status.textContent = '请检查次数、重量或时长，再重新提交。';
        return;
      }
      if (!response.ok) throw new Error();
      location.assign(url('/') + '#home-training-title');
    } catch {
      status.textContent = '暂时无法保存，填写的数据仍在此页。请重试。';
    } finally {
      submit.disabled = false;
    }
  };
}

function showPlanEditor(plans, library) {
  const weekdays = [...'一二三四五六日'];
  view.innerHTML = `<section><small>训练计划</small><h1>安排你的训练</h1>
    <p>循环训练按顺序推进，固定周计划按所选星期安排。</p></section>
    <section id="new-plan"></section><div id="saved-plans"></div>`;
  mountPlanForm(document.querySelector('#new-plan'), library, weekdays);
  const savedPlans = document.querySelector('#saved-plans');

  function showCard(card, plan, message = '') {
    const manage = (action, label) => `<form method="post" action="/plans/${action}">${hidden(plan.id)}
      <input type="hidden" name="back" value="plans"><button class="secondary-button">${label}</button></form>`;
    card.innerHTML = `<div class="card-heading"><h2>${esc(plan.name)}</h2>
      <span>${plan.mode === 'cycle' ? '循环训练' : '固定周计划'} · ${plan.active ? '启用中' : '已暂停'}</span></div>
      ${plan.days
        .map(
          session => `<div class="planned-session"><p><strong>${esc(session.label)}</strong>
        ${session.weekday ? ' · 星期' + weekdays[session.weekday - 1] : ''}</p>
        <ul class="exercise-list">${session.exercises
          .map(
            exercise => `<li>${esc(exercise.name)}
          <small class="exercise-muscles">${esc(muscleLabels(exercise))}</small></li>`
          )
          .join('')}</ul></div>`
        )
        .join('')}
      <div class="form-actions"><button type="button" class="edit-plan secondary-button">编辑</button>
        ${manage('toggle', plan.active ? '暂停' : '启用')}${manage('delete', '删除')}</div>
      <p class="form-status" role="status">${message}</p>`;
    card.querySelector('.edit-plan').onclick = () => {
      const finish = async () => {
        const {plans: refreshed} = await read('plans');
        const updated = refreshed.find(item => item.id === plan.id);
        if (updated) {
          showCard(card, updated, '计划已保存。');
          card.querySelector('.edit-plan').focus();
        } else {
          card.remove();
        }
      };
      mountPlanForm(card, library, weekdays, plan, finish, () => {
        showCard(card, plan);
        card.querySelector('.edit-plan').focus();
      });
    };
  }

  for (const plan of plans) {
    const card = document.createElement('section');
    savedPlans.append(card);
    showCard(card, plan);
  }
}

function mountPlanForm(container, library, weekdays, plan, onSaved, onCancel) {
  const areas = [...new Set(library.map(exercise => exercise.area).filter(Boolean))];
  const exerciseById = new Map(library.map(exercise => [String(exercise.id), exercise]));
  container.innerHTML = `<h2>${plan ? '编辑训练计划' : '新建计划'}</h2><form>
      <label>计划名称<input name="name" maxlength="80" required value="${esc(plan?.name)}" placeholder="例如：每周三练"></label>
      <label>排程方式<select name="mode"><option value="cycle">循环训练</option><option value="weekly">固定星期</option></select></label>
      <div class="plan-days"></div>
      <div class="form-actions"><button type="button" ${plan ? '' : 'id="add-plan-day"'} class="add-plan-day secondary-button">＋ 添加训练日</button>
        <button type="submit">${plan ? '保存修改' : '保存计划'}</button>
        ${plan ? '<button type="button" class="cancel-plan secondary-button">取消</button>' : ''}</div>
      <p class="form-status" role="status"></p>
    </form>`;
  const form = container.querySelector('form');
  const mode = form.elements.mode;
  const days = form.querySelector('.plan-days');
  const status = form.querySelector('.form-status');
  const submit = form.querySelector('button[type="submit"]');
  const cancel = form.querySelector('.cancel-plan');
  mode.value = plan?.mode || 'cycle';
  if (cancel) {
    cancel.onclick = onCancel;
    form.elements.name.focus();
  }

  function addDay(session) {
    // 已选动作独立于当前结果页，切换分页或肌群时仍然保留。
    const selected = new Set(session?.exercises.map(exercise => String(exercise.id)));
    const selectedOnLoad = new Set(session?.label.split('、'));
    for (const id of selected) selectedOnLoad.add(exerciseById.get(id)?.area);
    const fieldset = document.createElement('fieldset');
    fieldset.className = 'plan-day';
    fieldset.innerHTML = `<legend>训练日 ${days.children.length + 1}</legend>
      <fieldset class="muscle-filter"><legend>请选择你的训练肌群</legend>
        <div class="check-options">${areas.map(area => `<label><input type="checkbox" name="area" value="${esc(area)}" ${selectedOnLoad.has(area) ? 'checked' : ''}> ${esc(area)}</label>`).join('')}</div>
      </fieldset>
      <label class="weekday">星期<select name="weekday"><option value="">请选择星期</option>
        ${weekdays.map((label, index) => `<option value="${index + 1}">星期${label}</option>`).join('')}</select></label>
      <fieldset class="exercise-picker"><legend>动作</legend><div class="exercise-results"></div>
        <div class="exercise-pagination form-actions" hidden>
          <button type="button" class="secondary-button previous-page">上一页</button>
          <span class="exercise-page" role="status" tabindex="-1"></span>
          <button type="button" class="secondary-button next-page">下一页</button>
        </div></fieldset>
      <div class="chosen-exercises"></div><p class="form-status day-status" role="status"></p>
      <button type="button" class="secondary-button remove-plan-day">移除此训练日</button>`;
    days.append(fieldset);
    const filters = fieldset.querySelector('.muscle-filter');
    const results = fieldset.querySelector('.exercise-results');
    const pagination = fieldset.querySelector('.exercise-pagination');
    const previous = pagination.querySelector('.previous-page');
    const next = pagination.querySelector('.next-page');
    const pageLabel = pagination.querySelector('.exercise-page');
    const chosen = fieldset.querySelector('.chosen-exercises');
    const dayStatus = fieldset.querySelector('.day-status');
    const weekday = fieldset.querySelector('select');
    weekday.value = session?.weekday ?? '';
    const pageSize = 6;
    let page = 0;

    const selectedAreas = () => Array.from(filters.querySelectorAll('input:checked'), input => input.value);
    function renderResults() {
      const muscles = selectedAreas();
      const matches = library.filter(exercise => muscles.includes(exercise.area));
      results.innerHTML =
        matches
          .slice(page * pageSize, (page + 1) * pageSize)
          .map(
            exercise =>
              `<label class="exercise-option"><input type="checkbox" value="${exercise.id}" ${selected.has(String(exercise.id)) ? 'checked' : ''}>
          <span>${esc(exercise.name)} <small class="exercise-muscles">${esc(muscleLabels(exercise))}</small></span></label>`
          )
          .join('') || `<p>${muscles.length ? '所选肌群暂无匹配动作。' : '先选择肌群，再查看动作。'}</p>`;
      pagination.hidden = matches.length <= pageSize;
      pageLabel.textContent = matches.length
        ? `第 ${page + 1} / ${Math.ceil(matches.length / pageSize)} 页`
        : '';
      previous.disabled = page === 0;
      next.disabled = (page + 1) * pageSize >= matches.length;
    }
    function renderChosen() {
      const muscles = selectedAreas();
      chosen.innerHTML = selected.size
        ? `<p><strong>已选动作（${selected.size}）</strong></p><ul>
        ${[...selected]
          .map(id => {
            const exercise = exerciseById.get(id);
            return `<li><span>${esc(exercise.name)} <small class="exercise-muscles">${esc(muscleLabels(exercise))}</small>${
              muscles.includes(exercise.area)
                ? ''
                : ` <small>请重新选择${esc(exercise.area)}或移除此动作</small>`
            }</span>
            <button type="button" class="secondary-button" data-remove="${id}" aria-label="移除${esc(exercise.name)}">移除</button></li>`;
          })
          .join('')}</ul>`
        : '';
    }
    filters.onchange = () => {
      page = 0;
      dayStatus.textContent = '';
      renderResults();
      renderChosen();
    };
    previous.onclick = () => {
      page--;
      renderResults();
      if (previous.disabled) pageLabel.focus();
    };
    next.onclick = () => {
      page++;
      renderResults();
      if (next.disabled) pageLabel.focus();
    };
    results.onchange = event => {
      const input = event.target;
      if (input.checked) selected.add(input.value);
      else selected.delete(input.value);
      dayStatus.textContent = '';
      renderChosen();
    };
    chosen.onclick = event => {
      const button = event.target.closest('[data-remove]');
      if (!button) return;
      selected.delete(button.dataset.remove);
      dayStatus.textContent = '';
      renderResults();
      renderChosen();
      (
        chosen.querySelector('button') ||
        results.querySelector('input') ||
        filters.querySelector('input')
      )?.focus();
    };
    renderResults();
    renderChosen();
    return {
      fieldset,
      syncMode() {
        weekday.required = mode.value === 'weekly';
        weekday.closest('label').hidden = !weekday.required;
      },
      values() {
        const muscles = selectedAreas();
        const exerciseIds = [...selected];
        const invalidMuscle = exerciseIds.some(id => !muscles.includes(exerciseById.get(id).area));
        dayStatus.textContent = !muscles.length
          ? '请选择至少一个训练肌群。'
          : !exerciseIds.length
            ? '请选择至少一个动作。'
            : invalidMuscle
              ? '请重新选择已选动作对应的肌群，或移除这些动作。'
              : '';
        if (dayStatus.textContent) {
          (filters.querySelector('input') || weekday).focus();
          return null;
        }
        return {
          id: session?.id,
          areas: muscles,
          exerciseIds: exerciseIds.map(Number),
          weekday: weekday.required ? Number(weekday.value) : null
        };
      }
    };
  }

  const editors = (plan?.days.length ? plan.days : [undefined]).map(addDay);
  const add = form.querySelector('.add-plan-day');
  function updateDayControls() {
    editors.forEach(({fieldset}, index) => {
      const label = `训练日 ${index + 1}`;
      fieldset.querySelector('legend').textContent = label;
      const remove = fieldset.querySelector('.remove-plan-day');
      remove.hidden = editors.length === 1;
      remove.setAttribute('aria-label', '移除' + label);
    });
  }
  mode.onchange = () => editors.forEach(editor => editor.syncMode());
  mode.onchange();
  updateDayControls();
  days.onclick = event => {
    const button = event.target.closest('.remove-plan-day');
    if (!button || editors.length < 2 || submit.disabled) return;
    const index = editors.findIndex(editor => editor.fieldset === button.closest('.plan-day'));
    const [removed] = editors.splice(index, 1);
    removed.fieldset.remove();
    updateDayControls();
    const successor = editors[index] || editors[index - 1];
    (successor.fieldset.querySelector('input') || add).focus();
  };
  add.onclick = () => {
    const editor = addDay();
    editors.push(editor);
    editor.syncMode();
    updateDayControls();
    days.lastElementChild.querySelector('input')?.focus();
  };
  form.onsubmit = async event => {
    event.preventDefault();
    if (submit.disabled) return;
    status.textContent = '';
    const sessions = [];
    for (const editor of editors) {
      const values = editor.values();
      if (!values) return;
      sessions.push(values);
    }
    submit.disabled = true;
    add.disabled = true;
    if (cancel) cancel.disabled = true;
    status.textContent = '正在保存…';
    try {
      const response = await fetch(plan ? '/api/plans/' + plan.id : '/api/plans', {
        method: plan ? 'PUT' : 'POST',
        headers: {'Content-Type': 'application/json'},
        body: JSON.stringify({name: form.elements.name.value.trim(), mode: mode.value, days: sessions})
      });
      if (response.status === 401) {
        location.assign(loginPage());
        return;
      }
      if (response.status === 409 || response.status === 404)
        throw Error('计划已更新，请刷新页面后重新编辑。');
      if (!response.ok) throw Error('保存失败，请检查计划后重试。');
    } catch (error) {
      submit.disabled = false;
      add.disabled = false;
      if (cancel) cancel.disabled = false;
      status.textContent =
        error.message === '计划已更新，请刷新页面后重新编辑。'
          ? error.message
          : '保存失败，请检查计划后重试。';
      return;
    }
    if (!onSaved) {
      location.assign(url('/plans'));
      return;
    }
    try {
      await onSaved();
    } catch (error) {
      if (error.status === 401) {
        location.assign(loginPage());
        return;
      }
      status.textContent = '计划已保存，请刷新页面查看。';
    }
  };
}
